package com.xwq.intelligence.user;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByUsername(String username);

    boolean existsByUsername(String username);

    long countByRole(Role role);

    /** 统计指定角色下、排除某个 id 的用户数。用于"最后一个 ADMIN"边界检查。 */
    long countByRoleAndIdNot(Role role, Long id);
}
