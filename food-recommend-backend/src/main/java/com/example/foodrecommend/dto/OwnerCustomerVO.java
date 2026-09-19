package com.example.foodrecommend.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "管理端顾客列表与消费聚合VO")
public class OwnerCustomerVO implements Serializable {
    private static final long serialVersionUID = 1L;

    @Schema(description = "顾客用户ID", example = "102")
    private Long id;

    @Schema(description = "顾客OpenID", example = "wx_user_openid_12345")
    private String openid;

    @Schema(description = "系统生成的顾客识别码", example = "wx_a1b2c3d4e5")
    private String username;

    @Schema(description = "顾客昵称/姓名", example = "微信顾客")
    private String nickname;

    @Schema(description = "手机号（已脱敏或明文供排查）", example = "138****0001")
    private String phone;

    @Schema(description = "首次入店时间", example = "2026-09-18 12:30:00")
    private String createTime;

    @Schema(description = "累计点餐/就餐批次数", example = "5")
    private Integer orderCount;

    @Schema(description = "累计消费总额", example = "428.50")
    private BigDecimal totalSpend;

    @Schema(description = "最近就餐时间", example = "2026-09-20 01:45:00")
    private String lastVisitTime;

    @Schema(description = "最近就餐桌号", example = "A01")
    private String lastTableNumber;
}
