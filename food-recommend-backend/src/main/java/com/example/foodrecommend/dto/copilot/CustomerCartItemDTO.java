package com.example.foodrecommend.dto.copilot;

import com.fasterxml.jackson.annotation.JsonAlias;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CustomerCartItemDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long dishId;

    @JsonAlias({"dishName", "name"})
    private String name;
    private BigDecimal price;
    private Integer quantity;
    private String imageUrl;
    private String specification;
}
