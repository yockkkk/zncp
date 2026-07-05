package com.example.foodrecommend.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("dining_session")
public class DiningSession {
    @TableId
    private String id;
    private Long storeId;
    private Long tableId;
    private String status;
    private String accumulatedTagsJson;
    private Integer isRecommendationReady;
    private Long recommendationRecordId;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
