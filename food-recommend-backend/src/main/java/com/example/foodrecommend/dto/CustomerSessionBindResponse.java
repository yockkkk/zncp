package com.example.foodrecommend.dto;

import lombok.Data;

import java.util.List;

@Data
public class CustomerSessionBindResponse {
    private String sessionId;
    private Long storeId;
    private Long tableId;
    private String tableNumber;
    private Boolean newSession;
    private Integer memberCount;
    private TagInputDTO accumulatedTags;
    private List<String> globalAvoids;
    private List<String> globalAllergens;
    private List<String> globalDiseases;
}
