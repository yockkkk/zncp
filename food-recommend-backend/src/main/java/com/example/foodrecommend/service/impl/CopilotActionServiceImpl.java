package com.example.foodrecommend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.AbnormalTableClearRequest;
import com.example.foodrecommend.dto.TableSaveRequest;
import com.example.foodrecommend.dto.copilot.ActionExecuteResultVO;
import com.example.foodrecommend.dto.copilot.PendingActionVO;
import com.example.foodrecommend.entity.CopilotPendingAction;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.mapper.CopilotPendingActionMapper;
import com.example.foodrecommend.service.CopilotActionService;
import com.example.foodrecommend.service.DishEvolutionQueryService;
import com.example.foodrecommend.service.DishService;
import com.example.foodrecommend.service.TableService;
import com.example.foodrecommend.service.UserService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 写操作审批框架实现。
 *
 * 关键安全设计：
 * 1. **两阶段**：create 只登记不执行；confirm 才真正落库。
 * 2. **状态机单向**：PENDING -> EXECUTED / CANCELLED / EXPIRED，禁止回流。
 * 3. **并发安全**：确认时用条件更新（status='PENDING' 才算数）抢占，天然幂等，
 *    避免店主重复点击或并发请求造成重复写库。
 * 4. **越权防护**：只允许发起人本人（ownerId 一致）确认/取消。
 * 5. **过期控制**：超过 expireAt 的动作拒绝执行并标记 EXPIRED。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CopilotActionServiceImpl implements CopilotActionService {

    /** 待确认动作有效期（分钟） */
    private static final int TTL_MINUTES = 30;

    private static final String ST_PENDING = "PENDING";
    private static final String ST_EXECUTED = "EXECUTED";
    private static final String ST_CANCELLED = "CANCELLED";
    private static final String ST_EXPIRED = "EXPIRED";

    private final CopilotPendingActionMapper actionMapper;
    private final DishService dishService;
    private final TableService tableService;
    /** 员工管理（权限类写操作）——第二阶段接入 */
    private final UserService userService;
    /** 菜品品质预警处置——第三阶段接入 */
    private final DishEvolutionQueryService dishEvolutionQueryService;
    private final ObjectMapper objectMapper = new ObjectMapper()
            .configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    @Override
    public CopilotPendingAction create(String actionType, String summary, String riskLevel,
                                       String payloadJson, Long storeId, Long ownerId, String conversationId) {
        if (actionType == null || !SUPPORTED_TYPES.contains(actionType)) {
            throw new BusinessException("不支持的动作类型: " + actionType);
        }
        CopilotPendingAction action = new CopilotPendingAction();
        action.setActionId("act_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20));
        action.setStoreId(storeId == null ? 1L : storeId);
        action.setOwnerId(ownerId);
        action.setConversationId(conversationId);
        action.setActionType(actionType);
        action.setPayloadJson(payloadJson);
        action.setSummary(summary);
        action.setRiskLevel(riskLevel == null ? "NORMAL" : riskLevel);
        action.setStatus(ST_PENDING);
        action.setCreatedAt(LocalDateTime.now());
        action.setExpireAt(LocalDateTime.now().plusMinutes(TTL_MINUTES));
        actionMapper.insert(action);
        log.info("待确认动作已登记: actionId={}, type={}, risk={}, store={}",
                action.getActionId(), actionType, action.getRiskLevel(), action.getStoreId());
        return action;
    }

    /**
     * 确认并执行。
     *
     * 事务边界放在这里（而不是内部 execute 上）：同类内部调用不经过 Spring 代理，
     * 把 @Transactional 标在 private/protected 自调用方法上是无效的。
     * 执行失败时整体回滚，动作状态退回 PENDING，店主可重试或取消。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public ActionExecuteResultVO confirm(String actionId, Long storeId, Long ownerId) {
        CopilotPendingAction action = loadOwned(actionId, storeId, ownerId);

        if (!ST_PENDING.equals(action.getStatus())) {
            throw new BusinessException(describeNonPending(action));
        }
        if (action.getExpireAt() != null && action.getExpireAt().isBefore(LocalDateTime.now())) {
            markStatus(action.getActionId(), ST_PENDING, ST_EXPIRED, null);
            throw new BusinessException("该操作已过期（超过 " + TTL_MINUTES + " 分钟），请重新发起");
        }

        // 条件更新抢占：只有把 PENDING 改成 EXECUTED 成功的那一次才允许执行（防重复点击与并发）
        int won = actionMapper.update(null, new LambdaUpdateWrapper<CopilotPendingAction>()
                .eq(CopilotPendingAction::getActionId, action.getActionId())
                .eq(CopilotPendingAction::getStatus, ST_PENDING)
                .set(CopilotPendingAction::getStatus, ST_EXECUTED)
                .set(CopilotPendingAction::getExecutedAt, LocalDateTime.now()));
        if (won != 1) {
            throw new BusinessException("该操作正在被执行或已被处理，请刷新后查看");
        }

        ActionExecuteResultVO result;
        try {
            result = execute(action);
        } catch (Exception e) {
            // 不回写状态：抛出后事务回滚，动作自动退回 PENDING，店主可重试
            log.warn("待确认动作执行失败(将回滚): actionId={}, type={}, err={}",
                    action.getActionId(), action.getActionType(), e.getMessage());
            throw (e instanceof BusinessException be) ? be : new BusinessException("执行失败：" + e.getMessage());
        }

        actionMapper.update(null, new LambdaUpdateWrapper<CopilotPendingAction>()
                .eq(CopilotPendingAction::getActionId, action.getActionId())
                .set(CopilotPendingAction::getResultJson, toJson(result)));
        log.info("待确认动作执行完成: actionId={}, type={}, affected={}",
                action.getActionId(), action.getActionType(), result.getAffectedCount());
        return result;
    }

    @Override
    public void cancel(String actionId, Long storeId, Long ownerId) {
        CopilotPendingAction action = loadOwned(actionId, storeId, ownerId);
        if (!ST_PENDING.equals(action.getStatus())) {
            throw new BusinessException(describeNonPending(action));
        }
        int ok = markStatus(action.getActionId(), ST_PENDING, ST_CANCELLED, null);
        if (ok != 1) {
            throw new BusinessException("该操作已被处理，无法取消");
        }
        log.info("待确认动作已取消: actionId={}", actionId);
    }

    @Override
    public List<PendingActionVO> toVOs(List<CopilotPendingAction> actions) {
        List<PendingActionVO> list = new ArrayList<>();
        if (actions == null) {
            return list;
        }
        for (CopilotPendingAction a : actions) {
            list.add(toVO(a));
        }
        return list;
    }

    @Override
    public PendingActionVO toVO(CopilotPendingAction action) {
        if (action == null) {
            return null;
        }
        return PendingActionVO.builder()
                .actionId(action.getActionId())
                .actionType(action.getActionType())
                .summary(action.getSummary())
                .riskLevel(action.getRiskLevel())
                .expireAt(action.getExpireAt() == null ? null
                        : action.getExpireAt().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
                .build();
    }

    // =========================================================================
    // 内部
    // =========================================================================

    private CopilotPendingAction loadOwned(String actionId, Long storeId, Long ownerId) {
        if (actionId == null || actionId.trim().isEmpty()) {
            throw new BusinessException("actionId 不能为空");
        }
        CopilotPendingAction action = actionMapper.selectOne(new LambdaQueryWrapper<CopilotPendingAction>()
                .eq(CopilotPendingAction::getActionId, actionId.trim()));
        if (action == null) {
            throw new BusinessException("待确认操作不存在或已被清理");
        }
        if (storeId != null && action.getStoreId() != null && !storeId.equals(action.getStoreId())) {
            throw new BusinessException("该操作不属于当前门店");
        }
        if (action.getOwnerId() != null && ownerId != null && !action.getOwnerId().equals(ownerId)) {
            throw new BusinessException("只能确认自己发起的操作");
        }
        return action;
    }

    private String describeNonPending(CopilotPendingAction action) {
        return switch (action.getStatus() == null ? "" : action.getStatus()) {
            case ST_EXECUTED -> "该操作已经执行过了";
            case ST_CANCELLED -> "该操作已被取消";
            case ST_EXPIRED -> "该操作已过期，请重新发起";
            default -> "该操作当前状态为 " + action.getStatus() + "，无法处理";
        };
    }

    private int markStatus(String actionId, String from, String to, String resultJson) {
        LambdaUpdateWrapper<CopilotPendingAction> w = new LambdaUpdateWrapper<CopilotPendingAction>()
                .eq(CopilotPendingAction::getActionId, actionId)
                .eq(CopilotPendingAction::getStatus, from)
                .set(CopilotPendingAction::getStatus, to);
        if (resultJson != null) {
            w.set(CopilotPendingAction::getResultJson, resultJson);
        }
        return actionMapper.update(null, w);
    }

    /**
     * 按动作类型执行真实写入（调用前已完成状态抢占）。
     * 注意：不加 @Transactional —— 同类内部调用不经过代理，加了也不生效；
     * 事务由外层 confirm() 统一控制。
     */
    private ActionExecuteResultVO execute(CopilotPendingAction action) throws Exception {
        JsonNode payload = objectMapper.readTree(
                action.getPayloadJson() == null || action.getPayloadJson().isEmpty() ? "{}" : action.getPayloadJson());

        return switch (action.getActionType()) {
            case "IMPORT_DISHES" -> importDishes(action);
            case "CREATE_DISH" -> {
                Dish dish = objectMapper.treeToValue(payload.path("dish"), Dish.class);
                Dish saved = dishService.addDish(dish);
                yield build(action, true, "已新增菜品「" + saved.getName() + "」", 1);
            }
            case "UPDATE_DISH" -> {
                Long id = payload.path("id").asLong();
                Dish dish = objectMapper.treeToValue(payload.path("dish"), Dish.class);
                Dish saved = dishService.updateDish(id, dish);
                yield build(action, true, "已更新菜品「" + saved.getName() + "」", 1);
            }
            case "DELETE_DISH" -> {
                Long id = payload.path("id").asLong();
                String name = payload.path("name").asText("");
                dishService.deleteDish(id);
                yield build(action, true, "已删除菜品「" + name + "」", 1);
            }
            case "BATCH_UPDATE_DISH_STATUS" -> {
                int status = payload.path("status").asInt(1);
                List<Long> ids = new ArrayList<>();
                for (JsonNode n : payload.path("ids")) {
                    ids.add(n.asLong());
                }
                int affected = 0;
                for (Long id : ids) {
                    dishService.updateDish(id, buildStatusPatch(status));
                    affected++;
                }
                yield build(action, true, "已" + (status == 1 ? "上架" : "下架") + " " + affected + " 道菜", affected);
            }
            case "CREATE_TABLE" -> {
                TableSaveRequest req = objectMapper.treeToValue(payload.path("table"), TableSaveRequest.class);
                var saved = tableService.createTable(req);
                yield build(action, true, "已创建桌台「" + saved.getTableNumber() + "」", 1);
            }
            case "UPDATE_TABLE" -> {
                Long id = payload.path("id").asLong();
                TableSaveRequest req = objectMapper.treeToValue(payload.path("table"), TableSaveRequest.class);
                var saved = tableService.updateTable(id, req);
                yield build(action, true, "已更新桌台「" + saved.getTableNumber() + "」", 1);
            }
            case "DELETE_TABLE" -> {
                Long id = payload.path("id").asLong();
                String number = payload.path("tableNumber").asText("");
                tableService.deleteTable(id);
                yield build(action, true, "已删除桌台「" + number + "」", 1);
            }
            case "RESET_TABLE" -> {
                Long id = payload.path("id").asLong();
                var saved = tableService.resetTable(id);
                yield build(action, true, "已重置桌台「" + saved.getTableNumber() + "」", 1);
            }
            // ---------- 财务类 ----------
            case "ABNORMAL_CLEAR_TABLE" -> {
                Long tableId = payload.path("id").asLong();
                AbnormalTableClearRequest req = new AbnormalTableClearRequest();
                req.setStoreId(action.getStoreId());
                req.setReason(payload.path("reason").asText(""));
                req.setRemark(payload.path("remark").asText(""));
                req.setWaiterId(action.getOwnerId());
                var vo = tableService.abnormalClearTable(tableId, req);
                yield build(action, true, "已对桌台「" + vo.getTableNumber() + "」执行异常清台（"
                        + req.getReason() + "），已记入损失审计", 1);
            }
            // ---------- 权限类 ----------
            case "CREATE_STAFF" -> {
                String username = payload.path("username").asText("");
                if (username.isEmpty()) {
                    throw new BusinessException("用户名不能为空");
                }
                String password = payload.path("password").asText("");
                if (password.length() < 6) {
                    throw new BusinessException("初始密码至少 6 位");
                }
                userService.createWaiter(username, password,
                        payload.path("realName").asText(""), payload.path("phone").asText(""));
                yield build(action, true, "已创建员工账号「" + username + "」", 1);
            }
            case "UPDATE_STAFF" -> {
                Long id = payload.path("id").asLong();
                var updated = userService.updateWaiter(id,
                        payload.path("realName").asText(""), payload.path("phone").asText(""));
                yield build(action, true, "已更新员工「" + displayName(updated) + "」的姓名/手机号", 1);
            }
            case "UPDATE_STAFF_STATUS" -> {
                Long id = payload.path("id").asLong();
                int status = payload.path("status").asInt(1);
                userService.updateStatus(id, status);
                yield build(action, true, "已" + (status == 1 ? "启用" : "停用") + "该员工账号", 1);
            }
            case "RESET_STAFF_PASSWORD" -> {
                Long id = payload.path("id").asLong();
                String password = payload.path("password").asText("");
                if (password.length() < 6) {
                    throw new BusinessException("新密码至少 6 位");
                }
                userService.resetPassword(id, password);
                // 安全：执行成功后立即清空 payload 中的密码，避免明文长期留存
                actionMapper.update(null, new LambdaUpdateWrapper<CopilotPendingAction>()
                        .eq(CopilotPendingAction::getActionId, action.getActionId())
                        .set(CopilotPendingAction::getPayloadJson, "{}"));
                yield build(action, true, "已重置该员工的登录密码（密码不会回显）", 1);
            }
            case "DELETE_STAFF" -> {
                Long id = payload.path("id").asLong();
                userService.deleteWaiter(id);
                yield build(action, true, "已删除该员工账号", 1);
            }
            // ---------- 桌台运营与品质运营（第三批） ----------
            case "CLEAN_TABLE" -> {
                Long id = payload.path("id").asLong();
                var dto = tableService.cleanTable(id);
                yield build(action, true, "已清台「" + dto.getTableNumber() + "」", 1);
            }
            case "INIT_DEFAULT_TABLES" -> {
                Long storeId = payload.path("storeId").asLong(action.getStoreId() == null ? 1L : action.getStoreId());
                List<com.example.foodrecommend.dto.TableDTO> created = tableService.initDefaultTables(storeId);
                int n = created == null ? 0 : created.size();
                yield build(action, true, "已初始化 " + n + " 张默认餐桌", n);
            }
            case "RESOLVE_DISH_ANOMALY" -> {
                Long id = payload.path("id").asLong();
                String notes = payload.path("notes").asText("");
                dishEvolutionQueryService.resolveAnomaly(id,
                        notes.isEmpty() ? "店主通过 AI 助手标记处理" : notes);
                yield build(action, true, "已将该菜品品质预警标记为已处理", 1);
            }
            default -> throw new BusinessException("不支持的动作类型: " + action.getActionType());
        };
    }

    /**
     * 批量导入：逐条走 addDish 以复用既有业务校验与副作用。
     *
     * 语义是**整体原子**：任一条失败即抛出，由外层事务回滚全部，动作退回 PENDING 可重试。
     * 之所以敢这么做：错误行已在解析/预览阶段剔除，执行阶段失败属于异常情况，不应部分入库。
     */
    private ActionExecuteResultVO importDishes(CopilotPendingAction action) throws Exception {
        JsonNode payload = objectMapper.readTree(
                action.getPayloadJson() == null ? "{}" : action.getPayloadJson());
        JsonNode dishes = payload.path("dishes");
        int success = 0;
        for (JsonNode node : dishes) {
            Dish dish = objectMapper.treeToValue(node, Dish.class);
            dishService.addDish(dish);
            success++;
        }
        return build(action, true, "已新增 " + success + " 道菜", success);
    }

    /** 员工展示名：优先真实姓名，缺失则回退用户名 */
    private String displayName(com.example.foodrecommend.entity.User u) {
        if (u == null) {
            return "该员工";
        }
        String real = u.getRealName();
        return (real != null && !real.trim().isEmpty()) ? real : u.getUsername();
    }

    private Dish buildStatusPatch(int status) {
        Dish patch = new Dish();
        patch.setStatus(status);
        return patch;
    }

    private ActionExecuteResultVO build(CopilotPendingAction action, boolean success, String message, int affected) {
        return ActionExecuteResultVO.builder()
                .actionId(action.getActionId())
                .actionType(action.getActionType())
                .success(success)
                .message(message)
                .affectedCount(affected)
                .build();
    }

    private String toJson(Object o) {
        try {
            return objectMapper.writeValueAsString(o);
        } catch (Exception e) {
            return "{}";
        }
    }
}
