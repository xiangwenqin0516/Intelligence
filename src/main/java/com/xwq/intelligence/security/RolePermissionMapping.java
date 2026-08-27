package com.xwq.intelligence.security;

import com.xwq.intelligence.user.Role;

import java.util.Map;
import java.util.Set;

/**
 * 角色 → 权限码映射。单一来源，新增角色只改这里。
 * <p>注意：<b>没有 VAULT_*_ALL</b>，保管箱数据永远按用户隔离。</p>
 */
public final class RolePermissionMapping {

    private RolePermissionMapping() {}

    private static final Map<Role, Set<String>> MAP = Map.of(
        Role.USER, Set.of(
            "USER_READ_OWN",
            "USER_UPDATE_OWN",
            "VAULT_APP_CRUD_OWN",
            "VAULT_ITEM_CRUD_OWN",
            "VAULT_ITEM_REVEAL_OWN"
        ),
        Role.ADMIN, Set.of(
            "USER_READ_OWN",
            "USER_UPDATE_OWN",
            "USER_READ_ALL",
            "USER_CREATE",
            "USER_UPDATE_ALL",
            "USER_DELETE",
            "USER_UNLOCK",
            "GROUP_READ",
            "GROUP_CREATE",
            "GROUP_UPDATE",
            "GROUP_DELETE",
            "GROUP_MANAGE_MEMBERS",
            "VAULT_APP_CRUD_OWN",
            "VAULT_ITEM_CRUD_OWN",
            "VAULT_ITEM_REVEAL_OWN"
        )
    );

    public static Set<String> getPermissions(Role role) {
        return MAP.getOrDefault(role, Set.of());
    }
}
