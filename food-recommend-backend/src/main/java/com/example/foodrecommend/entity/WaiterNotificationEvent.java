package com.example.foodrecommend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("waiter_notification_event")
public class WaiterNotificationEvent {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long storeId;
    private String eventType;
    private String payloadJson;
    private String status;
    private Long waiterId;
    private String sessionId;
    private LocalDateTime createTime;
}
