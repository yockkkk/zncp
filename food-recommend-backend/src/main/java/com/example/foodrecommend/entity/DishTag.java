package com.example.foodrecommend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 菜品标准化标签本体词典实体
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("dish_tag")
public class DishTag {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String tagName;
    /** 维度类别：FLAVOR(口味) / TEXTURE(口感) / SPICE(辣度) / PORTION(分量) / TEMP(温度火候) / FRESH(新鲜度) */
    private String category;
    /** 情感极性：1正向，-1负向，0中性 */
    private Integer polarity;
    /** 同义词/关键词，逗号分隔 */
    private String synonyms;
    private String description;
    /** 状态：1启用，0停用 */
    private Integer status;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
