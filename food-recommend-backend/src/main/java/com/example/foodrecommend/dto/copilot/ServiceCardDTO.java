package com.example.foodrecommend.dto.copilot;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 顾客端具身服务卡片 DTO (Service Action Card)
 * 承载：倒水服务、纸巾服务、餐具服务、打包服务、呼叫服务员等真实业务卡片
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ServiceCardDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    /** 服务卡片图标 (例如 🚰, 🥢, 🧻, 🥡, 🔔) */
    private String icon;

    /** 卡片标题 (例如 "桌面专属服务") */
    private String title;

    /** 服务状态: PENDING / ACTIVE / CANCELLED / COMPLETED */
    private String status;

    /** 状态描述文案 (例如 "服务员已接单前往", "已取消呼叫") */
    private String statusDesc;

    /** 服务桌号 (例如 "A01") */
    private String tableNumber;

    /** 餐桌ID */
    private Long tableId;

    /** 服务项目类型 (例如 "倒水服务", "纸巾服务", "餐具服务", "打包服务", "呼叫服务员") */
    private String serviceType;

    /** 门店自助温馨引导 (例如 "茶水自助区位于调料台右侧，可免费自取") */
    private String selfServiceTip;

    /** 关联服务员通知事件 ID (对应 waiter_notification_event.id) */
    private Long eventId;

    /** 创建时间 */
    private String createTime;
}
