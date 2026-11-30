-- =============================================================================
-- 清理审计模块遗留表
-- =============================================================================
-- 背景：审计模块（audit 项目 / 底稿 / 程序 / 调整分录 / LLM 调用 / 导入科目表）
--       已从代码中整体移除，这些表不再有实体映射，属于孤儿表。
--
-- 安全性：执行前请确认这些表当前都是空表（本次检查时 11 张表均为 0 行）。
--         若将来表里有数据，先备份再删：
--           mysqldump -u dev -p dev_db audit_project audit_working_paper ... > audit_backup.sql
--
-- 执行方式：
--   mysql -h <host> -u <user> -p dev_db < deploy/drop-audit-tables.sql
-- =============================================================================

SET FOREIGN_KEY_CHECKS = 0;

DROP TABLE IF EXISTS audit_adjustment_line;
DROP TABLE IF EXISTS audit_adjustment;
DROP TABLE IF EXISTS audit_field_value;
DROP TABLE IF EXISTS audit_working_paper;
DROP TABLE IF EXISTS audit_procedure;
DROP TABLE IF EXISTS audit_project;
DROP TABLE IF EXISTS audit_review_log;
DROP TABLE IF EXISTS audit_llm_finding;
DROP TABLE IF EXISTS audit_llm_call;
DROP TABLE IF EXISTS audit_ingested_coa;
DROP TABLE IF EXISTS audit_account_balance;

SET FOREIGN_KEY_CHECKS = 1;

-- 执行后校验：应返回 0 行
-- SELECT table_name FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name LIKE 'audit\_%';
