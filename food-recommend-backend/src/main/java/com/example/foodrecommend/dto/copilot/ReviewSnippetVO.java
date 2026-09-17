package com.example.foodrecommend.dto.copilot;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "评价快照VO")
public class ReviewSnippetVO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long reviewId;
    private Integer rating;
    private String cleanedContent;
    private String feedbackType;
    private LocalDateTime createTime;
}
