# 百宝箱 — 项目设计文档

> 版本：v1.0  
> 状态：待评审

---

## 1. 项目概览

**百宝箱** 是一个个人向的 Web 应用，包含两大模块：

| 模块 | 说明 |
| --- | --- |
| **用户中心** | 注册、登录、修改密码、用户组管理 |
| **密码保管箱** | 每个用户独立保管自己的账号密码，按"应用"分类组织，列表脱敏、点按钮可解密 |

**核心特征**：
- 单租户（个人 / 家庭使用），但已为多用户隔离做好数据模型
- 部署在家中 NAS + Windows PC，局域网访问
- 所有数据自托管，不上云

---

## 2. 技术栈

| 层 | 选型 | 理由 |
| --- | --- | --- |
| 后端框架 | Spring Boot 4.1.1 + Java 17 | 已就位 |
| 安全 | Spring Security 6 + JJWT | JWT 无状态认证 |
| ORM | Spring Data JPA + Hibernate 6 | 已就位 |
| 数据库 | MySQL 8（Docker on NAS） | 已部署 |
| 密码哈希 | BCrypt（Spring Security 内置） | 用户密码 |
| 字段加密 | AES-256-GCM（保管箱走服务层显式加解密；证件卡包仍用 JPA `AttributeConverter`） | 保管箱密码与用户名 |
| 校验 | `spring-boot-starter-validation` | 需新增 |
| 工具 | Lombok | 已就位 |
| 前端框架 | React 18 + TypeScript + Vite | 主流、快 |
| UI 库 | Ant Design 5 | 组件齐全 |
| 状态管理 | Zustand | 轻量 |
| 路由 | React Router v6 | 标配 |
| HTTP | Axios + 拦截器 | JWT 自动注入 |
| 构建 | Vite | 快 |

---

## 3. 系统架构

```
┌────────────────────────────────────────────────────────┐
│  Browser (React + Ant Design)                          │
│  - React Router (路由)                                 │
│  - Zustand (用户状态)                                  │
│  - Axios (HTTP + JWT 拦截器)                           │
└─────────────────────────┬──────────────────────────────┘
                          │ HTTP + Authorization: Bearer <JWT>
┌─────────────────────────▼──────────────────────────────┐
│  Spring Boot Backend                                    │
│  ┌──────────────────────────────────────────────┐      │
│  │ Controller → Service → Repository → Entity   │      │
│  │       ↑                                       │      │
│  │  GlobalExceptionHandler (统一异常)            │      │
│  └──────────────────────────────────────────────┘      │
│  ┌────────────┐  ┌────────────┐  ┌────────────┐        │
│  │  Security  │  │   JPA      │  │ Validation │        │
│  │  Filter    │  │ Converter  │  │            │        │
│  │  (JWT)     │  │ (AES)      │  │            │        │
│  └────────────┘  └────────────┘  └────────────┘        │
└─────────────────────────┬──────────────────────────────┘
                          │ JDBC
┌─────────────────────────▼──────────────────────────────┐
│  MySQL 8 (Docker on NAS)                                │
└─────────────────────────────────────────────────────────┘
```

**关键设计点**：
- 前端 SPA + 后端 REST，前后端解耦
- JWT 放 `Authorization` header，不依赖 Cookie，避免 CSRF
- 全局异常处理，业务异常不泄露堆栈
- 实体（Entity）只在数据层流转，Controller 一律返回 DTO

---

## 4. 数据库设计

### 4.1 核心表

```
users                              user_groups
┌────────────────────────┐        ┌──────────────────────┐
│ id (PK)                │        │ id (PK)              │
│ username (UNIQUE)      │        │ name (UNIQUE)        │
│ password_hash          │◄──┐    │ description          │
│ email                  │   │    │ created_at, updated_at│
│ display_name           │   │    └──────────┬───────────┘
│ role (USER / ADMIN)    │   │               │
│ status (1/0)           │   │               │ M:N
│ failed_attempts        │   │               │
│ locked_until           │   │    ┌──────────▼────────────┐
│ created_at, updated_at │   │    │ user_group_members    │
│ last_login_at          │   │    │ id (PK)               │
└────────────────────────┘   └────┤ user_id (FK)         │
                                 │ group_id (FK)         │
                                 │ created_at            │
                                 │ UNIQUE(user_id, group)│
                                 └───────────────────────┘

vault_apps                         vault_items
┌────────────────────────┐        ┌──────────────────────────┐
│ id (PK)                │        │ id (PK)                  │
│ user_id (FK → users)   │──┐     │ app_id (FK → vault_apps) │
│ name                   │  │     │ user_id (FK → users)     │ 冗余，便于过滤
│ description            │  │     │ username                 │ 明文（可空）
│ icon (emoji)           │  │     │ username_cipher          │ AES-256-GCM（用户名加密时非空）
│ created_at, updated_at │  │     │ username_encrypted       │ bit(1) 是否加密用户名
└────────────────────────┘  │     │ password_encrypted       │ AES-256-GCM
        ▲                   │     │ key_type                 │ MASTER / USER
        │ 1:N               │     │ url                      │
        │                   │     │ notes (TEXT)             │
        │                   │     │ created_at, updated_at   │
        │                   └────►└──────────────────────────┘
        │                         INDEX (user_id)
        └───────────────────────── INDEX (app_id, user_id)

vault_user_keys
┌────────────────────────┐
│ id (PK)                │
│ user_id (FK → users)   │ UNIQUE(user_id)
│ salt                   │ PBKDF2 盐（Base64）
│ iterations             │ PBKDF2 迭代次数
│ key_check              │ 用派生密钥加密的固定常量
│ created_at, updated_at │
└────────────────────────┘
```

