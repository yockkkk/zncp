package com.example.foodrecommend.dto;

import com.example.foodrecommend.entity.Dish;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 菜品分类分组 DTO
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class DishCategoryGroupDTO {
    private String category;
    private Integer count;
    private List<Dish> dishes;
}
