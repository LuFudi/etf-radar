$ErrorActionPreference = 'Stop'
$root = (Resolve-Path "$PSScriptRoot\..").Path
$local = Join-Path $root '.local'
$server = (Get-Command mysqld.exe).Source
if (Get-NetTCPConnection -LocalPort 13326 -State Listen -ErrorAction SilentlyContinue) {
    throw 'Port 13326 already in use'
}
if (!(Test-Path "$local\mysql")) {
    New-Item -ItemType Directory -Path $local -Force | Out-Null
    if (Test-Path "$local\application.properties") { throw 'Check existing local configuration' }
    $pw = [guid]::NewGuid().ToString('N')
    $userPw = [guid]::NewGuid().ToString('N')
    $admin = [guid]::NewGuid().ToString('N')
    @"
spring.datasource.password=$pw
radar.password=$userPw
"@ | Set-Content "$local\application.properties" -Encoding ascii
    @"
ALTER USER 'root'@'localhost' IDENTIFIED BY '$admin';
CREATE DATABASE etf_radar CHARACTER SET utf8mb4;
CREATE USER 'radar'@'127.0.0.1' IDENTIFIED BY '$pw';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE ON etf_radar.* TO 'radar'@'127.0.0.1';
"@ | Set-Content "$local\bootstrap.sql" -Encoding ascii
    & $server --no-defaults --initialize-insecure "--datadir=$local\mysql" "--init-file=$local\bootstrap.sql"
    if ($LASTEXITCODE) { throw 'MySQL initialization failed' }
    "root=$admin" | Set-Content "$local\mysql-admin" -Encoding ascii
    Remove-Item -LiteralPath "$local\bootstrap.sql"
}
Start-Process -FilePath $server -WindowStyle Hidden -WorkingDirectory $local -ArgumentList ('--no-defaults --datadir="{0}\mysql" --port=13326 --bind-address=127.0.0.1 --mysqlx=0 --skip-log-bin --local-infile=0 --log-error=radar.err' -f $local)
Start-Sleep -Seconds 3
if (!(Get-NetTCPConnection -LocalPort 13326 -State Listen -ErrorAction SilentlyContinue)) {
    throw 'Check local MySQL startup'
}