> `vault_user_keys` **不保存密钥本身**，只保存盐、迭代次数与校验密文。
> 密钥由用户自己保管在客户端，每次保管箱请求通过 `X-Vault-Key` 头带上。


### 4.2 表说明

| 表 | 说明 |
| --- | --- |
| `users` | 用户主表，`username` 明文，`password_hash` BCrypt |
| `user_groups` | 用户组，可用于权限/分类（v1 不强制使用） |
| `user_group_members` | 用户-组关联表 |
| `vault_apps` | 密码保管箱中的"应用"（微信、GitHub…），每个用户独立 |
| `vault_items` | 具体的一条账号密码记录，按 `app_id` 归类，按 `user_id` 隔离 |
| `vault_user_keys` | 用户自定义保管箱密钥的配置（只存盐 + 迭代次数 + 校验密文，**不存密钥**） |

### 4.3 字段约束

- `username`: 3-50 字符，仅字母数字下划线，唯一
- `password`: 注册时 8-64 字符，含大小写+数字+特殊字符
- `vault_items.password_encrypted`: 加密后存 Base64，密文+IV+tag

---

## 5. REST API 设计

所有响应统一格式：
```json
{ "code": 0, "message": "ok", "data": { ... } }
```

### 5.1 认证

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/auth/register` | 注册（首注册用户自动为 ADMIN） |
| POST | `/api/auth/login` | 登录，返回 JWT |
| GET | `/api/auth/me` | 当前登录用户信息（需 JWT） |
| POST | `/api/auth/change-password` | 修改自己的密码 |
| POST | `/api/auth/logout` | 前端清 token，后端无状态 |

### 5.2 用户管理（需 ADMIN）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/users` | 列表（分页） |
| GET | `/api/users/{id}` | 详情 |
| PUT | `/api/users/{id}` | 修改（角色、状态、显示名） |
| DELETE | `/api/users/{id}` | 删除（不能删自己） |
| POST | `/api/users/{id}/unlock` | 解锁账号 |

### 5.3 用户组（需 ADMIN）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/groups` | 列表 |
| POST | `/api/groups` | 新建 |
| PUT | `/api/groups/{id}` | 修改 |
| DELETE | `/api/groups/{id}` | 删除 |
| POST | `/api/groups/{id}/members` | 加成员 |
| DELETE | `/api/groups/{id}/members/{userId}` | 移除成员 |

### 5.4 密码保管箱（需登录）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/vault/apps` | 当前用户的应用列表 |
| POST | `/api/vault/apps` | 新建应用 |
| PUT | `/api/vault/apps/{id}` | 修改 |
| DELETE | `/api/vault/apps/{id}` | 删除（连同条目） |
| GET | `/api/vault/items?appId=&keyword=&reveal=` | 列表（默认脱敏）；`reveal=true` 时**整页全部明文**返回 |
| GET | `/api/vault/items/{id}` | 详情（默认脱敏） |
| GET | `/api/vault/items/{id}/reveal` | **单条**获取明文密码 |
| POST | `/api/vault/items` | 新建条目 |
| PUT | `/api/vault/items/{id}` | 修改 |
| DELETE | `/api/vault/items/{id}` | 删除 |
| GET | `/api/vault/key` | 自定义密钥状态（`enabled` / `keyValid` / 时间戳） |
| POST | `/api/vault/key` | 启用或更换自定义密钥（`key`、更换时需 `currentKey`、`encryptUsernames`） |
| DELETE | `/api/vault/key` | 停用自定义密钥（`currentKey` 可放请求体或 `X-Vault-Key` 头） |

