package app.radar;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.io.*;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

@Component
class Collector {
    static final ZoneId CN = ZoneId.of("Asia/Shanghai");
    static final Pattern SERIES = Pattern.compile("Data_netWorthTrend\\s*=\\s*(\\[.*?]);",Pattern.DOTALL);
    final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8))
        .version(HttpClient.Version.HTTP_1_1).followRedirects(HttpClient.Redirect.NORMAL).build();
    final AtomicBoolean running = new AtomicBoolean();
    volatile String status = "待同步";
    private final JdbcTemplate db;
    private final ObjectMapper mapper;

    Collector(JdbcTemplate db, ObjectMapper mapper) {
        this.db = db;
        this.mapper = mapper;
    }

    @Scheduled(cron="0 45 8,16,21 * * MON-FRI",zone="Asia/Shanghai")
    void start() {
        if (!running.compareAndSet(false,true)) return;
        Thread.startVirtualThread(() -> {
            try {
                sync();
            } catch (Exception ex) {
                status = "采集未完成 · " + ex.getClass().getSimpleName();
            } finally {
                running.set(false);
            }
        });
    }

    private byte[] download(String url, String referer) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(22))
            .header("User-Agent","Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/130.0.0.0 Safari/537.36")
            .header("Referer",referer).build();
        var response = client.send(request,HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode()!=200) throw new IOException("HTTP " + response.statusCode());
        return response.body();
    }

    private void sync() throws Exception {
        Set<String> failed = new LinkedHashSet<>();
        for (String code : Dashboard.FUNDS.keySet()) {
            status = "行情与净值 · "+code;
            try { quotes(code); } catch (Exception ex) { failed.add(code+" 行情 "+ex.getClass().getSimpleName()); }
            try { nav(code); } catch (Exception ex) { failed.add(code+" 净值 "+ex.getClass().getSimpleName()); }
        }
        status = "深交所份额";
        List<LocalDate> sz = missing("1%");
        if (!sz.isEmpty()) {
            try { shenzhen(sz.getFirst(),sz.getLast()); }
            catch (Exception ex) { failed.add("深交所 "+ex.getClass().getSimpleName()); }
        }
        List<LocalDate> sh = missing("5%").reversed();
        int errors = 0;
        for (LocalDate date : sh) {
            status = "上交所份额 · "+date;
            try { shanghai(date); }
            catch (Exception ex) {
                failed.add("上交所 "+ex.getClass().getSimpleName());
                if (++errors>=3) break;
            }
            Thread.sleep(350);
        }
        int missing = db.queryForObject("SELECT COUNT(*) FROM daily WHERE nav IS NULL OR shares IS NULL", Integer.class);
        status = LocalTime.now(CN).withNano(0)+" · 待补 "+missing+" 条"
            + (failed.isEmpty() ? "" : " · "+String.join("，",failed));
    }

    private List<LocalDate> missing(String prefix) {
        return db.queryForList("SELECT DISTINCT trading_day FROM daily WHERE shares IS NULL AND code LIKE ? ORDER BY trading_day",
            LocalDate.class,prefix);
    }

    private void quotes(String code) throws Exception {
        String symbol = (code.startsWith("5")?"sh":"sz")+code;
        var data = mapper.readTree(download("https://web.ifzq.gtimg.cn/appstock/app/newfqkline/get?param="
            +symbol+",day,,,96,", "https://gu.qq.com/")).path("data").path(symbol).path("day");
        if (data.isEmpty()) throw new IOException("empty quote");
        var now = LocalDateTime.now(CN);
        List<Object[]> batch = new ArrayList<>();
        for (JsonNode row:data) {
            var date = LocalDate.parse(row.get(0).asText());
            if (date.isAfter(now.toLocalDate()) || date.equals(now.toLocalDate()) && now.getHour()<16) continue;
            BigDecimal volume = decimal(row,5).movePointRight(2), amount = decimal(row,8).movePointRight(4);
            BigDecimal low = decimal(row,4), high = decimal(row,3);
            if (volume.signum()<=0 || low.signum()<=0 || amount.compareTo(volume.multiply(low))<0
                || amount.compareTo(volume.multiply(high))>0) continue;
            batch.add(new Object[]{code,date,decimal(row,1),high,low,decimal(row,2),volume,amount});
        }
        db.batchUpdate("""
            INSERT INTO daily(code,trading_day,opening,high,low,closing,volume,amount)
            VALUES(?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE id=id
            """,batch);
    }

    private BigDecimal decimal(JsonNode row,int index) {
        return new BigDecimal(row.get(index).asText());
    }

    private void nav(String code) throws Exception {
        String body = new String(download("https://fund.eastmoney.com/pingzhongdata/"+code+".js",
            "https://fund.eastmoney.com/"),StandardCharsets.UTF_8);
        var m = SERIES.matcher(body);
        if (!m.find()) throw new IOException("missing nav series");
        var series = mapper.readTree(m.group(1));
        var updates = new ArrayList<Object[]>();
        for (int i=Math.max(0,series.size()-110);i<series.size();i++) {
            var row = series.get(i);
            var date = Instant.ofEpochMilli(row.get("x").asLong()).atZone(CN).toLocalDate();
            if (row.path("y").asDouble()>0) updates.add(new Object[]{row.get("y").decimalValue(),
                !row.path("unitMoney").asText("").isBlank(),code,date});
        }
        db.batchUpdate("UPDATE daily SET nav=?,adjusted=? WHERE code=? AND trading_day=? AND nav IS NULL",updates);
    }

    private void shenzhen(LocalDate start,LocalDate end) throws Exception {
        String url="https://www.szse.cn/api/report/ShowReport?SHOWTYPE=xlsx&CATALOGID=scsj_fund_jjgm&TABKEY=tab1&jjlb=ETF&txtStart=";
        for (LocalDate day=start; !day.isAfter(end);day=day.plusDays(32)) {
            LocalDate to = day.plusDays(31).isAfter(end) ? end : day.plusDays(31);
            byte[] bytes=download(url+day+"&txtEnd="+to,"https://www.szse.cn/market/fund/volume/etf/index.html");
            try(var book = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
                var sheet=book.getSheetAt(0);
                if(!sheet.getRow(0).getCell(3).toString().contains("(份)")) throw new IOException("unit");
                var updates=new ArrayList<Object[]>();
                for (var row:sheet) {
                    String code=row.getCell(1).toString();
                    if (!Dashboard.FUNDS.containsKey(code)) continue;
                    long shares=new BigDecimal(row.getCell(3).toString().replace(",","")).longValueExact();
                    if(shares>0) updates.add(new Object[]{shares,code,LocalDate.parse(row.getCell(0).toString())});
                }
                updateShares(updates);
            }
        }
    }

    private void shanghai(LocalDate date) throws Exception {
        String url="https://query.sse.com.cn/commonQuery.do?isPagination=true&pageHelp.pageSize=10000&pageHelp.pageNo=1"
            +"&pageHelp.beginPage=1&pageHelp.cacheSize=1&pageHelp.endPage=1&sqlId=COMMON_SSE_ZQPZ_ETFZL_XXPL_ETFGM_SEARCH_L&STAT_DATE=";
        var rows=mapper.readTree(download(url+date,"https://www.sse.com.cn/")).path("result");
        var updates=new ArrayList<Object[]>();
        for(var row:rows) {
            String code=row.path("SEC_CODE").asText();
            if (!Dashboard.FUNDS.containsKey(code) || !date.toString().equals(row.path("STAT_DATE").asText())) continue;
            long shares=new BigDecimal(row.get("TOT_VOL").asText()).movePointRight(4).longValueExact();
            if (shares>0) updates.add(new Object[]{shares,code,date});
        }
        updateShares(updates);
    }

    private void updateShares(List<Object[]> updates) {
        db.batchUpdate("UPDATE daily SET shares=? WHERE code=? AND trading_day=? AND shares IS NULL",updates);
    }
}
