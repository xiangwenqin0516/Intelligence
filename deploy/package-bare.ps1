# Build bare deploy package (no Docker, no jlink - uses NAS's existing Java + nginx)
# Output: D:\Code\GitCode\Intelligence\deploy\bare\
#   app.jar
#   dist/
#   nginx.conf
#   start.sh        (run as root: starts backend with nohup)
#   stop.sh
#   treasure.service  (systemd unit template)
#   start-nginx.sh  (boots nginx with our config, assuming nginx already installed)
# User manually copies this folder to NAS via SMB Explorer,
# then SSHes into NAS and runs start.sh.

[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

function Step { param($msg) Write-Host ""; Write-Host "==> $msg" -ForegroundColor Cyan }
function Ok   { param($msg) Write-Host "  [OK] $msg" -ForegroundColor Green }
function Fail { param($msg) Write-Host "  [FAIL] $msg" -ForegroundColor Red; exit 1 }

# ========== 1. Copy jar ==========
Step "1. Copy backend jar"
$outDir = Join-Path $PSScriptRoot "bare"
if (Test-Path $outDir) {
    Remove-Item -Recurse -Force $outDir
}
New-Item -ItemType Directory -Path $outDir -Force | Out-Null

$jar = Get-ChildItem "target\*.jar" | Where-Object { $_.Name -like "*.jar" -and $_.Name -notlike "*-sources*" -and $_.Name -notlike "*-javadoc*" -and $_.Name -notlike "original*" } | Select-Object -First 1
if (-not $jar) { Fail "Backend jar not found. Run: mvn package" }
Copy-Item $jar.FullName -Destination (Join-Path $outDir "app.jar") -Force
Ok "app.jar copied ($([math]::Round($jar.Length/1MB, 1)) MB)"

# ========== 2. Copy dist ==========
Step "2. Copy frontend dist"
$distSrc = Join-Path $root "..\IntelligencePortal\dist"
if (-not (Test-Path $distSrc)) { Fail "dist not found. Run: npm run build" }
Copy-Item $distSrc -Destination (Join-Path $outDir "dist") -Recurse -Force
Ok "dist copied"

# ========== 3. Write nginx.conf ==========
Step "3. Write nginx.conf"
$nginxConf = @'
server {
    listen 8080 default_server;
    listen [::]:8080 default_server;
    server_name _;

    root /volume1/docker/treasure/dist;
    index index.html;

    gzip on;
    gzip_types text/plain text/css application/json application/javascript
               text/xml application/xml application/xml+rss text/javascript
               image/svg+xml;
    gzip_min_length 1000;

    location / {
        try_files $uri $uri/ /index.html;
    }

    location /api/ {
        proxy_pass http://127.0.0.1:8081/api/;
        proxy_http_version 1.1;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_connect_timeout 5s;
        proxy_read_timeout 30s;
        proxy_send_timeout 30s;
        proxy_buffering off;
    }

    location ~* \.(?:js|css|woff2?|ttf|otf|eot|ico|svg|png|jpg|jpeg|gif|webp)$ {
        expires 7d;
        add_header Cache-Control "public, immutable";
        try_files $uri =404;
    }
}
'@
[System.IO.File]::WriteAllText((Join-Path $outDir "nginx.conf"), $nginxConf, [System.Text.UTF8Encoding]::new($false))
Ok "nginx.conf written"

# ========== 4. Write start.sh ==========
Step "4. Write start.sh"
$startSh = @'#!/bin/bash
# Start treasure backend + frontend (nginx)
# Usage: sudo bash start.sh

set -e

INSTALL_DIR="/volume1/docker/treasure"
BACKEND_PORT=8081
FRONTEND_PORT=8080

# 1. Load env from .env
if [ -f "$INSTALL_DIR/.env" ]; then
    set -a
    # shellcheck disable=SC1091
    source "$INSTALL_DIR/.env"
    set +a
else
    echo "ERROR: $INSTALL_DIR/.env not found. Please create it from .env.example"
    exit 1
fi

# 2. Check java
if ! command -v java >/dev/null 2>&1; then
    echo "ERROR: java not found. Install openjdk-17-jre:"
    echo "  UGOS Cloud -> App Center -> search 'OpenJDK' -> install"
    echo "  OR: apt install openjdk-17-jre  (if apt is available)"
    exit 1
fi

# 3. Start backend
cd "$INSTALL_DIR"
mkdir -p logs
nohup java -jar app.jar \
    --server.port=$BACKEND_PORT \
    --spring.datasource.url="jdbc:mysql://${DB_HOST}:${DB_PORT:-3306}/${DB_NAME}?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true" \
    --spring.datasource.username="${DB_USER}" \
    --spring.datasource.password="${DB_PASSWORD}" \
    --app.jwt.secret="${JWT_SECRET}" \
    --app.vault.master-key="${VAULT_MASTER_KEY}" \
    --app.import.llm.enabled=${LLM_ENABLED:-false} \
    --app.import.llm.api-key="${MINIMAX_API_KEY:-}" \
    --app.import.llm.base-url="${MINIMAX_BASE_URL:-https://api.minimaxi.com/v1}" \
    --app.import.llm.model="${MINIMAX_MODEL:-MiniMax-M3}" \
    > logs/backend.log 2>&1 &

BACKEND_PID=$!
echo "Backend started, PID=$BACKEND_PID"
echo $BACKEND_PID > logs/backend.pid
echo "Waiting 30s for backend to start..."
sleep 30

# 4. Test backend
if curl -s -o /dev/null -w "%{http_code}" http://127.0.0.1:$BACKEND_PORT/api/auth/me | grep -qE "^(200|401|403)$"; then
    echo "Backend health check OK"
else
    echo "WARN: Backend may not be ready. Check logs/backend.log"
fi

# 5. Start nginx (assume already installed)
if command -v nginx >/dev/null 2>&1; then
    # Copy our config and reload
    if [ -f /etc/nginx/conf.d/treasure.conf ]; then
        sudo cp "$INSTALL_DIR/nginx.conf" /etc/nginx/conf.d/treasure.conf
    else
        sudo cp "$INSTALL_DIR/nginx.conf" /etc/nginx/sites-available/treasure.conf
        sudo ln -sf /etc/nginx/sites-available/treasure.conf /etc/nginx/sites-enabled/treasure.conf
        sudo rm -f /etc/nginx/sites-enabled/default
    fi
    sudo nginx -t && sudo nginx -s reload
    echo "Nginx reloaded"
else
    echo "WARN: nginx not installed. Install: apt install nginx"
    echo "  Or UGOS Cloud -> App Center -> nginx"
fi

echo ""
echo "==========================================="
echo "  Treasure started!"
echo "  Backend:  http://192.168.31.215:8081/api/..."
echo "  Frontend: http://192.168.31.215:8080/    (if nginx reloaded)"
echo "  Logs:     tail -f $INSTALL_DIR/logs/backend.log"
echo "==========================================="
'@
[System.IO.File]::WriteAllText((Join-Path $outDir "start.sh"), $startSh, [System.Text.UTF8Encoding]::new($false))
Ok "start.sh written"

# ========== 5. Write stop.sh ==========
Step "5. Write stop.sh"
$stopSh = @'#!/bin/bash
# Stop treasure backend
# Usage: sudo bash stop.sh

set -e
INSTALL_DIR="/volume1/docker/treasure"

if [ -f "$INSTALL_DIR/logs/backend.pid" ]; then
    PID=$(cat "$INSTALL_DIR/logs/backend.pid")
    if kill -0 "$PID" 2>/dev/null; then
        kill "$PID"
        echo "Backend stopped (PID=$PID)"
    fi
    rm -f "$INSTALL_DIR/logs/backend.pid"
fi

# Also kill any java -jar app.jar
pkill -f "java -jar app.jar" 2>/dev/null && echo "Killed leftover java" || true

echo "Done"
'@
[System.IO.File]::WriteAllText((Join-Path $outDir "stop.sh"), $stopSh, [System.Text.UTF8Encoding]::new($false))
Ok "stop.sh written"

# ========== 6. Write .env.example ==========
Step "6. Write .env.example (template)"
$envExample = @'
# MySQL
DB_HOST=192.168.31.215
DB_PORT=3306
DB_NAME=dev_db
DB_USER=dev
DB_PASSWORD=ChangeMe!Db2026

# JWT (HS256, at least 32 bytes)
JWT_SECRET=dev-secret-please-change-me-to-a-strong-random-string-32bytes-min
JWT_EXPIRATION_MS=86400000

# Vault AES-256 master key (Base64 32 bytes)
# IMPORTANT: must match your local .env (otherwise existing encrypted data is unreadable)
# NOTE: never put the real key here -- fill it in from your local .env after packaging.
VAULT_MASTER_KEY=

# LLM (optional, for screenshot import)
MINIMAX_API_KEY=
MINIMAX_BASE_URL=https://api.adoptium.com/v1
MINIMAX_MODEL=MINIMAX-M3
LLM_ENABLED=false
'@
[System.IO.File]::WriteAllText((Join-Path $outDir ".env.example"), $envExample, [System.Text.UTF8Encoding]::new($false))
Ok ".env.example written"

# ========== 7. Write DEPLOY.md ==========
Step "7. Write DEPLOY-NAS-BARE.md"
$deployMd = @'
# Bare deployment on UGOS NAS (no Docker, no images)
This package is built to avoid network dependencies (no Docker Hub pull, no JRE download).
It relies ONLY on:
  - SMB file copy (Windows -> NAS, already proven working)
  - Java 17 on the NAS (install via UGOS App Center)
  - nginx on the NAS (install via UGOS App Center)
  - SSH access to the NAS (or UGOS web terminal)

## Files in this folder
  app.jar                        backend (~150 MB)
  dist/                          frontend build
  nginx.conf                     nginx config (port 8080)
  start.sh                       startup script
  stop.sh                        stop script
  .env.example                   env template

## Step 1: Copy this folder to NAS
In Windows Explorer: `\\192.168.31.215\docker\`
Create a `treasure` subfolder if missing.
Copy ALL files from this `bare\` folder to `\\192.168.31.215\docker\treasure\`.

## Step 2: Create .env on NAS
SSH into NAS or use UGOS web terminal:
  cd /volume1/docker/treasure
  cp .env.example .env
  nano .env       # or vi .env
  # Adjust if needed (DB_PASSWORD, JWT_SECRET, VAULT_MASTER_KEY)

## Step 3: Install Java 17 + nginx
In UGOS Cloud:
  - App Center -> search "OpenJDK" or "Java" -> install OpenJDK 17
  - App Center -> search "nginx" -> install nginx
OR via SSH (if apt is available):
  sudo apt update
  sudo apt install -y openjdk-17-jre-headless nginx

## Step 4: Start
SSH into NAS:
  cd /volume1/docker/treasure
  sudo bash start.sh

The script will:
  1. Load env
  2. Start backend (java -jar app.jar on port 8081) with nohup
  3. Install nginx config
  4. Reload nginx (frontend on port 8080)
  5. Health check backend

## Step 5: Verify
On NAS, check:
  curl http://127.0.0.1:8081/api/auth/me    # backend health
  curl http://127.0.0.1:8080/                # frontend

From your PC browser:
  http://192.168.31.215:8080/                # frontend
  Login: xiangwenqin / Xiangwen@123

## Logs
  Backend:  /volume1/docker/treasure/logs/backend.log
  nginx:    sudo tail -f /var/log/nginx/treasure.error.log

## Stop
  cd /volume1/docker/treasure
  sudo bash stop.sh
'@
[System.IO.File]::WriteAllText((Join-Path $outDir "DEPLOY.md"), $deployMd, [System.Text.UTF8Encoding]::new($false))
Ok "DEPLOY.md written"

# ========== 8. Copy to NAS via SMB (best effort) ==========
Step "8. Try copying to NAS via SMB"
$nasPath = "\\192.168.31.215\docker\treasure\bare"
try {
    if (Test-Path "\\192.168.31.215\docker\treasure") {
        if (Test-Path $nasPath) { Remove-Item -Recurse -Force $nasPath }
        New-Item -ItemType Directory -Path $nasPath -Force | Out-Null
        $robocopyArgs = @($outDir, $nasPath, "/MIR", "/R:3", "/W:2")
        & robocopy @robocopyArgs | Out-Null
        Ok "Copied to $nasPath"
    } else {
        Write-Host "  [WARN] NAS share not accessible. Please copy manually."
    }
} catch {
    Write-Host "  [WARN] Copy failed: $_"
    Write-Host "  Please copy $outDir manually to NAS"
}

# ========== Done ==========
Step "Done"
Write-Host ""
Write-Host "===========================================" -ForegroundColor Green
Write-Host "  Deploy package ready!" -ForegroundColor Green
Write-Host "===========================================" -ForegroundColor Green
Write-Host ""
Write-Host "Local package: $outDir"
Get-ChildItem $outDir | Select-Object Name, @{N="SizeMB";E={[math]::Round($_.Length/1MB,2)}} | Format-Table -AutoSize
Write-Host ""
Write-Host "Next steps:"
Write-Host "  1. Copy '$outDir' to NAS at \\192.168.31.215\docker\treasure\bare\"
Write-Host "  2. SSH to NAS: cd /volume1/docker/treasure && cp bare/.env.example bare/.env"
Write-Host "  3. Install Java 17 + nginx on NAS (UGOS App Center)"
Write-Host "  4. On NAS: cd /volume1/docker/treasure/bare && sudo bash start.sh"
Write-Host "  5. Access: http://192.168.31.215:8080"
Write-Host ""
Write-Host "See $outDir\DEPLOY.md for details"
'@
[System.IO.File]::WriteAllText((Join-Path $outDir "DEPLOY-NAS-BARE.md"), $deployMd, [System.Text.UTF8Encoding]::new($false))
Ok "DEPLOY-NAS-BARE.md written"

# 閲嶆柊璺戯紙瀹為檯鎵撳寘姝ラ鍦ㄤ笂闈?1-7锛? 鎷疯礉鏄彟涓€涓锛屼笅闈?8 宸插寘鍚級
# 杩欓噷涓嶅啀閲嶅鍐?8锛岄伩鍏嶈鐩?