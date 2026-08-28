package com.xwq.intelligence.security;

import com.xwq.intelligence.user.Role;

import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 角色 → 权限码映射。单一来源,新增角色只改这里。
 * <p>注意:<b>没有 VAULT_*_ALL</b>,保管箱数据永远按用户隔离。</p>
 *
 * <p>修正 #11:采用"权限继承 + 增量"两层结构 — 角色可以指定 parent 角色,
 * 自动继承其权限,避免重复声明。未来新增角色(如 AUDITOR 只读权限)更易扩展。</p>
 */
public final class RolePermissionMapping {

    private RolePermissionMapping() {}

    /** 基础权限(USER 角色自身)。 */
    private static final Set<String> USER_PERMISSIONS = Set.of(
        "USER_READ_OWN",
        "USER_UPDATE_OWN",
        "VAULT_APP_CRUD_OWN",
        "VAULT_ITEM_CRUD_OWN",
        "VAULT_ITEM_REVEAL_OWN"
    );

    /** ADMIN 角色在 USER 基础上增量加的权限。 */
    private static final Set<String> ADMIN_EXTRA = Set.of(
        "USER_READ_ALL",
        "USER_CREATE",
        "USER_UPDATE_ALL",
        "USER_DELETE",
        "USER_UNLOCK",
        "GROUP_READ",
        "GROUP_CREATE",
        "GROUP_UPDATE",
        "GROUP_DELETE",
        "GROUP_MANAGE_MEMBERS"
    );

    /** 角色继承图:key 为子角色,value 为父角色(可空)。 */
    private static final Map<Role, Role> INHERITANCE = Map.of(
        Role.USER, null,
        Role.ADMIN, Role.USER
    );

    /** 缓存:避免每次请求都重新构造 set。 */
    private static final Map<Role, Set<String>> CACHE = new java.util.EnumMap<>(Role.class);

    public static Set<String> getPermissions(Role role) {
        return CACHE.computeIfAbsent(role, RolePermissionMapping::resolve);
    }

    private static Set<String> resolve(Role role) {
        Set<String> result = new HashSet<>();
        // 沿继承链向上收集
        Role current = role;
        while (current != null) {
            Set<String> direct = directPermissionsOf(current);
            if (direct != null) {
                result.addAll(direct);
            }
            current = INHERITANCE.get(current);
        }
        return Collections.unmodifiableSet(result);
    }

    private static Set<String> directPermissionsOf(Role role) {
        return switch (role) {
            case USER -> USER_PERMISSIONS;
            case ADMIN -> ADMIN_EXTRA;
        };
    }
}
