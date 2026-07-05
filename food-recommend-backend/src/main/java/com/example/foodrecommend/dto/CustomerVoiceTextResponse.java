package com.example.foodrecommend.dto;

import lombok.Data;

@Data
public class CustomerVoiceTextResponse {
    private String sessionId;
    private String parsedText;
    private TagInputDTO accumulatedTags;
    private Boolean recommendationReady;
}
