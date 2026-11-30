# Build, save, and deploy Docker images for NAS (Plan C)
# Requires Docker Desktop running on Windows.
# Usage:
#   powershell -ExecutionPolicy Bypass -File .\deploy\build-images.ps1
#
# Result:
#   - Two .tar files in deploy/dist/ ready to be loaded on NAS
#   - Copies tar files to NAS via SMB share
#
# Then on NAS (via SSH or web shell):
#   docker load -i treasure-backend.tar
#   docker load -i treasure-frontend.tar
#   docker compose up -d

[CmdletBinding()]
param(
    [Parameter(Mandatory=$false)] [string] $NasSmbPath = "\\192.168.31.215\docker\treasure"
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

function Step { param($msg) Write-Host ""; Write-Host "==> $msg" -ForegroundColor Cyan }
function Ok   { param($msg) Write-Host "  [OK] $msg" -ForegroundColor Green }
function Warn { param($msg) Write-Host "  [WARN] $msg" -ForegroundColor Yellow }
function Fail { param($msg) Write-Host "  [FAIL] $msg" -ForegroundColor Red; exit 1 }

# ========== 0. Check Docker ==========
Step "0. Check Docker is available"
$dockerVer = & docker --version 2>&1
if ($LASTEXITCODE -ne 0) {
    Fail "Docker not available. Please start Docker Desktop."
}
Ok "Docker found: $dockerVer"

# ========== 1. Build backend image ==========
Step "1. Build backend image (treasure-backend:latest)"
# Load .env to get VAULT_MASTER_KEY for the image (only used at runtime, not build time)
& docker build -t treasure-backend:latest -f Dockerfile . 2>&1 | Out-File -FilePath "$env:TEMP\docker-backend.log" -Encoding utf8
if ($LASTEXITCODE -ne 0) {
    Get-Content "$env:TEMP\docker-backend.log" -Tail 30
    Fail "Backend image build failed"
}
Ok "Backend image built"

# ========== 2. Build frontend image ==========
Step "2. Build frontend image (treasure-frontend:latest)"
$portalDir = Join-Path $root "..\IntelligencePortal"
# Frontend Dockerfile expects package.json + source; we pass it via build context = $portalDir
& docker build -t treasure-frontend:latest -f "$portalDir\Dockerfile" $portalDir 2>&1 | Out-File -FilePath "$env:TEMP\docker-frontend.log" -Encoding utf8
if ($LASTEXITCODE -ne 0) {
    Get-Content "$env:TEMP\docker-frontend.log" -Tail 30
    Fail "Frontend image build failed"
}
Ok "Frontend image built"

# ========== 3. Save images to tar ==========
Step "3. Save images to tar files"
$outDir = Join-Path $PSScriptRoot "dist"
if (-not (Test-Path $outDir)) {
    New-Item -ItemType Directory -Path $outDir -Force | Out-Null
}
$backendTar = Join-Path $outDir "treasure-backend.tar"
$frontendTar = Join-Path $outDir "treasure-frontend.tar"

& docker save -o $backendTar treasure-backend:latest 2>&1 | Out-Null
if ($LASTEXITCODE -ne 0) { Fail "Failed to save backend image" }
$backendSize = [math]::Round((Get-Item $backendTar).Length / 1MB, 1)
Ok "Backend tar: $backendTar ($backendSize MB)"

& docker save -o $frontendTar treasure-frontend:latest 2>&1 | Out-Null
if ($LASTEXITCODE -ne 0) { Fail "Failed to save frontend image" }
$frontendSize = [math]::Round((Get-Item $frontendTar).Length / 1MB, 1)
Ok "Frontend tar: $frontendTar ($frontendSize MB)"

# ========== 4. Copy to NAS via SMB ==========
Step "4. Copy tar files to NAS: $NasSmbPath"
$canAccess = Test-Path $NasSmbPath
if (-not $canAccess) {
    Warn "Cannot access NAS share: $NasSmbPath"
    Write-Host "  Please manually copy $outDir\*.tar to NAS"
} else {
    $robocopyArgs = @(
        $outDir,
        $NasSmbPath,
        "*.tar",
        "/R:3", "/W:2"
    )
    & robocopy @robocopyArgs | Out-Null
    Ok "Copied tar files to NAS"
}

# ========== 5. Print next steps ==========
Step "Done"
Write-Host ""
Write-Host "===========================================" -ForegroundColor Green
Write-Host "  Images built and copied to NAS!" -ForegroundColor Green
Write-Host "===========================================" -ForegroundColor Green
Write-Host ""
Write-Host "Now on the NAS (via SSH or UGOS web shell):"
Write-Host ""
Write-Host "  cd /volume1/docker/treasure"
Write-Host "  docker load -i treasure-backend.tar"
Write-Host "  docker load -i treasure-frontend.tar"
Write-Host "  docker compose up -d"
Write-Host "  docker compose logs -f"
Write-Host ""
Write-Host "After start, access:"
Write-Host "  Browser:    http://192.168.31.215"
Write-Host "  Backend:    http://192.168.31.215:8080"
Write-Host ""
