package com.example.foodrecommend.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "单道菜品评价条目DTO")
public class DishReviewItemDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "菜品ID", example = "101")
    @NotNull(message = "菜品ID不能为空")
    private Long dishId;

    @Schema(description = "评分（1-5分）", example = "5")
    @NotNull(message = "评分不能为空")
    @Min(value = 1, message = "评分最低为1星")
    @Max(value = 5, message = "评分最高为5星")
    private Integer rating;

    @Schema(description = "评价内容", example = "牛肉很嫩，微辣刚好，分量很足！")
    @Size(max = 500, message = "评价内容须在500字以内")
    private String content;

    @Schema(description = "评价内容别名(comment)", example = "牛肉很嫩，微辣刚好，分量很足！")
    @Size(max = 500, message = "评价内容须在500字以内")
    private String comment;

    @Schema(description = "顾客选择的口味/质地/分量标签列表")
    @Size(max = 20, message = "单道菜品标签数量最多不能超过20个")
    private java.util.List<DishReviewTagDTO> tags;

    public String getContent() {
        if (content != null && !content.trim().isEmpty()) {
            return content.trim();
        }
        return comment != null ? comment.trim() : "";
    }

    public void setComment(String comment) {
        this.comment = comment;
        if (this.content == null || this.content.trim().isEmpty()) {
            this.content = comment;
        }
    }
}
