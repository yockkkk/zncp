package com.example.foodrecommend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Copilot 待确认动作（高危操作审批框架的持久化载体）。
 *
 * 写操作不由 LLM 直接落库：Orchestrator 先落一条 PENDING 记录（含变更摘要与 payload），
 * 前端展示「确认执行 / 取消」；店主确认后才真正执行并把状态推进到 EXECUTED。
 * 状态机单向：PENDING -> EXECUTED | CANCELLED | EXPIRED，禁止回流（保证幂等）。
 */
@Data
@TableName("copilot_pending_action")
public class CopilotPendingAction {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 对外动作ID（UUID），前端确认时回传 */
    private String actionId;

    private Long storeId;

    /** 发起人（店主）用户ID，确认时校验属主，防止越权确认他人动作 */
    private Long ownerId;

    /** 来源会话，便于回溯上下文 */
    private String conversationId;

    /** 动作类型：IMPORT_DISHES / CREATE_DISH / UPDATE_DISH / DELETE_DISH / BATCH_UPDATE_DISH_STATUS / CREATE_TABLE / UPDATE_TABLE / DELETE_TABLE / RESET_TABLE */
    private String actionType;

    /** 变更载荷（JSON），执行时解析 */
    private String payloadJson;

    /** 给店主看的一句话变更摘要，如「将新增 48 道菜，跳过 2 道重名」 */
    private String summary;

    /** HIGH / NORMAL */
    private String riskLevel;

    /** PENDING / EXECUTED / CANCELLED / EXPIRED */
    private String status;

    private LocalDateTime createdAt;

    /** 过期时间，过期后确认将被拒绝 */
    private LocalDateTime expireAt;

    private LocalDateTime executedAt;

    /** 执行结果（JSON），留痕审计 */
    private String resultJson;
}
