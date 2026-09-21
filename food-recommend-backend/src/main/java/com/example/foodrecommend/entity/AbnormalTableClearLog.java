package com.example.foodrecommend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("abnormal_table_clear_log")
public class AbnormalTableClearLog {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long storeId;
    private Long tableId;
    private String tableNumber;
    private String sessionId;
    private String customerName;
    private String customerPhone;
    private Long waiterId;
    private String waiterName;
    private String reason;
    private String remark;
    private BigDecimal unpaidAmount;
    private String orderSummary;
    private String repayStatus;
    private LocalDateTime repayTime;
    private String repayChannel;
    private String repayOperator;
    private BigDecimal repayAmount;
    private LocalDateTime createdAt;
}

