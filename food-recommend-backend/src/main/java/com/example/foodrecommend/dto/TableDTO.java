package com.example.foodrecommend.dto;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class TableDTO {
    private Long id;
    private Long storeId;
    private String storeName;
    private String tableNumber;
    private Integer status; // 0: 空闲, 1: 就餐中, 2: 待清理
    private String currentSessionId;
    private String qrCodeUrl;
    private String miniprogramPath;
    private String miniprogramQuery;
    private LocalDateTime createTime;
    private Integer activeOrdersCount;
    private String statusText;
    private String name;
}
