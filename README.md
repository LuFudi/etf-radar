# ETF Radar

独立的个人桌面网页。打开 http://127.0.0.1:18660/ ，账号 radar；密码取本机 `.local/application.properties` 中的 `radar.password`。该目录含本地数据和凭据，禁止分享或提交。

## 本机启动

在仓库根目录用 PowerShell 执行。已运行的服务不重复启动。

1. MySQL 8：`powershell -NoProfile -ExecutionPolicy Bypass -File deploy/mysql-local.ps1`。首次创建独立实例，后续复用。只监听本机 13326。
2. 首次启动前按下方「重建」步骤构建前后端。将 JAVA_HOME 指向 JDK 21 或更高版本，运行 `& "$env:JAVA_HOME\bin\java.exe" -jar etf-server/target/etf-server-1.0.0.jar`。
3. 在网页右上角手动同步。服务运行时，周一至周五北京时间 08:45、16:45、21:45 自动采集。收盘价 16 点后纳入；资金按最新完整记录显示。同步未完成时可查看已有数据。

## 重建

用 Node 22.22 在 etf-web 下执行 `npm ci`、`npm run build`。后端设置 JAVA_HOME 指向 JDK 21+ 后在根目录执行 `mvn -f etf-server/pom.xml package`。运行时从根目录下的 etf-web/dist 加载静态文件。

## 口径与范围

- 每个指数选一只代表 ETF，不等于全指数所有产品的净流量。初始化两只核验样本，再滚动采集 8 只最近 96 个交易日，保留既有记录。错过更长时间需另行补历史。
- 净申购估算 = 总份额变化 × 当日单位净值。参考价为窗口内达到单日门槛的市场成交均价按新增份额加权。缺数、除权或无样本不计算对应参考价。日期用监控品种行情并集对齐；全市场同时缺日不能由该方法发现。
- 回测为窗口样本统计，按交易日期模拟，不含手续费和滑点，未重放历史发布时刻，不能推断特定机构账户行为。
- [原始数据源验证](docs/2026-12-22-数据源验证.md)。本机单用户配置不用于公网部署。
