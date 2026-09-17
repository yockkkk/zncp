package com.example.foodrecommend.dto.copilot;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ClarificationContextDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    /** 原始用户输入 */
    private String originalQuery;

    /** 挂起的意图 (如 CART_MUTATION) */
    private String pendingIntent;

    /** 挂起的操作类型 (ADD, REDUCE, REMOVE) */
    private String actionType;

    /** 待定菜品ID (若已匹配) */
    private Long candidateDishId;

    /** 待定菜品名称 */
    private String candidateDishName;

    /** 待定份数 */
    private Integer candidateQuantity;

    /** 缺失槽位: TEMPERATURE, SPICE_LEVEL, DISH_SPEC, DISH_CHOICE */
    private String missingSlot;

    /** 候选槽位选项字典或附加属性 */
    private Map<String, Object> candidateData;
}
