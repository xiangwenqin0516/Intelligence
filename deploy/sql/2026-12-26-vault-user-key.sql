-- 保管箱自定义密钥 + 条目级用户名加密
-- 目标库：dev_db（NAS 192.168.31.215）
-- 执行前请先备份（db-backup.py）。
--
-- 变更内容：
--   1. vault_items 新增 username_cipher / username_encrypted / key_type 三列
--   2. vault_items.username 改为可空（条目选择加密用户名时，明文列留空）
--   3. vault_items.password_encrypted 改为 TEXT（原 varchar(1024) 装不下 Base64 密文）
--   4. 新建 vault_user_keys 表（用户自定义密钥的盐 + 校验密文，**不含密钥本身**）
--   5. 存量 20 条记录标记为 key_type='MASTER'（服务端主密钥加密，与历史一致）

-- ---------- 1. vault_items 新增列 ----------
ALTER TABLE vault_items
  ADD COLUMN username_cipher TEXT NULL COMMENT '用户名密文（username_encrypted=1 时非空）',
  ADD COLUMN username_encrypted bit(1) NOT NULL DEFAULT b'0' COMMENT '该条目是否加密用户名',
  ADD COLUMN key_type varchar(16) NOT NULL DEFAULT 'MASTER' COMMENT '密文所用密钥：MASTER=服务端主密钥 / USER=用户自定义密钥';

-- ---------- 2. username 改为可空 ----------
-- 条目选择「加密用户名」时，用户名明文列必须能留空
ALTER TABLE vault_items MODIFY COLUMN username varchar(255) NULL COMMENT '用户名明文（加密时为 NULL）';

-- ---------- 3. 密码列放宽 ----------
-- AES-GCM 密文 = Base64(IV[12] || ciphertext || tag[16])，
-- 1024 字节明文 → Base64 后约 1408 字符，varchar(1024) 装不下
ALTER TABLE vault_items MODIFY COLUMN password_encrypted TEXT NOT NULL COMMENT '密码密文';

-- ---------- 4. 存量数据标记 ----------
-- 历史数据全部由服务端主密钥加密，key_type 必须是 MASTER
UPDATE vault_items SET key_type = 'MASTER' WHERE key_type IS NULL OR key_type = '';
UPDATE vault_items SET username_encrypted = b'0' WHERE username_cipher IS NULL;

-- ---------- 5. 新建 vault_user_keys 表 ----------
-- 只保存盐、迭代次数和校验密文；**不保存密钥本身**。
-- 数据库被整库拖走也无法解密任何条目。
CREATE TABLE IF NOT EXISTS vault_user_keys (
  id bigint NOT NULL AUTO_INCREMENT,
  user_id bigint NOT NULL,
  salt varchar(64) NOT NULL COMMENT 'PBKDF2 盐（Base64）',
  iterations int NOT NULL COMMENT 'PBKDF2 迭代次数',
  key_check varchar(256) NOT NULL COMMENT '用派生密钥加密的固定常量（校验密钥正确性）',
  created_at datetime(6) NOT NULL,
  updated_at datetime(6) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_vault_user_keys_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
