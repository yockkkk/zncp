package com.example.foodrecommend.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.List;

@Data
public class RecommendResultDTO {
    private Long recordId;
    private String imageUrl;
    private UserProfileDTO userProfile;
    private String summary;
    private List<RecommendDishDTO> recommendations;

    @JsonProperty("results")
    public List<RecommendDishDTO> getResults() {
        return recommendations;
    }

    @JsonAlias("results")
    public void setResults(List<RecommendDishDTO> results) {
        this.recommendations = results;
    }
}
