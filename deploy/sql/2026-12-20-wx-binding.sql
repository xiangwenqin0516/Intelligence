-- ============================================================================
-- 微信账号绑定 v2 —— 数据模型变更
-- 2026-12-20
-- ============================================================================
-- 说明：
--   * users 表的两个新列（wx_unionid / wx_bound_at）与 wx_bind_logs 表
--     由 Hibernate ddl-auto=update 自动创建，不需要这里手工建。
--   * 本脚本只负责 Hibernate 不管的部分：openid 唯一索引 + 存量数据盘点。
--   * 在 NAS 的 dev_db 上执行；先跑第 1 步确认无脏数据，再跑第 2 步。
-- ============================================================================

-- 1) 存量脏数据检查：同一个 openid 绑了多个账号。
--    必须返回 0 行才能继续；若有条目，先合并/清理再建唯一索引。
SELECT wx_openid, COUNT(*) AS cnt
FROM users
WHERE wx_openid IS NOT NULL AND wx_openid <> ''
GROUP BY wx_openid
HAVING cnt > 1;

-- 2) openid 唯一索引。
--    MySQL 唯一索引允许多个 NULL，未绑定微信的账号（wx_openid IS NULL）不受影响。
--    并发下两个请求同时绑同一个 openid，靠这个索引兜底（服务层只做前置快速失败）。
--    索引已存在时本句会报 1061 Duplicate key name，属预期，直接跳过即可。
CREATE UNIQUE INDEX uk_users_wx_openid ON users (wx_openid);

-- 3) 回填存量账号的绑定时间（wx_bound_at 新列为 NULL，用 updated_at 近似）。
UPDATE users
SET wx_bound_at = updated_at
WHERE wx_openid IS NOT NULL AND wx_openid <> ''
  AND wx_bound_at IS NULL;

-- 4) 存量影子账号盘点。
--    v2 起 wx-login 不再自动创建 wx_xxxxxx 账号，未绑定一律返回 WX_NOT_BOUND(1034)。
--    2026-12-20 实测：库里只有 2 个 wx_ 账号（id 11 / 12），均为自动化巡检产生的
--    测试残留、已禁用（status=0）、零业务数据，可直接删除或保留禁用。
SELECT id, username, status, created_at, last_login_at, wx_bound_at
FROM users
WHERE username LIKE 'wx\\_%';

-- 5) 审计表确认（首次启动后由 Hibernate 建表，这里只做检查）。
-- SELECT * FROM wx_bind_logs ORDER BY created_at DESC LIMIT 20;
