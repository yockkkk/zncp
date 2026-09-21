package com.example.foodrecommend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Copilot 短期多轮会话消息（持久化滚动窗口）。
 * 只落库非 system 的用户/助手/工具消息，供同会话后续轮次装配上下文。
 */
@Data
@TableName("ai_conversation_message")
public class AiConversationMessage {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 会话ID */
    private String conversationId;
    /** 智能体类型：bi/waiter */
    private String agentType;
    /** 门店ID */
    private Long storeId;
    /** user/assistant/tool */
    private String role;
    /** 消息内容 */
    private String content;
    private LocalDateTime createTime;
}