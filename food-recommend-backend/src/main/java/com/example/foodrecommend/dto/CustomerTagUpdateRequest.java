package com.example.foodrecommend.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class CustomerTagUpdateRequest {

    @NotBlank(message = "会话ID不能为空")
    private String sessionId;

    private String openid;

    private TagInputDTO tags;
}
