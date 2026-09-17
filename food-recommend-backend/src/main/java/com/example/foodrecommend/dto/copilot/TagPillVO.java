package com.example.foodrecommend.dto.copilot;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "动态标签胶囊VO")
public class TagPillVO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long tagId;
    private String tagName;
    private String category;
    private Integer polarity;              // 1正向, -1负向, 0中性
    private Double decayedWeight;
    private Integer rawCount;
}
