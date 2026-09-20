package com.example.foodrecommend.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 菜品动态标签演化条目VO
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "单项动态标签演化条目VO")
public class DishTagVO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "标准本体标签ID", example = "1")
    private Long tagId;

    @Schema(description = "标签名称", example = "肉质鲜嫩")
    private String tagName;

    @Schema(description = "本体维度分类: FLAVOR, TEXTURE, SPICE, PORTION, TEMP, FRESH", example = "TEXTURE")
    private String category;

    @Schema(description = "情感极性: +1 正向, -1 负向", example = "1")
    private Integer polarity;

    @Schema(description = "历史原始出现频次", example = "14")
    private Integer rawCount;

    @Schema(description = "近7天出现频次", example = "6")
    private Integer recent7dCount;

    @Schema(description = "指数半衰期衰减计算权重", example = "8.42")
    private Double decayedWeight;

    @Schema(description = "前端权重字段别名", example = "8.42")
    private Double weight;

    public DishTagVO(Long tagId, String tagName, String category, Integer polarity, Integer rawCount, Integer recent7dCount, Double decayedWeight) {
        this.tagId = tagId;
        this.tagName = tagName;
        this.category = category;
        this.polarity = polarity;
        this.rawCount = rawCount;
        this.recent7dCount = recent7dCount;
        this.decayedWeight = decayedWeight;
        this.weight = decayedWeight;
    }

    public Double getWeight() {
        return weight != null ? weight : (decayedWeight != null ? decayedWeight : 0.0);
    }
}
