# One-click deploy to NAS (PowerShell 5.1+ compatible, ASCII-only)
# Usage:
#   powershell -ExecutionPolicy Bypass -File .\deploy\deploy-to-nas.ps1 -NasIp 192.168.31.215 -NasSmbPath "\\192.168.31.215\docker\treasure"
# Or with defaults:
#   powershell -ExecutionPolicy Bypass -File .\deploy\deploy-to-nas.ps1

[CmdletBinding()]
param(
    [Parameter(Mandatory=$false)] [string] $NasIp = "192.168.31.215",
    [Parameter(Mandatory=$false)] [string] $NasSmbPath = "",
    [Parameter(Mandatory=$false)] [string] $RemoteDeployPath = "/volume1/docker/treasure",
    [Parameter(Mandatory=$false)] [switch] $SkipBuild
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

if ([string]::IsNullOrEmpty($NasSmbPath)) {
    $NasSmbPath = "\\$NasIp\docker\treasure"
}

# Banner output using [char] casts to keep file ASCII-safe
function Out-Line {
    param([string[]] $chunks)
    $sb = New-Object System.Text.StringBuilder
    foreach ($c in $chunks) {
        [void]$sb.Append([string]$c)
    }
    Write-Host $sb.ToString()
}

function Step { param($msg) Write-Host ""; Write-Host "==> $msg" -ForegroundColor Cyan }
function Ok   { param($msg) Write-Host "  [OK] $msg" -ForegroundColor Green }
function Warn { param($msg) Write-Host "  [WARN] $msg" -ForegroundColor Yellow }
function Fail { param($msg) Write-Host "  [FAIL] $msg" -ForegroundColor Red; exit 1 }

# ========== 1. Build backend jar ==========
if (-not $SkipBuild) {
    Step "1. Build backend jar (first run takes a few minutes to download dependencies)"
    if (Test-Path .env) {
        Get-Content .env | ForEach-Object {
            if ($_ -match '^\s*#' -or [string]::IsNullOrWhiteSpace($_)) { return }
            $idx = $_.IndexOf('=')
            if ($idx -gt 0) {
                $k = $_.Substring(0, $idx).Trim()
                $v = $_.Substring($idx + 1).Trim()
                [System.Environment]::SetEnvironmentVariable($k, $v, 'Process')
            }
        }
    }
    & .\mvnw.cmd '-q' '-Dmaven.test.skip=true' 'package' 2>&1 | Out-File -FilePath "$env:TEMP\pkg.log" -Encoding utf8
    if ($LASTEXITCODE -ne 0) {
        Fail "mvn package failed, see $env:TEMP\pkg.log"
    }
    $jar = Get-ChildItem "target\*.jar" | Where-Object { $_.Name -like "*.jar" -and $_.Name -notlike "*-sources*" -and $_.Name -notlike "*-javadoc*" -and $_.Name -notlike "original*" } | Select-Object -First 1
    Ok ("Backend jar built: " + $jar.Name + " (" + [math]::Round($jar.Length/1MB, 1) + " MB)")
} else {
    Step "1. Skip build (-SkipBuild)"
}

# ========== 2. Build frontend dist ==========
if (-not $SkipBuild) {
    Step "2. Build frontend dist"
    $portalDir = Join-Path $root "..\IntelligencePortal"
    if (-not (Test-Path $portalDir)) {
        Fail "Frontend dir not found: $portalDir"
    }
    Set-Location $portalDir
    $env:NO_COLOR = "1"
    $env:FORCE_COLOR = "0"
    $logFile = "$env:TEMP\vite-build.log"
    $errFile = "$env:TEMP\vite-build.err.log"
    "" | Out-File -FilePath $logFile -Encoding utf8
    "" | Out-File -FilePath $errFile -Encoding utf8
    $proc = Start-Process -FilePath "node" `
        -ArgumentList "node_modules\vite\bin\vite.js","build" `
        -WorkingDirectory (Get-Location) -NoNewWindow -Wait `
        -RedirectStandardOutput $logFile -RedirectStandardError $errFile `
        -PassThru
    if ($proc.ExitCode -ne 0) {
        Get-Content $errFile
        Fail "vite build failed"
    }
    Set-Location $root
    Ok "Frontend dist built"
}

# ========== 3. Check NAS SMB share ==========
Step "3. Check NAS SMB share: $NasSmbPath"
$canAccess = Test-Path $NasSmbPath
if (-not $canAccess) {
    Warn "Cannot access NAS share: $NasSmbPath"
    Write-Host "  Please verify:"
    Write-Host "    1. NAS IP is correct (current: $NasIp)"
    Write-Host "    2. UGOS NAS console -> File Manager -> Shared Folders -> SMB is enabled"
    Write-Host "    3. Try \\$NasIp in Windows Explorer manually"
    $cont = Read-Host "  Continue anyway? [y/N]"
    if ($cont -ne 'y') {
        Fail "Cancelled"
    }
} else {
    Ok "NAS share accessible"
}

# ========== 4. Prepare deploy package ==========
Step "4. Prepare deploy package"
$deployDir = "$env:TEMP\treasure-deploy"
if (Test-Path $deployDir) {
    Remove-Item -Recurse -Force $deployDir
}
New-Item -ItemType Directory -Path $deployDir -Force | Out-Null

Copy-Item "target\*.jar" -Destination (Join-Path $deployDir "app.jar") -Force
Ok "Backend jar copied"

Copy-Item "..\IntelligencePortal\dist" -Destination (Join-Path $deployDir "dist") -Recurse -Force
Ok "Frontend dist copied"

Copy-Item "Dockerfile" -Destination (Join-Path $deployDir "Dockerfile.backend") -Force
Copy-Item "..\IntelligencePortal\Dockerfile" -Destination (Join-Path $deployDir "Dockerfile.frontend") -Force
Copy-Item "deploy\nginx.conf" -Destination (Join-Path $deployDir "nginx.conf") -Force
Ok "nginx.conf copied (authoritative NAS config: listen 8888 + 8443, host-network proxy to 127.0.0.1:8080)"
Copy-Item "deploy\docker-compose.yml" -Destination (Join-Path $deployDir "docker-compose.yml") -Force
if (Test-Path "deploy\.env") {
    Copy-Item "deploy\.env" -Destination (Join-Path $deployDir ".env") -Force
    Ok ".env copied"
} else {
    Warn "deploy\.env not found. Please: cp deploy\.env.example deploy\.env, fill in, then re-run"
}

# ========== 5. Sync to NAS ==========
Step "5. Sync deploy package to NAS: $NasSmbPath"
if ($canAccess) {
    $robocopyArgs = @(
        $deployDir,
        $NasSmbPath,
        "/MIR",
        "/R:3",
        "/W:2"
    )
    & robocopy @robocopyArgs | Out-Null
    Ok "Synced to NAS"
} else {
    Warn "Skipped NAS sync (share not accessible)"
    Write-Host "  Please manually copy $deployDir to NAS at $RemoteDeployPath"
}

# ========== 6. Print next steps ==========
Step "Done"
Write-Host ""
Write-Host "===========================================" -ForegroundColor Green
Write-Host "  Deploy package ready!" -ForegroundColor Green
Write-Host "===========================================" -ForegroundColor Green
Write-Host ""
Write-Host "Next: start services on the NAS"
Write-Host ""
Write-Host "Method A: SSH to NAS (if available)"
Write-Host "   ssh $NasIp"
Write-Host "   cd $RemoteDeployPath"
Write-Host "   docker compose up -d --build"
Write-Host "   docker compose logs -f"
Write-Host ""
Write-Host "Method B: UGOS NAS web UI (no SSH)"
Write-Host "   1. UGOS Cloud -> Docker -> Compose"
Write-Host "   2. Upload $deployDir\docker-compose.yml"
Write-Host "   3. .env is in the same dir"
Write-Host "   4. Start"
Write-Host ""
Write-Host "After start, access:"
Write-Host "   Browser: http://$NasIp   (frontend)"
Write-Host "   Backend API: http://$NasIp:8080/api/...  (direct)"
Write-Host ""
Write-Host "Login: xiangwenqin / Xiangwen@123 (from your dev_db)"
Write-Host ""
