package com.example.foodrecommend.service;

import com.example.foodrecommend.dto.copilot.ActionExecuteResultVO;
import com.example.foodrecommend.dto.copilot.PendingActionVO;
import com.example.foodrecommend.entity.CopilotPendingAction;

import java.util.List;

/**
 * Copilot 写操作审批框架。
 *
 * 设计红线：**LLM 永远不能直接写库**。任何写操作都必须先经这里落一条 PENDING 动作，
 * 由店主在对话里确认后才执行；高危操作（删除/批量/财务/权限）同理，只是摘要里标注 HIGH。
 */
public interface CopilotActionService {

    /**
     * 登记一个待确认动作（不落业务数据）。
     *
     * @param actionType     动作类型，见 {@link #SUPPORTED_TYPES}
     * @param summary        给店主看的一句话变更摘要
     * @param riskLevel      HIGH / NORMAL
     * @param payloadJson    变更载荷 JSON，确认时解析执行
     * @param storeId        门店
     * @param ownerId        发起人（确认时校验属主，防越权）
     * @param conversationId 来源会话，可为空
     */
    CopilotPendingAction create(String actionType, String summary, String riskLevel,
                               String payloadJson, Long storeId, Long ownerId, String conversationId);

    /**
     * 确认并执行。幂等：同一 actionId 只有第一次能抢到（状态机单向），
     * 重复确认 / 过期 / 越权 / 非本人 都会被拒绝并给出明确原因。
     */
    ActionExecuteResultVO confirm(String actionId, Long storeId, Long ownerId);

    /** 取消待确认动作。仅 PENDING 可取消。 */
    void cancel(String actionId, Long storeId, Long ownerId);

    /** 批量转 VO（过滤掉非 PENDING 的历史动作由调用方决定） */
    List<PendingActionVO> toVOs(List<CopilotPendingAction> actions);

    PendingActionVO toVO(CopilotPendingAction action);

    /** 支持的动作类型。第二阶段补齐财务类（异常清台）与权限类（员工管理）。 */
    List<String> SUPPORTED_TYPES = List.of(
            "IMPORT_DISHES",
            "CREATE_DISH", "UPDATE_DISH", "DELETE_DISH", "BATCH_UPDATE_DISH_STATUS",
            "CREATE_TABLE", "UPDATE_TABLE", "DELETE_TABLE", "RESET_TABLE",
            // 财务类
            "ABNORMAL_CLEAR_TABLE",
            // 权限类
            "CREATE_STAFF", "UPDATE_STAFF", "UPDATE_STAFF_STATUS", "RESET_STAFF_PASSWORD", "DELETE_STAFF",
            // 桌台运营与品质运营
            "CLEAN_TABLE", "INIT_DEFAULT_TABLES", "RESOLVE_DISH_ANOMALY"
    );
}
