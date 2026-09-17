package com.example.foodrecommend.dto.copilot;

import com.example.foodrecommend.dto.DishAnomalyVO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "后厨改良建议与异常预警VO")
public class ChefAdvisoriesVO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Integer totalAdvisories;
    private List<DishAnomalyVO> advisories;
}
