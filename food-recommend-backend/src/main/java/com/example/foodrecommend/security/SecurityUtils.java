package com.example.foodrecommend.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * 安全上下文工具：从当前认证令牌中解析可信身份。
 * 顾客身份（openid）一律以令牌为准，禁止信任请求体/参数中自报的 openid。
 */
public final class SecurityUtils {

    private SecurityUtils() {
    }

    /**
     * 当前请求若由顾客令牌发起，返回令牌中绑定的 openid；否则返回 null。
     */
    public static String currentCustomerOpenid() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof UserPrincipal principal
                && JwtTokenProvider.CUSTOMER_ROLE.equals(principal.getRole())) {
            return principal.getOpenid() != null ? principal.getOpenid() : principal.getUsername();
        }
        return null;
    }

    /**
     * 解析可信 openid：已登录顾客强制使用令牌身份（忽略请求自报值）；
     * 非顾客身份（如服务员/老板代客操作、调试调用）回退为请求中携带的值。
     */
    public static String resolveOpenid(String requestOpenid) {
        String tokenOpenid = currentCustomerOpenid();
        return tokenOpenid != null ? tokenOpenid : requestOpenid;
    }
}
