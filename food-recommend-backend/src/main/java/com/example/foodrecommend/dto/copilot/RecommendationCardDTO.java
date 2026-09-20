package com.example.foodrecommend.dto.copilot;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;

/**
 * 智能推荐与健康饮食卡片 DTO
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RecommendationCardDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    /** 场景/推荐卡片类型: HEALTH_ADVISORY, CHEF_SPECIAL, BALANCED_COMBO, POPULAR */
    private String type;

    /** 场景标题 (如 "🩺 肠胃呵护·温和清淡专选" 或 "🩺 阑尾炎恢复期·少油少渣推荐") */
    private String title;

    /** 专业饮食/健康提示 (如 "阑尾炎发作期请谨遵医嘱禁食；恢复期宜清淡温和、少油少盐...") */
    private String healthTip;

    /** 禁忌提醒 (如 "忌辛辣、麻辣、油炸、高脂、生冷及过硬粗粮") */
    private String avoidTip;

    /** 推荐的在售菜品列表 */
    private List<Item> items;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Item implements Serializable {
        private static final long serialVersionUID = 1L;

        private Long dishId;
        private String name;
        private BigDecimal price;
        private String imageUrl;
        private String tag; // 例如: "温和清淡", "低脂高蛋白", "软烂养胃"
        private String reason; // 例如: "少油少盐，清润易消化，减轻肠胃负担"
    }
}
