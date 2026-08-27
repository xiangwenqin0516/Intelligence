package com.xwq.intelligence.user;

/**
 * 用户角色。
 * <p>权限码与角色的映射见 security.RolePermissionMapping。</p>
 */
public enum Role {
    /** 管理员：可管理用户、用户组；不可跨用户查看保管箱 */
    ADMIN,
    /** 普通用户：只能管理自己的资料和保管箱 */
    USER
}
