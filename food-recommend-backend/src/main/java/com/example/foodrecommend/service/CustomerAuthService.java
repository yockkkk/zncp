package com.example.foodrecommend.service;

import com.example.foodrecommend.dto.CustomerWxLoginResponse;

public interface CustomerAuthService {

    CustomerWxLoginResponse wxLogin(String code);

    /**
     * 签发访客顾客身份（SEC-1 过渡期兜底）：当无法完成微信授权登录时，仍签发一枚
     * 绑定 {@code guest_*} openid 的顾客 JWT，使 {@code /api/customer/**} 可在令牌模型下正常访问。
     *
     * @param requestedOpenid 客户端缓存的访客 openid，可为 null；服务端仅在格式合法时复用
     */
    CustomerWxLoginResponse guestLogin(String requestedOpenid);
}
