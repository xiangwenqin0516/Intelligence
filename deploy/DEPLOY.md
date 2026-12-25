# 百宝箱 - NAS 部署指南

## 部署目标

- **NAS**：绿联 4800Plus（192.168.31.215）
- **后端**：Spring Boot 4.1.1 + Java 17，监听 8080
- **前端**：React + Vite 构建的静态文件，由 nginx 容器服务（80 端口）
- **数据库**：复用 NAS 上已有的 MySQL 容器（`192.168.31.215:3306`，库 `dev_db`）
- **网络**：浏览器打开 `http://192.168.31.215` 直接访问

## 部署方式

### 方式 A：一键脚本（推荐，本地 Windows）

**前置条件**：
- 绿联 NAS 控制台 → 文件管理 → 共享文件夹 → SMB 共享已启用
- 共享里创建一个 `treasure` 子目录（路径举例：`/volume1/docker/treasure`）
- 在 Windows 资源管理器能访问 `\\192.168.31.215\docker\treasure`

**执行**（PowerShell）：
```powershell
cd D:\Code\GitCode\Intelligence
powershell -ExecutionPolicy Bypass -File .\deploy\deploy-to-nas.ps1
```

脚本会自动：
1. 编译后端 jar（首次 3-5 分钟）
2. 构建前端 dist
3. 准备部署包到 `C:\Users\xxx84\AppData\Local\Temp\treasure-deploy\`
4. 用 robocopy 同步到 NAS 的 `\\192.168.31.215\docker\treasure\`
5. 打印 NAS 上启动的指令

**然后** SSH 到 NAS：
```bash
ssh 192.168.31.215  # 用绿联 NAS 用户名
cd /volume1/docker/treasure
docker compose up -d --build
docker compose logs -f
```

### 方式 B：绿联 NAS 控制台（无 SSH）

1. **绿联云 → Docker → Compose → 新建**
2. 路径选择 `/volume1/docker/treasure`
3. 上传 `docker-compose.yml` + `.env`
4. 启动

### 方式 C：完全手动（不推荐）

不用脚本，手动 build → scp → docker compose。

## 部署包结构

部署到 NAS 后目录结构：

```
treasure/
├── app.jar                          # 后端 jar (135MB)
├── dist/                            # 前端构建产物
│   ├── index.html
│   └── assets/
├── Dockerfile.backend               # 后端 Docker 镜像构建
├── Dockerfile.frontend              # 前端 Docker 镜像构建
├── nginx.conf                       # 前端 nginx 配置
├── docker-compose.yml               # 编排
└── .env                             # 环境变量
```

`docker-compose.yml` 用 `network_mode: host` 让两个容器**直接用 NAS 的网络栈**，无需端口映射：
- backend 容器监听 8080
- frontend 容器监听 80
- 直接访问 NAS 宿主机 IP `192.168.31.215` 即可

## 关键配置项（`.env`）

```bash
# ===== 数据库：连 NAS 上已有的 MySQL =====
DB_HOST=192.168.31.215
DB_PORT=3306
DB_NAME=dev_db
DB_USER=dev
DB_PASSWORD=<你在 dev_db 库用的密码，见 deploy/.env>

# ===== JWT 签名密钥（HS256，至少 32 字节）=====
JWT_SECRET=<随机生成>

# ===== Vault AES-256 主密钥（Base64 编码的 32 字节）=====
# ⚠️ 一定要和本地 .env 里的保持一致！否则所有已加密的密码全废
VAULT_MASTER_KEY=<从本地 .env 复制>
```

**生成随机密钥**（PowerShell）：
```powershell
# JWT_SECRET
[Convert]::ToBase64String((1..48 | ForEach-Object { Get-Random -Maximum 256 }))

# VAULT_MASTER_KEY
[Convert]::ToBase64String((1..32 | ForEach-Object { Get-Random -Maximum 256 }))
```

**关键**：**`VAULT_MASTER_KEY` 必须和你本地 `.env` 里的一模一样**。改了的话，之前 dev_db 库里的加密数据全废。

## 第一次部署（全新 NAS）

如果你的 NAS 还没装 MySQL：可以选方式 B 启用"完整部署"（含 MySQL 容器），参见 `docker-compose.full.yml`（未提供，需要时复制 docker-compose.yml 加 mysql service 即可）。

## 访问入口

部署完成后：
- **前端**：浏览器打开 `http://192.168.31.215`
- **后端 API 直连**：`http://192.168.31.215:8080/api/...`（调试时用）
- **绿联 NAS 控制台**：`https://192.168.31.215:4443/` 或 `https://find.ugoslink.com/`
- **登录账号**：用你本地 dev_db 库里的用户，例如 `xiangwenqin / Xiangwen@123`

## 升级流程

代码改了之后：
1. 重新跑 `deploy-to-nas.ps1`（会重新 build + 覆盖 NAS 文件）
2. 在 NAS 上 `cd /volume1/docker/treasure && docker compose up -d --build`
3. 看日志 `docker compose logs -f treasure-backend`

## 常见问题

**Q: 浏览器访问 502？**
A: backend 没起来。看 `docker compose logs treasure-backend`，大概率是数据库连不上（DB_HOST 错了）。

