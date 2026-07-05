package com.example.foodrecommend.dto;

import lombok.Data;

@Data
public class CustomerSessionCheckoutResponse {
    private String sessionId;
    private String sessionStatus;
    private Long tableId;
    private Integer tableStatus;
}
