<#
    Fully automated deploy to the NAS over SSH.

    Prerequisites on the NAS:
      - the SSH account must have a usable shell (UGOS ships it with nologin).
        Run this once in the UGOS web terminal:
            sudo usermod -s /bin/bash xiangwenqin
      - the account must be able to run: docker compose (docker group or sudo)

    What it does:
      1. locate the deploy dir on the NAS (docker-compose.yml with treasure-frontend)
      2. upload app.jar / nginx.conf / .env / docker-compose.yml / dist/  via scp
      3. run: docker compose up -d --force-recreate
      4. wait, then verify ports 8443 / 8888 / 8080 and the wx-login endpoint

    Usage:
        powershell -ExecutionPolicy Bypass -File .\deploy\deploy-via-ssh.ps1 `
            -NasIp 192.168.31.215 -SshUser xiangwenqin -Password 'xxx'

    Notes:
        - ASCII-only on purpose: PowerShell 5.1 reads a .ps1 without BOM as ANSI.
#>

param(
    [string]$NasIp = '192.168.31.215',
    [string]$SshUser = 'xiangwenqin',
    [string]$Password = '',
    [string]$PackageDir = '',
    [switch]$SkipUpload
)

$ErrorActionPreference = 'Stop'

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$projectRoot = Split-Path -Parent $scriptDir
if ([string]::IsNullOrWhiteSpace($PackageDir)) {
    $PackageDir = Join-Path $projectRoot 'deploy\nas-pkg'
}
if (-not (Test-Path $PackageDir)) { throw "Package dir not found: $PackageDir" }

$ssh = Join-Path $env:WINDIR 'System32\OpenSSH\ssh.exe'
$scp = Join-Path $env:WINDIR 'System32\OpenSSH\scp.exe'
$askpassCmd = Join-Path $scriptDir '.ssh-askpass.cmd'
$askpassPass = Join-Path $scriptDir '.ssh-askpass.pass'

function Ok($m)  { Write-Host "  [OK]   $m" -ForegroundColor Green }
function Info($m) { Write-Host "  [INFO] $m" -ForegroundColor Cyan }
function Warn($m) { Write-Host "  [WARN] $m" -ForegroundColor Yellow }
function Fail($m) { Write-Host "  [FAIL] $m" -ForegroundColor Red; exit 1 }

# ---------- password plumbing ----------
if ($Password) {
    [System.IO.File]::WriteAllText($askpassPass, $Password, (New-Object System.Text.UTF8Encoding($false)))
    if (-not (Test-Path $askpassCmd)) {
        $cmd = @"
@echo off
set /p PASS=<"%~dp0.ssh-askpass.pass"
<nul set /p "=%PASS%"
"@
        [System.IO.File]::WriteAllText($askpassCmd, $cmd, (New-Object System.Text.ASCIIEncoding))
    }
    $env:SSH_ASKPASS = $askpassCmd
    $env:SSH_ASKPASS_REQUIRE = 'force'
    $env:DISPLAY = 'dummy'
}

$sshOpts = @('-o','ConnectTimeout=15','-o','StrictHostKeyChecking=accept-new',
              '-o','PreferredAuthentications=password,publickey',
              '-o','PubkeyAuthentication=yes')

function Invoke-Nas([string]$cmd) {
    $full = ($sshOpts + @("$SshUser@$NasIp", $cmd))
    $out = & $ssh @full 2>&1 | Out-String
    return @{ Out = $out; Code = $LASTEXITCODE }
}

Write-Host "=== 1. SSH connectivity ===" -ForegroundColor Cyan
$r = Invoke-Nas 'echo __OK__; whoami'
if ($r.Code -ne 0 -or $r.Out -notmatch '__OK__') {
    Write-Host $r.Out
    Fail "SSH failed. Check the password, and make sure the account has a real shell (usermod -s /bin/bash <user>)."
}
Ok ("connected as " + (($r.Out -split "`n" | Where-Object { $_ -match '^\w+$' } | Select-Object -First 1)))

