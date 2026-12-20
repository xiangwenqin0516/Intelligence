package com.xwq.intelligence.user;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 微信绑定 / 解绑的独立限流器。
 *
 * <p><b>为什么不用登录那套 {@code failedAttempts} / {@code lockedUntil}：</b>
 * 绑定接口同样要验密码，如果复用登录的失败计数，攻击者只要对着绑定接口狂试错误密码，
 * 就能把正常用户锁在门外（登录被锁 15 分钟），而攻击者自己什么都不损失。
 * 所以这里单独计数、单独限流，绑定失败不影响账号的正常登录。</p>
 *
 * <p>只统计<b>失败</b>次数：正常用户连续绑定成功不该被误伤。
 * 窗口内失败达到上限后，后续尝试直接拒绝，直到窗口过期。</p>
 *
 * <p>实现是进程内的 {@link ConcurrentHashMap}，单实例部署足够；
 * 多实例部署或需要跨重启保留时，应换成 Redis / 数据库实现。</p>
 */
@Component
public class WxBindRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(WxBindRateLimiter.class);

    /** 触发一次惰性清理的容量阈值，防止 map 无限增长 */
    private static final int CLEANUP_THRESHOLD = 2000;

    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    @Value("${app.wx.bind-max-attempts:5}")
    private int maxAttempts;

    @Value("${app.wx.bind-window-minutes:10}")
    private long windowMinutes;

    /**
     * 检查是否已被限流。被限流时抛 {@link ErrorCode#WX_BIND_RATE_LIMITED}。
     *
     * @param key 限流维度，已登录态用 {@code user:<id>}，未登录态用 {@code name:<username>}
     */
    public void check(String key) {
        if (key == null || key.isBlank()) {
            return;
        }
        Window w = windows.get(key);
        if (w == null) {
            return;
        }
        if (w.isExpired(windowMinutes)) {
            windows.remove(key, w);
            return;
        }
        if (w.failures.get() >= maxAttempts) {
            long retryAfterSec = Math.max(1,
                Duration.between(Instant.now(), w.firstAt.plus(Duration.ofMinutes(windowMinutes))).getSeconds());
            log.warn("WX_BIND_RATE_LIMITED: key={}, failures={}, retryAfterSec={}",
                key, w.failures.get(), retryAfterSec);
            throw new BusinessException(ErrorCode.WX_BIND_RATE_LIMITED,
                "操作过于频繁，请 " + retryAfterSec + " 秒后再试");
        }
    }

    /** 记录一次失败（密码错误、code 无效等），返回当前窗口内的累计失败次数 */
    public int recordFailure(String key) {
        if (key == null || key.isBlank()) {
            return 0;
        }
        if (windows.size() > CLEANUP_THRESHOLD) {
            cleanup();
        }
        Window w = windows.compute(key, (k, existing) -> {
            if (existing == null || existing.isExpired(windowMinutes)) {
                return new Window();
            }
            return existing;
        });
        return w.failures.incrementAndGet();
    }

    /** 操作成功后清空该维度的失败计数 */
    public void reset(String key) {
        if (key == null || key.isBlank()) {
            return;
        }
        windows.remove(key);
    }

    private void cleanup() {
        Instant now = Instant.now();
        Iterator<Map.Entry<String, Window>> it = windows.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Window> e = it.next();
            if (e.getValue().firstAt.plus(Duration.ofMinutes(windowMinutes)).isBefore(now)) {
                it.remove();
            }
        }
    }

    private static final class Window {
        private final Instant firstAt = Instant.now();
        private final AtomicInteger failures = new AtomicInteger(0);

        private boolean isExpired(long windowMinutes) {
            return firstAt.plus(Duration.ofMinutes(windowMinutes)).isBefore(Instant.now());
        }
    }
}
