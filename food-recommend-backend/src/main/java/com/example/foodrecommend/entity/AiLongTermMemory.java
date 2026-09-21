package com.example.foodrecommend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Copilot 跨会话长期记忆摘要。
 * 按 (agent_type, store_id, memory_key) 唯一，供 system prompt 注入"记住的关于用户的长期记忆"。
 */
@Data
@TableName("ai_long_term_memory")
public class AiLongTermMemory {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 智能体类型：bi/waiter */
    private String agentType;
    /** 门店ID */
    private Long storeId;
    /** 记忆键，默认 default */
    private String memoryKey;
    /** 蒸馏后长期记忆摘要 */
    private String content;
    private LocalDateTime updateTime;
}