> **自定义密钥**：用户可以给自己的保管箱设一把只有自己知道的密钥。密钥**只存在用户设备上**，
> 服务端只保存 PBKDF2 盐 + 迭代次数 + 校验密文，整库被拖走也解不开任何条目。
> 客户端每次保管箱请求通过 `X-Vault-Key` 头带上密钥（Base64 编码的 UTF-8 字节）。
> 条目级开关 `encryptUsername` 决定**用户名**是否也加密入库（加密时 `username` 列为 NULL）。
>
> 三种取密钥的情况要分清：
> - **没带密钥**：条目照常列出，用户名留空并标记 `locked=true`，引导用户去输入密钥；
> - **带错了**：直接返回 `1104 VAULT_KEY_INVALID`，避免整页静默变成「全是 🔒」；
> - **没带就要求写入**：返回 `1103 VAULT_KEY_REQUIRED`，不会写出解不开的密文。

> **关键**：列表里 `password` 字段默认是 `******` 脱敏字符串。两种解密方式：
> - **单条**：点条目的 👁 按钮 → `GET /api/vault/items/{id}/reveal`
> - **批量**：列表顶部"显示所有密码"开关 → `GET /api/vault/items?reveal=true`
>
> 两种方式都会写入应用日志（INFO 级别，记录 userId + itemId + 时间 + IP），便于事后追溯。批量解密时日志里记录的是被解密的条目 ID 列表，不会把密码本身写进日志。

---

## 6. 页面设计

### 6.1 路由表

| 路径 | 页面 | 权限 |
| --- | --- | --- |
| `/login` | 登录页 | 公开 |
| `/register` | 注册页 | 公开（首注册为 ADMIN） |
| `/` | → `/vault` | 需登录 |
| `/vault` | 保管箱首页（我的所有条目） | 需登录 |
| `/vault/apps` | 应用管理（增/删/改） | 需登录 |
| `/vault/apps/:id` | 单个应用下的条目 | 需登录 |
| `/vault/items/new?appId=` | 新建条目 | 需登录 |
| `/vault/items/:id` | 条目详情/编辑 | 需登录 |
| `/profile` | 个人中心（改密码） | 需登录 |
| `/admin/users` | 用户管理 | 需 ADMIN |
| `/admin/groups` | 用户组管理 | 需 ADMIN |

### 6.2 关键页面示意

**登录页 `/login`**
- 用户名 + 密码 + 登录按钮 + "去注册"链接
- 失败 5 次锁定 15 分钟

**保管箱首页 `/vault`**
- 顶部：搜索框 + "新建应用"按钮 + **"显示所有密码"开关**（批量解密当前页所有条目）
- 左侧：应用分类树（按应用筛选）
- 右侧：当前筛选下的条目列表（表格）
  - 列：应用图标+名称 / 用户名 / 密码（脱敏+👁按钮） / 备注 / 操作（编辑/删除）
  - 顶部 Tab 切换"按应用"/"全部"
  - 密码列支持：**单条 👁 显示** / **批量开关显示所有** / **再次点击隐藏**（切回脱敏）

**条目详情/编辑 `/vault/items/:id`**
- 表单：应用（下拉）/ 用户名 / 密码（带强度条+生成器）/ URL / 备注
- 保存/取消

**用户管理 `/admin/users`**
- 表格 + 新建按钮
- 操作：编辑、启用/禁用、解锁、删除

---

## 7. 安全设计

### 7.1 密码处理

| 场景 | 算法 | 存储 |
| --- | --- | --- |
| 用户登录密码 | BCrypt（强度 10） | `users.password_hash` |
| 保管箱条目密码 | AES-256-GCM | `vault_items.password_encrypted`（密文+IV+tag Base64） |
| 保管箱条目用户名（可选） | AES-256-GCM | `vault_items.username_cipher` |
| 用户自定义保管箱密钥 | PBKDF2-HMAC-SHA256（默认 210000 次迭代） | 派生结果只驻留进程内存；库里只有盐 + 迭代次数 + 校验密文 |
| JWT | HS256 | 无存储（无状态） |

**条目用哪把密钥加密**：由条目自己的 `vault_items.key_type` 决定（`MASTER` = 服务端主密钥，
`USER` = 用户自定义密钥），不是按「当前用户是否启用了自定义密钥」去猜——
这样即使重加密中途失败，存量数据也仍能解开。切换密钥时会把条目里**所有**密文整体迁移，
不允许出现「密码用旧钥、用户名用新钥」的混合状态。

