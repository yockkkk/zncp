package com.example.foodrecommend.dto;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.IOException;
import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonDeserialize(using = DishReviewTagDTO.DishReviewTagDeserializer.class)
@Schema(description = "顾客勾选的评价标签DTO")
public class DishReviewTagDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    @Schema(description = "规范标签ID（可选）", example = "10")
    private Long tagId;

    @Schema(description = "规范标签名称", example = "份量充足")
    private String tagName;

    @Schema(description = "维度类别（FLAVOR/TEXTURE/SPICE/PORTION/TEMP/FRESH）", example = "PORTION")
    private String category;

    @Schema(description = "情感极性：1正向，-1负向", example = "1")
    private Integer polarity;

    public static class DishReviewTagDeserializer extends JsonDeserializer<DishReviewTagDTO> {
        @Override
        public DishReviewTagDTO deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            if (p.currentToken() == JsonToken.VALUE_STRING) {
                String name = p.getText();
                return DishReviewTagDTO.builder()
                        .tagName(name != null ? name.trim() : "")
                        .polarity(1)
                        .category("FLAVOR")
                        .build();
            } else if (p.currentToken() == JsonToken.START_OBJECT) {
                JsonNode node = p.getCodec().readTree(p);
                Long tagId = (node.has("tagId") && !node.get("tagId").isNull()) ? node.get("tagId").asLong() : null;
                String tagName = (node.has("tagName") && !node.get("tagName").isNull()) ? node.get("tagName").asText().trim() : "";
                String category = (node.has("category") && !node.get("category").isNull()) ? node.get("category").asText() : null;
                Integer polarity = (node.has("polarity") && !node.get("polarity").isNull()) ? node.get("polarity").asInt() : 1;
                return DishReviewTagDTO.builder()
                        .tagId(tagId)
                        .tagName(tagName)
                        .category(category)
                        .polarity(polarity)
                        .build();
            }
            return null;
        }
    }
}
