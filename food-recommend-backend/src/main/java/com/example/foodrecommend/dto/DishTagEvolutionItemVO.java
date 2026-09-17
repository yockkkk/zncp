package com.example.foodrecommend.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
@Schema(description = "单项动态标签演化条目VO（别名）")
public class DishTagEvolutionItemVO extends DishTagVO {
    private static final long serialVersionUID = 1L;

    public DishTagEvolutionItemVO(Long tagId, String tagName, String category, Integer polarity, Integer rawCount, Integer recent7dCount, Double decayedWeight) {
        super(tagId, tagName, category, polarity, rawCount, recent7dCount, decayedWeight);
    }
}
