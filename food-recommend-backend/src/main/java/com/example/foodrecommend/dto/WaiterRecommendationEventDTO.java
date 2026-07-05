package com.example.foodrecommend.dto;

import lombok.Data;

import java.util.List;

@Data
public class WaiterRecommendationEventDTO {
    private String type;
    private Long storeId;
    private Long tableId;
    private String tableNumber;
    private String sessionId;
    private Long recordId;
    private TagInputDTO customerProfile;
    private String script;
    private List<RecommendDishDTO> dishes;
}
