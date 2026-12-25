package com.xwq.intelligence.user;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * C3: 启动时确保 {@code users.wx_openid} 的唯一索引存在。
 *
 * <p>实体里刻意没有声明 {@code unique = true}（避免 Hibernate 在 ddl-auto=update 下重建索引），
 * 唯一性此前只靠手工执行 {@code deploy/sql/2026-12-20-wx-binding.sql}。一旦换库 / 还原备份
 * 忘了执行这份 SQL，两个账号可能绑到同一个 openid，微信登录就会被冒用。</p>
 *
 * <p>这里在启动完成后做一次幂等检查：索引已存在则什么都不做；缺失则尝试补建，
 * 补建失败（例如历史数据里已有重复 openid）只打 ERROR 日志，不阻断服务启动。</p>
 */
@Component
public class WxOpenidIndexEnsurer {

    private static final Logger log = LoggerFactory.getLogger(WxOpenidIndexEnsurer.class);
    private static final String INDEX_NAME = "uk_users_wx_openid";

    private final JdbcTemplate jdbcTemplate;

    public WxOpenidIndexEnsurer(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void ensureUniqueIndex() {
        try {
            List<String> names = jdbcTemplate.queryForList(
                "SELECT DISTINCT index_name FROM information_schema.statistics " +
                "WHERE table_schema = DATABASE() AND table_name = 'users' " +
                "AND column_name = 'wx_openid' AND non_unique = 0",
                String.class);
            if (!names.isEmpty()) {
                log.debug("users.wx_openid unique index present: {}", names);
                return;
            }
            jdbcTemplate.execute("CREATE UNIQUE INDEX " + INDEX_NAME + " ON users (wx_openid)");
            log.warn("[WxOpenidIndexEnsurer] users.wx_openid 缺少唯一索引，已自动创建 {}", INDEX_NAME);
        } catch (Exception e) {
            log.error("[WxOpenidIndexEnsurer] users.wx_openid 唯一索引检查/创建失败（请手工执行 deploy/sql/2026-12-20-wx-binding.sql）：{}",
                e.getMessage());
        }
    }
}
