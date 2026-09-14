package com.example.foodrecommend.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class AbnormalTableClearRequest {
    private Long storeId;
    @NotBlank(message = "异常清台原因不能为空")
    private String reason;
    private String remark;
    private Long waiterId;
    private String waiterName;
}
