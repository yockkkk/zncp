package com.example.foodrecommend.dto.copilot;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "餐桌翻台与就餐状态全景VO")
public class TablePanoramaVO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Integer totalTables;
    private Integer idleCount;              // status 0
    private Integer occupiedCount;          // status 1
    private Integer dirtyCount;             // status 2
    private List<TableStatusItemVO> tables;
    private Long todayAbnormalClearCount;
    private BigDecimal todayAbnormalLossAmount;
}
