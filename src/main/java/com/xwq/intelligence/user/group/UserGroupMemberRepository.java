package com.xwq.intelligence.user.group;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserGroupMemberRepository extends JpaRepository<UserGroupMember, Long> {

    List<UserGroupMember> findByGroupId(Long groupId);

    List<UserGroupMember> findByUserId(Long userId);

    Optional<UserGroupMember> findByUserIdAndGroupId(Long userId, Long groupId);

    boolean existsByUserIdAndGroupId(Long userId, Long groupId);

    @Modifying
    @Query("DELETE FROM UserGroupMember m WHERE m.userId = :userId AND m.groupId = :groupId")
    int deleteByUserIdAndGroupId(@Param("userId") Long userId, @Param("groupId") Long groupId);
}
