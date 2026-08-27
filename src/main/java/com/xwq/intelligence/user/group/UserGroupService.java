package com.xwq.intelligence.user.group;

import com.xwq.intelligence.common.BusinessException;
import com.xwq.intelligence.common.ErrorCode;
import com.xwq.intelligence.user.UserRepository;
import com.xwq.intelligence.user.group.dto.UserGroupDTO;
import com.xwq.intelligence.user.group.dto.UserGroupRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class UserGroupService {

    private final UserGroupRepository groupRepository;
    private final UserGroupMemberRepository memberRepository;
    private final UserRepository userRepository;

    public UserGroupService(UserGroupRepository groupRepository,
                            UserGroupMemberRepository memberRepository,
                            UserRepository userRepository) {
        this.groupRepository = groupRepository;
        this.memberRepository = memberRepository;
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public List<UserGroupDTO> list() {
        return groupRepository.findAll().stream()
            .map(g -> UserGroupDTO.from(g, memberIdsOf(g.getId())))
            .toList();
    }

    @Transactional(readOnly = true)
    public UserGroupDTO getById(Long id) {
        UserGroup g = groupRepository.findById(id)
            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Group not found"));
        return UserGroupDTO.from(g, memberIdsOf(g.getId()));
    }

    @Transactional
    public UserGroupDTO create(UserGroupRequest req) {
        if (groupRepository.existsByName(req.name())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Group name already exists");
        }
        UserGroup g = UserGroup.builder()
            .name(req.name())
            .description(req.description())
            .build();
        g = groupRepository.save(g);
        return UserGroupDTO.from(g, List.of());
    }

    @Transactional
    public UserGroupDTO update(Long id, UserGroupRequest req) {
        UserGroup g = groupRepository.findById(id)
            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Group not found"));
        if (req.name() != null && !req.name().equals(g.getName())) {
            if (groupRepository.existsByName(req.name())) {
                throw new BusinessException(ErrorCode.CONFLICT, "Group name already exists");
            }
            g.setName(req.name());
        }
        if (req.description() != null) g.setDescription(req.description());
        g = groupRepository.save(g);
        return UserGroupDTO.from(g, memberIdsOf(g.getId()));
    }

    @Transactional
    public void delete(Long id) {
        if (!groupRepository.existsById(id)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Group not found");
        }
        // 先清成员
        memberRepository.findByGroupId(id).forEach(memberRepository::delete);
        groupRepository.deleteById(id);
    }

    @Transactional
    public UserGroupDTO addMember(Long groupId, Long userId) {
        ensureGroupAndUserExist(groupId, userId);
        if (memberRepository.existsByUserIdAndGroupId(userId, groupId)) {
            throw new BusinessException(ErrorCode.CONFLICT, "User already in group");
        }
        memberRepository.save(UserGroupMember.builder()
            .userId(userId).groupId(groupId).build());
        return getById(groupId);
    }

    @Transactional
    public UserGroupDTO removeMember(Long groupId, Long userId) {
        ensureGroupAndUserExist(groupId, userId);
        memberRepository.deleteByUserIdAndGroupId(userId, groupId);
        return getById(groupId);
    }

    private void ensureGroupAndUserExist(Long groupId, Long userId) {
        if (!groupRepository.existsById(groupId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Group not found");
        }
        if (!userRepository.existsById(userId)) {
            throw new BusinessException(ErrorCode.USER_NOT_FOUND, "User not found");
        }
    }

    private List<Long> memberIdsOf(Long groupId) {
        return memberRepository.findByGroupId(groupId).stream()
            .map(UserGroupMember::getUserId)
            .toList();
    }
}