**AES 主密钥**：
- 32 字节（256 bit），从环境变量 `VAULT_MASTER_KEY` 读取
- 应用启动时校验长度，启动失败则拒绝
- **不进** git / yml / 任何文件

### 7.2 认证流程

```
注册/登录成功 → 服务端签发 JWT(包含 userId, role, exp)
                ↓
        前端存 localStorage
                ↓
        每次请求 Header 带 Authorization: Bearer <jwt>
                ↓
        JwtAuthFilter 解析 → 设置 SecurityContext
                ↓
        Controller 执行业务
```

### 7.3 防护措施

| 风险 | 措施 |
| --- | --- |
| 密码泄露 | BCrypt（用户密码）、AES（条目密码） |
| 未授权访问 | JWT 过滤器拦截 + 角色注解 |
| SQL 注入 | JPA 参数化查询 + 实体字段约束 |
| XSS | 前端 React 默认转义 + Ant Design |
| CSRF | 无 Cookie 认证，天然免疫 |
| 暴力破解 | 5 次失败锁定 15 分钟 |
| 跨域 | CORS 配置仅允许前端 origin |
| 密码明文日志 | Logback 屏蔽 password 字段 |

### 7.4 权限模型

#### 核心原则

1. **最小权限**：默认无权限，按需授予
2. **数据隔离**：保管箱数据按 `user_id` 严格隔离，**无任何跨用户权限**（包括管理员）
3. **角色简单**：v1 内置 `ADMIN` 和 `USER` 两个角色，不开放自定义
4. **可扩展**：用细粒度权限码（permission key）而非纯角色判断，未来加自定义角色无需改业务代码
5. **用户组 v1 不参与权限判定**：仅作为组织/分类用途（"家人"、"工作"），方便 admin 整理账号

#### 权限码定义

```
# 用户相关
USER_READ_OWN         # 读自己的资料
USER_UPDATE_OWN       # 改自己（密码、显示名、邮箱）
USER_READ_ALL         # 读所有用户列表/详情
USER_CREATE           # 创建用户（管理员代创建）
USER_UPDATE_ALL       # 改任意用户（角色、状态、显示名）
USER_DELETE           # 删除用户
USER_UNLOCK           # 解锁被锁定的账号

# 用户组相关
GROUP_READ            # 读用户组
GROUP_CREATE          # 建用户组
GROUP_UPDATE          # 改用户组
GROUP_DELETE          # 删用户组
GROUP_MANAGE_MEMBERS  # 加减组成员

# 保管箱相关（所有登录用户都有）
VAULT_APP_CRUD_OWN    # 增删改查自己的应用
VAULT_ITEM_CRUD_OWN   # 增删改查自己的条目
VAULT_ITEM_REVEAL_OWN # 解密自己条目的密码
```

> ⚠️ **没有 `VAULT_*_ALL`**：保管箱数据永远按用户隔离。

#### 角色 → 权限映射

| 权限码 | USER | ADMIN |
| --- | --- | --- |
| USER_READ_OWN | ✅ | ✅ |
| USER_UPDATE_OWN | ✅ | ✅ |
| USER_READ_ALL | — | ✅ |
| USER_CREATE | — | ✅ |
| USER_UPDATE_ALL | — | ✅ |
| USER_DELETE | — | ✅ |
| USER_UNLOCK | — | ✅ |
| GROUP_READ | — | ✅ |
| GROUP_CREATE | — | ✅ |
| GROUP_UPDATE | — | ✅ |
| GROUP_DELETE | — | ✅ |
| GROUP_MANAGE_MEMBERS | — | ✅ |
| VAULT_APP_CRUD_OWN | ✅ | ✅ |
| VAULT_ITEM_CRUD_OWN | ✅ | ✅ |
| VAULT_ITEM_REVEAL_OWN | ✅ | ✅ |

#### 边界规则（强约束）

| 规则 | 实现位置 | 原因 |
| --- | --- | --- |
| 不能删除最后一个 ADMIN | Service 层校验 | 防止"全无管理员"死锁 |
| 不能降级最后一个 ADMIN | Service 层校验 | 同上 |
| 不能删除/禁用自己 | Controller + Service 双校验 | 防止自锁 |
| 账号被禁用 → 旧 JWT 立即失效 | JWT 内置 `enabled` 字段，过滤器校验 | 及时止损 |
| 5 次登录失败 → 锁定 15 分钟 | `users.failed_attempts` + `locked_until` | 防暴力破解 |
| 登录接口不区分"用户不存在"和"密码错" | AuthService 统一返回 | 防账号枚举 |
| 任何跨用户的资源访问 → 404 而非 403 | Controller 全局异常处理 | 不泄露资源是否存在 |