Write-Host "=== 2. locate deploy dir ===" -ForegroundColor Cyan
$r = Invoke-Nas 'for d in /volume1/docker/treasure /volume1/treasure /docker/treasure; do [ -f "$d/docker-compose.yml" ] && echo DEPLOY_DIR=$d && break; done; docker --version 2>&1 | head -1; docker compose version 2>&1 | head -1'
Write-Host $r.Out
if ($r.Out -notmatch 'DEPLOY_DIR=(\S+)') { Fail "could not locate deploy dir" }
$remoteDir = $Matches[1]
Ok "remote deploy dir = $remoteDir"

Write-Host "=== 3. upload ===" -ForegroundColor Cyan
if (-not $SkipUpload) {
    $items = @('app.jar','nginx.conf','docker-compose.yml','.env')
    foreach ($it in $items) {
        $src = Join-Path $PackageDir $it
        if (-not (Test-Path $src)) { Warn "skip missing $it"; continue }
        $r = Invoke-Nas "mkdir -p '$remoteDir'"
        $full = ($sshOpts + @('-p','-r', $src, "$SshUser@$NasIp`:$remoteDir/"))
        $o = & $scp @full 2>&1 | Out-String
        if ($LASTEXITCODE -ne 0) { Write-Host $o; Fail "scp failed for $it" }
        Ok "uploaded $it"
    }
    # dist folder
    $distSrc = Join-Path $PackageDir 'dist'
    if (Test-Path $distSrc) {
        $r = Invoke-Nas "rm -rf '$remoteDir/dist' && mkdir -p '$remoteDir/dist'"
        $full = ($sshOpts + @('-p','-r', (Join-Path $distSrc '*'), "$SshUser@$NasIp`:$remoteDir/dist/"))
        $o = & $scp @full 2>&1 | Out-String
        if ($LASTEXITCODE -ne 0) { Write-Host $o; Fail "scp failed for dist" }
        Ok "uploaded dist/"
    }
} else {
    Info "skipped upload (-SkipUpload)"
}

Write-Host "=== 4. docker compose up ===" -ForegroundColor Cyan
$r = Invoke-Nas "cd '$remoteDir' && docker compose up -d --force-recreate 2>&1 | tail -15"
Write-Host $r.Out
Ok "compose up issued"

Write-Host "=== 5. verify ===" -ForegroundColor Cyan
Start-Sleep -Seconds 12
$r = Invoke-Nas @"
cd '$remoteDir' && docker compose ps; echo '--- ports ---'; (ss -lntp 2>/dev/null || netstat -lntp 2>/dev/null) | grep -E ':(8443|8888|8080)\b'; echo '--- probes ---'; for u in 'http://127.0.0.1:8443/' 'http://127.0.0.1:8443/api/auth/me' 'http://127.0.0.1:8080/api/auth/me'; do printf '%s -> ' \"`$u\"; curl -s -o /dev/null -w '%{http_code}\n' -m 8 \"`$u\"; done; printf 'wx-login -> '; curl -s -m 10 -X POST -H 'Content-Type: application/json' -d '{\"code\":\"0123456789abcdef0123456789abcdef\"}' http://127.0.0.1:8080/api/auth/wx-login; echo
"@
Write-Host $r.Out
if ($r.Out -match 'wx-login -> .*1031') { Ok "wx-login endpoint is live (code 1031 = fake code rejected, as expected)" }
else { Warn "wx-login did not return 1031 - check the output above" }
if ($r.Out -match ':8443') { Ok "8443 is listening" } else { Warn "8443 not listening" }

Write-Host ""
Write-Host "=== done ===" -ForegroundColor Green
Write-Host "Next: set the mini program domain and the request legal domain in the WeChat console."

if ($Password -and (Test-Path $askpassPass)) {
    Remove-Item $askpassPass -Force
}
