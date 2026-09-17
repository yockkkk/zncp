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
@Schema(description = "餐桌状态项VO")
public class TableStatusItemVO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long id;
    private String tableNumber;
    private Integer status;
    private String statusText;
    private String currentSessionId;
    private Integer activeOrdersCount;
}
