package com.example.foodrecommend.dto.copilot;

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
@Schema(description = "催单响应视图对象")
public class RushOrderVO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long storeId;
    private Long tableId;
    private String tableNumber;
    private String sessionId;
    private Integer rushedOrderCount;
    private List<Long> orderIds;
    private Integer rushCount;
    private String rushedTime;
    private String message;
}
