package com.example.foodrecommend.dto;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

@Data
@EqualsAndHashCode(callSuper = true)
public class CustomerSessionBindResponse extends DiningSessionDTO {
    private Boolean newSession;
    private Integer memberCount;
    private TagInputDTO accumulatedTags;
    private List<String> globalAvoids;
    private List<String> globalAllergens;
    private List<String> globalDiseases;
}
