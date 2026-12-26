-- 用户名 / 昵称可修改 + 用户名 30 天冷却
-- 目标库：dev_db（NAS 192.168.31.215）
-- 执行前请先备份（db-backup.py）。
--
-- 变更内容：
--   users 表新增 username_changed_at（最近一次修改用户名的时刻）
--   为 NULL 表示从未改过用户名，可随时修改第一次
--
-- 说明：
--   * 用户名的全局唯一性由已有唯一索引 uk_users_username 保证，本 SQL 不改索引
--   * 30 天冷却规则由应用层实现（app.user.username-change-interval-days，默认 30）

ALTER TABLE users
  ADD COLUMN username_changed_at datetime(6) NULL COMMENT '最近一次修改用户名的时刻（30 天冷却用）';
