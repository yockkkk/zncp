package com.example.foodrecommend.dto;

import lombok.Data;

import java.math.BigDecimal;

@Data
public class RepayAbnormalClearRequest {
    /** 补缴金额（若不传则默认为未结损失全额） */
    private BigDecimal amount;

    /** 补缴渠道: WECHAT_ONLINE(顾客微信自主补付) / OFFLINE_COUNTER(前台线下现金/扫码补收) */
    private String channel;

    /** 操作人（前台服务员/店长姓名或顾客 openid） */
    private String operator;

    /** 说明备注 */
    private String remark;
}
