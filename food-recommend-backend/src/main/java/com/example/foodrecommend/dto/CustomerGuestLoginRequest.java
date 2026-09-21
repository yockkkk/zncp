package com.example.foodrecommend.dto;

import lombok.Data;

/**
 * 访客（未授权微信登录，如开发者工具无 appid / 网络受限）身份签发请求。
 *
 * <p>openid 可省略；仅当以 {@code guest_} 开头且字符集合法时被复用，否则由服务端重新生成，
 * 避免客户端伪造他人身份。访客令牌与正式顾客令牌同构（role=CUSTOMER），但 openid 命名空间独立。</p>
 */
@Data
public class CustomerGuestLoginRequest {
    private String openid;
}
