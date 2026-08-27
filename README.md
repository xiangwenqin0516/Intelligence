# Intelligence

> 个人 App 后端服务

## 技术栈

- **Spring Boot** 4.1.1
- **Java** 17
- **MySQL** 8（Docker 部署在 NAS）
- **Spring Data JPA** / JDBC
- **Spring Web MVC**
- **Lombok**
- **Maven**

## 环境要求

- JDK 17+
- Maven 3.6+（或直接用项目自带的 `mvnw` / `mvnw.cmd`）
- MySQL 8（推荐用 Docker 部署在局域网 NAS 上）

## 配置

所有配置在 `src/main/resources/application.yml`，关键参数支持通过环境变量覆盖：

| 环境变量 | 默认值 | 说明 |
| --- | --- | --- |
| `DB_HOST` | `192.168.1.100` | MySQL 主机地址（NAS 局域网 IP） |
| `DB_PORT` | `3306` | MySQL 端口 |
| `DB_NAME` | `dev_db` | 数据库名 |
| `DB_USER` | `dev` | 用户名 |
| `DB_PASSWORD` | `Dev#Pass123` | 密码（**请修改**） |
| `SERVER_PORT` | `8080` | 应用端口 |

**Windows PowerShell 启动时覆盖：**

```powershell
$env:DB_HOST="192.168.1.50"; .\mvnw.cmd spring-boot:run
```

**Linux / macOS：**

```bash
DB_HOST=192.168.1.50 ./mvnw spring-boot:run
```

## 本地启动

```bash
# 1. 确保 MySQL 已启动并能连通
Test-NetConnection -ComputerName 192.168.1.100 -Port 3306   # PowerShell

# 2. 启动应用
.\mvnw.cmd spring-boot:run    # Windows
./mvnw spring-boot:run        # Linux / macOS
```

访问 <http://localhost:8080>

## 打包运行

```bash
.\mvnw.cmd clean package
java -jar target\Intelligence-0.0.1-SNAPSHOT.jar
```

## 目录结构

```
src/
├── main/
│   ├── java/com/xwq/intelligence/    # 业务代码
│   │   └── IntelligenceApplication.java
│   └── resources/                    # 配置和静态资源
│       ├── application.yml
│       ├── static/                   # 静态资源
│       └── templates/                # 模板文件
└── test/                             # 测试代码
```

## 许可证

[MIT](./LICENSE)
