package app.radar;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class Dashboard {
    static final Map<String,String> FUNDS = new LinkedHashMap<>();
    static {
        FUNDS.put("159915","创业板ETF");
        FUNDS.put("588000","科创50ETF");
        FUNDS.put("510300","沪深300ETF");
        FUNDS.put("510050","上证50ETF");
        FUNDS.put("510500","中证500ETF");
        FUNDS.put("512100","中证1000ETF");
        FUNDS.put("159531","中证2000ETF");
        FUNDS.put("159338","中证A500ETF");
    }
    final JdbcTemplate db;
    final Collector collector;

    Dashboard(JdbcTemplate db, Collector collector) {
        this.db = db;
        this.collector = collector;
    }

    @Bean
    ApplicationRunner baseline() {
        return args -> {
            var csv = new ClassPathResource("verified.csv").getContentAsString(StandardCharsets.UTF_8);
            db.batchUpdate("""
                INSERT INTO daily(code,trading_day,opening,high,low,closing,volume,amount,nav,shares)
                VALUES(?,?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE id=id
                """, csv.lines().skip(1).map(s -> (Object[])s.split(",")).toList());
        };
    }

    @GetMapping("/session")
    Map<String,Object> session(Principal user, CsrfToken token) {
        return Map.of("signed", user != null, "csrf", token.getToken());
    }

    @GetMapping("/market")
    Map<String,Object> market() {
        var rows = db.queryForList("""
            SELECT code,trading_day AS day,opening,high,low,closing,volume,amount,nav,shares,adjusted
            FROM daily ORDER BY trading_day,code
            """);
        return Map.of("funds", FUNDS, "rows",rows, "costs",db.queryForList("SELECT code,cost FROM holding"),
            "status",collector.status, "busy",collector.running.get());
    }

    @PostMapping("/cost")
    void setCost(@RequestParam String code, @RequestParam(required=false) BigDecimal cost) {
        if (!FUNDS.containsKey(code)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if (cost == null) {
            db.update("DELETE FROM holding WHERE code=?",code);
            return;
        }
        if (cost.signum()<=0 || cost.scale()>4 || cost.compareTo(BigDecimal.valueOf(1000000))>=0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        db.update("INSERT INTO holding(code,cost) VALUES(?,?) ON DUPLICATE KEY UPDATE cost=?",code,cost,cost);
    }

    @PostMapping("/sync")
    void sync() {
        collector.start();
    }
}
