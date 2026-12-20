package com.xwq.intelligence.user;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface WxBindLogRepository extends JpaRepository<WxBindLog, Long> {

    /** 某个账号的绑定 / 解绑历史，按时间倒序 */
    List<WxBindLog> findByUserIdOrderByCreatedAtDesc(Long userId);
}
