package com.example.foodrecommend.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class TableSaveRequest {
    private Long storeId;
    @NotBlank(message = "桌号不能为空")
    private String tableNumber;
    private Integer status;
}
