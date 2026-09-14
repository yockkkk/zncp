package com.example.foodrecommend.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("store_table")
public class StoreTable {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long storeId;
    private String tableNumber;
    private String qrCodeUrl;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String currentSessionId;
    private Integer status;
    private LocalDateTime createTime;
}