**Q: 跨域报错？**
A: `.env` 里 `APP_CORS_ALLOWED_ORIGINS` 留空（同源部署）或者填具体域名。

**Q: 登录后看不到数据？**
A: 检查 `.env` 里 `DB_PASSWORD` 是否和 dev_db 库匹配。

**Q: 怎么进入 NAS 容器调试？**
A: 绿联云 → Docker → 容器 → 选 treasure-backend → "终端"按钮（web shell）。

**Q: 想换端口？**
A: 改 nginx.conf 里 `listen 80` 改成 8080 之类 + 同步改 .env 里的 APP_CORS_ALLOWED_ORIGINS。

**Q: 想加 HTTPS？**
A: 部署一个 nginx 反向代理容器，配置 SSL 证书，把 443 转 80。绿联 NAS 自带"反向代理"应用也能做。

## 数据备份 / 恢复

NAS 账号是 nologin、OpenCLI 没有 exec，也没装 mysql 客户端，所以走 `dev_db` 的 `dev` 账号（有 `dev_db.*` 全部权限）从本机直连 3306 做逻辑备份，使用 `db-backup.py` / `db-restore.py`（pymysql，生成 mysqldump 等价的 DROP TABLE + CREATE TABLE + 批量 INSERT 的 .sql.gz）。

脚本本体放在 `D:\data\script\`（仓库外）：`db-backup.py`、`db-restore.py`；DB 凭据仍从仓库 `deploy/.env` 读取（`--env` 可覆盖），`--stop-backend` 从同目录加载 `nas-deploy.py`。

```powershell
# 备份：默认输出到 D:\data\db_backup\<db>_<YYYYMMDD-HHMMSS>.sql.gz（仓库外的独立目录，含用户数据和密文，禁止入库/外传）
python D:/data/script/db-backup.py
python D:/data/script/db-backup.py --keep 14           # 只保留最新 14 份
python D:/data/script/db-backup.py --tag manual        # 文件名带标签
python D:/data/script/db-backup.py --out D:\other_dir  # 覆盖输出目录

# 恢复前先验证备份能还原（影子表 __rst_test_* 回放 + 行数比对，然后自动删掉，不动真实表）
python D:/data/script/db-restore.py D:\data\db_backup\dev_db_20261225-192706.sql.gz --dry-run
python D:/data/script/db-restore.py D:\data\db_backup\dev_db_20261225-192706.sql.gz --rehearse
python D:/data/script/db-restore.py D:\data\db_backup\dev_db_20261225-192706.sql.gz --rehearse --env deploy/.env

# 真正恢复：默认会先自动做一份 dev_db_prerestore_*.sql.gz 快照（同样落在 D:\data\db_backup），并要求手动输入库名确认
python D:/data/script/db-restore.py D:\data\db_backup\dev_db_20261225-192706.sql.gz
# 一口气停后端→恢复→起后端（OpenCLI 令牌从 --token 或 UG_TOKEN 取）
python D:/data/script/db-restore.py <file> --yes --stop-backend --token ugpoa_v1....
```

说明：只备份 `dev_db` 这一个库（`dev` 账号没有全局权限，不含账号/权限）；不包含视图/触发器/存储过程/事件（当前库为 0，脚本会在头部标注）；恢复不会删除库里"备份之后新建的表"，会在输出里列出来。

### 每天自动备份（本机 Windows 计划任务）

任务名 `Treasure DB Daily Backup`，两个触发器，都以当前用户身份执行同一命令：

- 登录后 5 分钟（LogonTrigger，Delay = PT5M，`PARADIS\xxx84`）—— 等价于「开机后 5 分钟」，因为任务需要登录会话；
- 每天 03:00（CalendarTrigger）。

```
C:\windows\py.exe -3 D:\data\script\db-backup.py --out D:\data\db_backup --keep-days 10 --log D:\data\db_backup\backup.log
```

- `--out D:\data\db_backup`：备份与日志统一落在 `D:\data\db_backup\`。
- `--keep-days 10`：删除文件名时间戳早于「现在 − 10 天」的**自动备份** `dev_db_YYYYMMDD-HHMMSS.sql.gz`，只保留最近 10 天；带 `--tag`（`manual` / `prerestore`）的文件不参与自动清理，需要手工删。
- `--log`：每次备份结果追加到 `D:\data\db_backup\backup.log`（成功/失败都会记）。
- 运维命令：
  ```powershell
  schtasks /Query /TN "Treasure DB Daily Backup" /V /FO LIST   # 查看下次/上次运行、Last Result
  schtasks /Run /TN "Treasure DB Daily Backup"                 # 立即跑一次
  schtasks /Change /TN "Treasure DB Daily Backup" /ST 03:30    # 改每日触发时间（登录后 5 分钟的触发器不受影响）
  schtasks /Delete /TN "Treasure DB Daily Backup" /F           # 删除任务
  ```
- 限制：任务为 Interactive only（当前用户需处于登录会话；锁屏不影响，重启后停在登录界面则不会运行）；备份只落在本机 `D:\data\db_backup\`，暂无异地 / NAS 副本。
