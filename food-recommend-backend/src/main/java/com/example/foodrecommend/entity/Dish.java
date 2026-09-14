package com.example.foodrecommend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("dish")
public class Dish {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    private String category;
    private BigDecimal price;
    private Integer calories;
    private BigDecimal protein;
    private BigDecimal fat;
    private BigDecimal carbohydrate;
    private String taste;
    private String suitablePeople;
    private String scene;
    private String tags;
    /** 结构化配料标签，逗号分隔（如 "pork,chili"）；NULL 表示未标注，安全过滤回退关键词规则 */
    private String ingredients;
    private String imageUrl;
    private String description;
    private Integer sales;
    private Integer stock;
    private Integer status;
    private Integer vectorStatus;
    private java.math.BigDecimal grossMargin;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
