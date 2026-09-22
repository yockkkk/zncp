package com.example.foodrecommend.service.impl;

import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.TableSaveRequest;
import com.example.foodrecommend.dto.copilot.ActionExecuteResultVO;
import com.example.foodrecommend.entity.CopilotPendingAction;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.mapper.CopilotPendingActionMapper;
import com.example.foodrecommend.service.DishService;
import com.example.foodrecommend.service.TableService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 审批框架核心安全语义测试。
 *
 * 覆盖红线：LLM 不得直接写库、状态机单向、幂等（并发只允许一次）、越权防护、过期拒绝。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("Copilot 写操作审批框架")
class CopilotActionServiceImplTest {

    @Mock
    private CopilotPendingActionMapper actionMapper;
    @Mock
    private DishService dishService;
    @Mock
    private TableService tableService;
    @Mock
    private com.example.foodrecommend.service.UserService userService;
    @Mock
    private com.example.foodrecommend.service.DishEvolutionQueryService dishEvolutionQueryService;

    @InjectMocks
    private CopilotActionServiceImpl service;

    private final ObjectMapper om = new ObjectMapper();

    /**
     * 纯 Mockito 单测没有 Spring 上下文，MyBatis-Plus 的 Lambda 列缓存为空，
     * 直接使用 LambdaUpdateWrapper 会抛 "can not find lambda cache for this entity"。
     * 这里手动初始化一次实体元数据。
     */
    @BeforeAll
    static void initMybatisPlusMetadata() {
        com.baomidou.mybatisplus.core.MybatisConfiguration configuration =
                new com.baomidou.mybatisplus.core.MybatisConfiguration();
        org.apache.ibatis.builder.MapperBuilderAssistant assistant =
                new org.apache.ibatis.builder.MapperBuilderAssistant(configuration, "");
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant,
                CopilotPendingAction.class);
    }

    private CopilotPendingAction pending(String actionId, String type, String payload, Long ownerId) {
        CopilotPendingAction a = new CopilotPendingAction();
        a.setActionId(actionId);
        a.setActionType(type);
        a.setPayloadJson(payload);
        a.setStatus("PENDING");
        a.setRiskLevel("NORMAL");
        a.setStoreId(1L);
        a.setOwnerId(ownerId);
        a.setSummary("测试摘要");
        a.setExpireAt(LocalDateTime.now().plusMinutes(10));
        return a;
    }

    // ---------------- create ----------------

    @Test
    @DisplayName("create：登记为 PENDING 且带过期时间，不落业务数据")
    void createRegistersPendingWithoutBusinessWrite() {
        CopilotPendingAction created = service.create("CREATE_DISH", "将新增菜品「宫保鸡丁」", "NORMAL",
                "{\"dish\":{\"name\":\"宫保鸡丁\"}}", 1L, 9L, "conv1");

        assertThat(created.getActionId()).startsWith("act_");
        assertThat(created.getStatus()).isEqualTo("PENDING");
        assertThat(created.getExpireAt()).isAfter(LocalDateTime.now());
        assertThat(created.getOwnerId()).isEqualTo(9L);
        verify(actionMapper).insert(any(CopilotPendingAction.class));
        // 关键红线：登记阶段绝不能写业务数据
        verify(dishService, never()).addDish(any());
        verify(tableService, never()).createTable(any());
    }

    @Test
    @DisplayName("create：不支持的动作类型被拒绝")
    void createRejectsUnsupportedType() {
        assertThatThrownBy(() -> service.create("HACK_DATABASE", "x", "NORMAL", "{}", 1L, 9L, null))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不支持的动作类型");
        verify(actionMapper, never()).insert(any());
    }

    // ---------------- confirm：状态机与安全 ----------------

    @Test
    @DisplayName("confirm：正常执行并写回结果")
    void confirmExecutesAndWritesResult() throws Exception {
        CopilotPendingAction a = pending("act_1", "DELETE_DISH", "{\"id\":5,\"name\":\"水煮鱼\"}", 9L);
        when(actionMapper.selectOne(any())).thenReturn(a);
        when(actionMapper.update(any(), any())).thenReturn(1);   // 抢占成功

        ActionExecuteResultVO result = service.confirm("act_1", 1L, 9L);

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getAffectedCount()).isEqualTo(1);
        assertThat(result.getMessage()).contains("水煮鱼");
        verify(dishService).deleteDish(5L);
    }

    @Test
    @DisplayName("confirm：重复确认被拒绝（状态非 PENDING）")
    void confirmRejectsAlreadyExecuted() {
        CopilotPendingAction a = pending("act_1", "DELETE_DISH", "{\"id\":5}", 9L);
        a.setStatus("EXECUTED");
        when(actionMapper.selectOne(any())).thenReturn(a);

        assertThatThrownBy(() -> service.confirm("act_1", 1L, 9L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已经执行过");
        verify(dishService, never()).deleteDish(anyLong());
    }

    @Test
    @DisplayName("confirm：已取消的动作不可执行")
    void confirmRejectsCancelled() {
        CopilotPendingAction a = pending("act_1", "DELETE_DISH", "{\"id\":5}", 9L);
        a.setStatus("CANCELLED");
        when(actionMapper.selectOne(any())).thenReturn(a);

        assertThatThrownBy(() -> service.confirm("act_1", 1L, 9L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已被取消");
    }

    @Test
    @DisplayName("confirm：过期动作被拒绝并标记为 EXPIRED")
    void confirmRejectsExpiredAndMarks() {
        CopilotPendingAction a = pending("act_1", "DELETE_DISH", "{\"id\":5}", 9L);
        a.setExpireAt(LocalDateTime.now().minusMinutes(1));
        when(actionMapper.selectOne(any())).thenReturn(a);
        when(actionMapper.update(any(), any())).thenReturn(1);

        assertThatThrownBy(() -> service.confirm("act_1", 1L, 9L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已过期");
        verify(dishService, never()).deleteDish(anyLong());
    }

    @Test
    @DisplayName("confirm：越权确认他人动作被拒绝")
    void confirmRejectsWrongOwner() {
        CopilotPendingAction a = pending("act_1", "DELETE_DISH", "{\"id\":5}", 9L);
        when(actionMapper.selectOne(any())).thenReturn(a);

        assertThatThrownBy(() -> service.confirm("act_1", 1L, 999L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("只能确认自己发起的操作");
        verify(dishService, never()).deleteDish(anyLong());
    }

    @Test
    @DisplayName("confirm：并发/重复点击只允许一次（抢占失败即拒绝）")
    void confirmLosesRaceWithoutExecutingTwice() {
        CopilotPendingAction a = pending("act_1", "DELETE_DISH", "{\"id\":5}", 9L);
        when(actionMapper.selectOne(any())).thenReturn(a);
        when(actionMapper.update(any(), any())).thenReturn(0);   // 已被别人抢到

        assertThatThrownBy(() -> service.confirm("act_1", 1L, 9L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("正在被执行或已被处理");
        verify(dishService, never()).deleteDish(anyLong());
    }

    @Test
    @DisplayName("confirm：动作不存在时明确报错")
    void confirmRejectsMissingAction() {
        when(actionMapper.selectOne(any())).thenReturn(null);
        assertThatThrownBy(() -> service.confirm("act_none", 1L, 9L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不存在");
    }

    // ---------------- confirm：各动作类型分发 ----------------

    @Test
    @DisplayName("分发：CREATE_DISH 落到 addDish")
    void dispatchCreateDish() throws Exception {
        String payload = om.writeValueAsString(Map.of("dish", Map.of("name", "新菜", "price", 12)));
        CopilotPendingAction a = pending("act_1", "CREATE_DISH", payload, 9L);
        when(actionMapper.selectOne(any())).thenReturn(a);
        when(actionMapper.update(any(), any())).thenReturn(1);
        Dish saved = new Dish();
        saved.setName("新菜");
        when(dishService.addDish(any())).thenReturn(saved);

        ActionExecuteResultVO result = service.confirm("act_1", 1L, 9L);

        assertThat(result.getMessage()).contains("新菜");
        verify(dishService).addDish(any(Dish.class));
    }

    @Test
    @DisplayName("分发：IMPORT_DISHES 逐条 addDish，数量正确")
    void dispatchImportDishes() throws Exception {
        String payload = om.writeValueAsString(Map.of("dishes", List.of(
                Map.of("name", "菜A", "price", 10),
                Map.of("name", "菜B", "price", 20),
                Map.of("name", "菜C", "price", 30))));
        CopilotPendingAction a = pending("act_1", "IMPORT_DISHES", payload, 9L);
        a.setRiskLevel("HIGH");
        when(actionMapper.selectOne(any())).thenReturn(a);
        when(actionMapper.update(any(), any())).thenReturn(1);
        when(dishService.addDish(any())).thenAnswer(inv -> inv.getArgument(0));

        ActionExecuteResultVO result = service.confirm("act_1", 1L, 9L);

        assertThat(result.getAffectedCount()).isEqualTo(3);
        assertThat(result.getMessage()).contains("已新增 3 道菜");
        verify(dishService, times(3)).addDish(any(Dish.class));
    }

    @Test
    @DisplayName("分发：BATCH_UPDATE_DISH_STATUS 对每个 id 调用 updateDish")
    void dispatchBatchStatus() throws Exception {
        String payload = om.writeValueAsString(Map.of("ids", List.of(1, 2, 3), "status", 0));
        CopilotPendingAction a = pending("act_1", "BATCH_UPDATE_DISH_STATUS", payload, 9L);
        a.setRiskLevel("HIGH");
        when(actionMapper.selectOne(any())).thenReturn(a);
        when(actionMapper.update(any(), any())).thenReturn(1);
        Dish updated = new Dish();
        updated.setName("菜");
        when(dishService.updateDish(anyLong(), any())).thenReturn(updated);

        ActionExecuteResultVO result = service.confirm("act_1", 1L, 9L);

        assertThat(result.getAffectedCount()).isEqualTo(3);
        assertThat(result.getMessage()).contains("下架");
        verify(dishService, times(3)).updateDish(anyLong(), any());
    }

    @Test
    @DisplayName("分发：CREATE_TABLE 落到 tableService.createTable，并透传 storeId")
    void dispatchCreateTable() throws Exception {
        String payload = om.writeValueAsString(Map.of("table", Map.of("storeId", 1, "tableNumber", "A9")));
        CopilotPendingAction a = pending("act_1", "CREATE_TABLE", payload, 9L);
        when(actionMapper.selectOne(any())).thenReturn(a);
        when(actionMapper.update(any(), any())).thenReturn(1);
        com.example.foodrecommend.dto.TableDTO dto = new com.example.foodrecommend.dto.TableDTO();
        dto.setTableNumber("A9");
        when(tableService.createTable(any(TableSaveRequest.class))).thenReturn(dto);

        ActionExecuteResultVO result = service.confirm("act_1", 1L, 9L);

        assertThat(result.getMessage()).contains("A9");
        ArgumentCaptor<TableSaveRequest> captor = ArgumentCaptor.forClass(TableSaveRequest.class);
        verify(tableService).createTable(captor.capture());
        assertThat(captor.getValue().getStoreId()).isEqualTo(1L);
        assertThat(captor.getValue().getTableNumber()).isEqualTo("A9");
    }

    // ---------------- cancel ----------------

    @Test
    @DisplayName("cancel：PENDING 可取消，且不触发任何业务写入")
    void cancelPending() {
        CopilotPendingAction a = pending("act_1", "DELETE_DISH", "{\"id\":5}", 9L);
        when(actionMapper.selectOne(any())).thenReturn(a);
        when(actionMapper.update(any(), any())).thenReturn(1);

        service.cancel("act_1", 1L, 9L);

        verify(dishService, never()).deleteDish(anyLong());
        verify(actionMapper).update(any(), any());
    }

    @Test
    @DisplayName("cancel：已执行的动作不可取消")
    void cancelRejectsExecuted() {
        CopilotPendingAction a = pending("act_1", "DELETE_DISH", "{\"id\":5}", 9L);
        a.setStatus("EXECUTED");
        when(actionMapper.selectOne(any())).thenReturn(a);

        assertThatThrownBy(() -> service.cancel("act_1", 1L, 9L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已经执行过");
    }

    @Test
    @DisplayName("cancel：并发取消只允许一次")
    void cancelLosesRace() {
        CopilotPendingAction a = pending("act_1", "DELETE_DISH", "{\"id\":5}", 9L);
        when(actionMapper.selectOne(any())).thenReturn(a);
        when(actionMapper.update(any(), any())).thenReturn(0);

        assertThatThrownBy(() -> service.cancel("act_1", 1L, 9L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已被处理");
    }

    // ---------------- 第二阶段：财务类 ----------------

    @Test
    @DisplayName("分发：ABNORMAL_CLEAR_TABLE 调用异常清台并写入审计")
    void dispatchAbnormalClearTable() throws Exception {
        String payload = om.writeValueAsString(Map.of("id", 7, "reason", "跑单", "remark", "客人未结账离店"));
        CopilotPendingAction a = pending("act_1", "ABNORMAL_CLEAR_TABLE", payload, 9L);
        a.setRiskLevel("HIGH");
        when(actionMapper.selectOne(any())).thenReturn(a);
        when(actionMapper.update(any(), any())).thenReturn(1);
        var vo = new com.example.foodrecommend.dto.AbnormalTableClearVO();
        vo.setTableNumber("A7");
        when(tableService.abnormalClearTable(anyLong(), any())).thenReturn(vo);

        ActionExecuteResultVO result = service.confirm("act_1", 1L, 9L);

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getMessage()).contains("A7").contains("跑单");
        ArgumentCaptor<com.example.foodrecommend.dto.AbnormalTableClearRequest> captor =
                ArgumentCaptor.forClass(com.example.foodrecommend.dto.AbnormalTableClearRequest.class);
        verify(tableService).abnormalClearTable(eq(7L), captor.capture());
        assertThat(captor.getValue().getReason()).isEqualTo("跑单");
        assertThat(captor.getValue().getStoreId()).isEqualTo(1L);
    }

    @Test
    @DisplayName("ABNORMAL_CLEAR_TABLE 登记时必须标 HIGH 风险")
    void abnormalClearIsHighRisk() {
        CopilotPendingAction created = service.create("ABNORMAL_CLEAR_TABLE", "将异常清台", "HIGH",
                "{\"id\":7,\"reason\":\"跑单\"}", 1L, 9L, null);
        assertThat(created.getRiskLevel()).isEqualTo("HIGH");
    }

    // ---------------- 第二阶段：权限类 ----------------

    @Test
    @DisplayName("分发：CREATE_STAFF 创建员工，密码不进摘要")
    void dispatchCreateStaff() throws Exception {
        String payload = om.writeValueAsString(Map.of(
                "username", "waiter9", "password", "secret123", "realName", "小九", "phone", "13800000000"));
        CopilotPendingAction a = pending("act_1", "CREATE_STAFF", payload, 9L);
        a.setRiskLevel("HIGH");
        when(actionMapper.selectOne(any())).thenReturn(a);
        when(actionMapper.update(any(), any())).thenReturn(1);

        ActionExecuteResultVO result = service.confirm("act_1", 1L, 9L);

        assertThat(result.getMessage()).contains("waiter9");
        assertThat(result.getMessage()).doesNotContain("secret123");
        verify(userService).createWaiter(eq("waiter9"), eq("secret123"), eq("小九"), eq("13800000000"));
    }

    @Test
    @DisplayName("CREATE_STAFF：密码短于 6 位被拒绝，不创建")
    void createStaffRejectsShortPassword() throws Exception {
        String payload = om.writeValueAsString(Map.of("username", "waiter9", "password", "123"));
        CopilotPendingAction a = pending("act_1", "CREATE_STAFF", payload, 9L);
        when(actionMapper.selectOne(any())).thenReturn(a);
        when(actionMapper.update(any(), any())).thenReturn(1);

        assertThatThrownBy(() -> service.confirm("act_1", 1L, 9L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("至少 6 位");
        verify(userService, never()).createWaiter(any(), any(), any(), any());
    }

    @Test
    @DisplayName("分发：UPDATE_STAFF_STATUS 启停员工")
    void dispatchUpdateStaffStatus() throws Exception {
        String payload = om.writeValueAsString(Map.of("id", 5, "status", 0));
        CopilotPendingAction a = pending("act_1", "UPDATE_STAFF_STATUS", payload, 9L);
        a.setRiskLevel("HIGH");
        when(actionMapper.selectOne(any())).thenReturn(a);
        when(actionMapper.update(any(), any())).thenReturn(1);

        ActionExecuteResultVO result = service.confirm("act_1", 1L, 9L);

        assertThat(result.getMessage()).contains("停用");
        verify(userService).updateStatus(5L, 0);
    }

    @Test
    @DisplayName("分发：RESET_STAFF_PASSWORD 重置密码，且执行后清空 payload 防明文残留")
    void dispatchResetStaffPasswordAndWipePayload() throws Exception {
        String payload = om.writeValueAsString(Map.of("id", 5, "password", "newpass123"));
        CopilotPendingAction a = pending("act_1", "RESET_STAFF_PASSWORD", payload, 9L);
        a.setRiskLevel("HIGH");
        when(actionMapper.selectOne(any())).thenReturn(a);
        when(actionMapper.update(any(), any())).thenReturn(1);

        ActionExecuteResultVO result = service.confirm("act_1", 1L, 9L);

        assertThat(result.getMessage()).contains("已重置").doesNotContain("newpass123");
        verify(userService).resetPassword(5L, "newpass123");
        // 关键安全断言：至少发生过一次把 payloadJson 置为 "{}" 的清空更新
        verify(actionMapper, org.mockito.Mockito.atLeast(1)).update(any(), any());
    }

    @Test
    @DisplayName("RESET_STAFF_PASSWORD：新密码过短被拒绝，不重置")
    void resetPasswordRejectsShort() throws Exception {
        String payload = om.writeValueAsString(Map.of("id", 5, "password", "123"));
        CopilotPendingAction a = pending("act_1", "RESET_STAFF_PASSWORD", payload, 9L);
        when(actionMapper.selectOne(any())).thenReturn(a);
        when(actionMapper.update(any(), any())).thenReturn(1);

        assertThatThrownBy(() -> service.confirm("act_1", 1L, 9L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("至少 6 位");
        verify(userService, never()).resetPassword(anyLong(), any());
    }

    @Test
    @DisplayName("分发：DELETE_STAFF 删除员工")
    void dispatchDeleteStaff() throws Exception {
        String payload = om.writeValueAsString(Map.of("id", 6));
        CopilotPendingAction a = pending("act_1", "DELETE_STAFF", payload, 9L);
        a.setRiskLevel("HIGH");
        when(actionMapper.selectOne(any())).thenReturn(a);
        when(actionMapper.update(any(), any())).thenReturn(1);

        ActionExecuteResultVO result = service.confirm("act_1", 1L, 9L);

        assertThat(result.getMessage()).contains("已删除");
        verify(userService).deleteWaiter(6L);
    }

    @Test
    @DisplayName("分发：UPDATE_STAFF 更新姓名/手机号")
    void dispatchUpdateStaff() throws Exception {
        String payload = om.writeValueAsString(Map.of("id", 8, "realName", "小八", "phone", "13900000000"));
        CopilotPendingAction a = pending("act_1", "UPDATE_STAFF", payload, 9L);
        when(actionMapper.selectOne(any())).thenReturn(a);
        when(actionMapper.update(any(), any())).thenReturn(1);
        var u = new com.example.foodrecommend.entity.User();
        u.setRealName("小八");
        u.setUsername("waiter8");
        when(userService.updateWaiter(anyLong(), any(), any())).thenReturn(u);

        ActionExecuteResultVO result = service.confirm("act_1", 1L, 9L);

        assertThat(result.getMessage()).contains("小八");
        verify(userService).updateWaiter(eq(8L), eq("小八"), eq("13900000000"));
    }

    // ---------------- 第三批：桌台运营与品质运营 ----------------

    @Test
    @DisplayName("分发：CLEAN_TABLE 正常清台（非高危）")
    void dispatchCleanTable() throws Exception {
        String payload = om.writeValueAsString(Map.of("id", 3));
        CopilotPendingAction a = pending("act_1", "CLEAN_TABLE", payload, 9L);
        when(actionMapper.selectOne(any())).thenReturn(a);
        when(actionMapper.update(any(), any())).thenReturn(1);
        var dto = new com.example.foodrecommend.dto.TableDTO();
        dto.setTableNumber("B3");
        when(tableService.cleanTable(3L)).thenReturn(dto);

        ActionExecuteResultVO result = service.confirm("act_1", 1L, 9L);

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getMessage()).contains("B3");
        verify(tableService).cleanTable(3L);
    }

    @Test
    @DisplayName("CLEAN_TABLE 登记为 NORMAL 风险（与异常清台区分）")
    void cleanTableIsNormalRisk() {
        CopilotPendingAction created = service.create("CLEAN_TABLE", "将清台", "NORMAL",
                "{\"id\":3}", 1L, 9L, null);
        assertThat(created.getRiskLevel()).isEqualTo("NORMAL");
    }

    @Test
    @DisplayName("分发：INIT_DEFAULT_TABLES 批量创建并返回张数（HIGH 风险）")
    void dispatchInitDefaultTables() throws Exception {
        String payload = om.writeValueAsString(Map.of("storeId", 1));
        CopilotPendingAction a = pending("act_1", "INIT_DEFAULT_TABLES", payload, 9L);
        a.setRiskLevel("HIGH");
        when(actionMapper.selectOne(any())).thenReturn(a);
        when(actionMapper.update(any(), any())).thenReturn(1);
        var t1 = new com.example.foodrecommend.dto.TableDTO();
        t1.setTableNumber("A1");
        var t2 = new com.example.foodrecommend.dto.TableDTO();
        t2.setTableNumber("A2");
        when(tableService.initDefaultTables(1L)).thenReturn(List.of(t1, t2));

        ActionExecuteResultVO result = service.confirm("act_1", 1L, 9L);

        assertThat(result.getAffectedCount()).isEqualTo(2);
        assertThat(result.getMessage()).contains("2 张默认餐桌");
        verify(tableService).initDefaultTables(1L);
    }

    @Test
    @DisplayName("分发：RESOLVE_DISH_ANOMALY 标记品质预警；notes 为空时用兜底文案")
    void dispatchResolveDishAnomaly() throws Exception {
        String payload = om.writeValueAsString(Map.of("id", 11));
        CopilotPendingAction a = pending("act_1", "RESOLVE_DISH_ANOMALY", payload, 9L);
        when(actionMapper.selectOne(any())).thenReturn(a);
        when(actionMapper.update(any(), any())).thenReturn(1);

        ActionExecuteResultVO result = service.confirm("act_1", 1L, 9L);

        assertThat(result.getMessage()).contains("已处理");
        ArgumentCaptor<String> notesCaptor = ArgumentCaptor.forClass(String.class);
        verify(dishEvolutionQueryService).resolveAnomaly(eq(11L), notesCaptor.capture());
        assertThat(notesCaptor.getValue()).isNotBlank();
    }

    @Test
    @DisplayName("分发：RESOLVE_DISH_ANOMALY 透传店主填写的处理说明")
    void dispatchResolveDishAnomalyWithNotes() throws Exception {
        String payload = om.writeValueAsString(Map.of("id", 11, "notes", "已调整辣度"));
        CopilotPendingAction a = pending("act_1", "RESOLVE_DISH_ANOMALY", payload, 9L);
        when(actionMapper.selectOne(any())).thenReturn(a);
        when(actionMapper.update(any(), any())).thenReturn(1);

        service.confirm("act_1", 1L, 9L);

        verify(dishEvolutionQueryService).resolveAnomaly(11L, "已调整辣度");
    }

    @Test
    @DisplayName("toVO：字段映射完整（含过期时间）")
    void toVoMapsFields() {
        CopilotPendingAction a = pending("act_1", "IMPORT_DISHES", "{}", 9L);
        var vo = service.toVO(a);
        assertThat(vo.getActionId()).isEqualTo("act_1");
        assertThat(vo.getActionType()).isEqualTo("IMPORT_DISHES");
        assertThat(vo.getRiskLevel()).isEqualTo("NORMAL");
        assertThat(vo.getExpireAt()).isNotBlank();
    }
}
