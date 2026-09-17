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
@Schema(description = "换桌响应结果")
public class TableTransferVO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long storeId;
    private Long fromTableId;
    private String fromTableNumber;
    private Long toTableId;
    private String toTableNumber;
    private String sessionId;
    private Integer activeOrderCount;
    private String transferTime;
    private String message;
}
