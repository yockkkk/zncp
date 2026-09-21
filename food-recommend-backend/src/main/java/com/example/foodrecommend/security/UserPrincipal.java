package com.example.foodrecommend.security;

import lombok.Getter;

/**
 * JWT Token 中解析出的用户主体信息
 */
@Getter
public class UserPrincipal {
    private final Long userId;
    private final String username;
    private final String role;
    /** 仅顾客（CUSTOMER）令牌持有：与令牌绑定的微信 openid */
    private final String openid;

    public UserPrincipal(Long userId, String username, String role) {
        this(userId, username, role, null);
    }

    public UserPrincipal(Long userId, String username, String role, String openid) {
        this.userId = userId;
        this.username = username;
        this.role = role;
        this.openid = openid;
    }
}