### 7.5 权限矩阵（按操作）

| 操作 | USER | ADMIN |
| --- | --- | --- |
| 注册 | 仅首注册为 ADMIN | — |
| 登录 | ✅ | ✅ |
| 查看/修改自己的资料 | ✅ | ✅ |
| 修改自己的密码 | ✅ | ✅ |
| 增删改查自己的应用 | ✅ | ✅ |
| 增删改查自己的条目 | ✅ | ✅ |
| 解密自己的密码 | ✅ | ✅ |
| 查看用户列表 | ❌ | ✅ |
| 创建用户 | ❌ | ✅ |
| 修改/删除用户 | ❌ | ✅ |
| 解锁其他用户 | ❌ | ✅ |
| **查看其他用户的保管箱** | ❌ | **❌（硬约束）** |
| 管理用户组 | ❌ | ✅ |

### 7.6 实现方式（Spring Security 6）

```java
// User 实体
@Entity
public class User {
    @Enumerated(EnumType.STRING)
    private Role role;  // ADMIN / USER
    ...
}

// Role 枚举
public enum Role {
    ADMIN, USER
}

// 角色 → 权限码映射（启动时一次性构建）
public class RolePermissionMapping {
    private static final Map<Role, Set<String>> MAP = Map.of(
        Role.USER, Set.of(
            "USER_READ_OWN", "USER_UPDATE_OWN",
            "VAULT_APP_CRUD_OWN", "VAULT_ITEM_CRUD_OWN",
            "VAULT_ITEM_REVEAL_OWN"
        ),
        Role.ADMIN, Set.of(
            "USER_READ_OWN", "USER_UPDATE_OWN",
            "USER_READ_ALL", "USER_CREATE", "USER_UPDATE_ALL",
            "USER_DELETE", "USER_UNLOCK",
            "GROUP_READ", "GROUP_CREATE", "GROUP_UPDATE",
            "GROUP_DELETE", "GROUP_MANAGE_MEMBERS",
            "VAULT_APP_CRUD_OWN", "VAULT_ITEM_CRUD_OWN",
            "VAULT_ITEM_REVEAL_OWN"
        )
    );
    public static Set<String> getPermissions(Role role) { return MAP.get(role); }
}

// JwtAuthFilter：解析 token → 加载用户 → 注入 authorities
List<SimpleGrantedAuthority> authorities = RolePermissionMapping
    .getPermissions(user.getRole())
    .stream()
    .map(SimpleGrantedAuthority::new)
    .toList();

// Controller 用注解
@PreAuthorize("hasAuthority('USER_CREATE')")
@PostMapping("/api/users")
public UserDTO createUser(...) { ... }

@PreAuthorize("hasAuthority('VAULT_ITEM_CRUD_OWN')")
@GetMapping("/api/vault/items")
public List<VaultItemDTO> listMyItems(@AuthenticationPrincipal User me) {
    // 强制按当前 userId 过滤，不依赖注解兜底
    return vaultItemRepository.findByUserId(me.getId());
}
```

**关键防线**（双层防护）：

1. **注解层**：`@PreAuthorize` 拒绝无权调用
2. **业务层**：Repository 方法名带 `ByUserId`，自动按当前用户过滤
3. **响应层**：跨用户访问统一返回 404，**不区分 403 vs 404**，不泄露资源是否存在

任何一层失守，另一层兜底。这是数据隔离的"零信任"原则。

---

## 8. 实施计划

按以下阶段推进，每阶段交付可运行：

| 阶段 | 内容 | 验收标准 |
| --- | --- | --- |
| **P0** | 后端基建：common、security、exception、auth 模块 | `POST /api/auth/register` 和 `/api/auth/login` 可用 |
| **P1** | 用户管理 + 用户组 | 管理员能 CRUD 用户和组 |
| **P2** | 密码保管箱（应用 + 条目 + AES 加密） | 全流程 CRUD 跑通 |
| **P3** | 前端基建：Vite + React + Ant Design + 路由 + JWT 拦截 | 登录页能登录跳转到 `/vault`（占位页） |
| **P4** | 前端：用户中心页面（登录/注册/Profile/Admin） | 改密码、用户管理可用 |
| **P5** | 前端：保管箱页面（应用/条目/列表/详情） | 全功能可走通 |
| **P6** | 联调 + 端到端验证 | 完整流程跑一遍 |

每个 P 完成后会同步进展。

---

## 9. 后续可扩展（v1 不做）

- 密码分享（临时链接、过期）
- 浏览器扩展自动填充
- 移动 App（Flutter）
- TOTP 二次验证
- 数据导入导出
