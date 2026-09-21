package com.example.foodrecommend.agent.waiter.fc;

import java.util.List;
import java.util.Map;

/**
 * 服务员 FC 智能体工具目录：声明工具名称/描述/参数 schema，供 system prompt 与 LLM 参考。
 * 仅描述性元数据，实际执行在 WaiterAgentOrchestrator 的 switch 中映射到真实服务。
 */
public final class WaiterToolCatalog {

    private WaiterToolCatalog() {}

    public static String render() {
        return """
- transfer_table: 换桌迁移。参数 {from_table(@string 源桌号或桌ID), to_table(@string 目标桌号或桌ID)}。
- rush_order: 桌台催单（后端已废除广播，返回安抚受理回执）。参数 {table(@string 桌号或桌ID可选), table_id(@long 可选)}。
- audit_dish_return: 退菜审核。参数 {order_id(@long), dish_id(@long), approved(@bool 是否同意), quantity(@int 默认1), audit_reason(@string 可选)}。
- mark_dish_status: 更新某桌某菜品状态。参数 {table(@string 桌号), dish_name(@string), status(@string COOKING/READY/SERVED/RETURNED)}。
- query_tables: 查桌位列表。参数 {status(@int 0空闲/1就餐中/2待清理, 可省=全部)}。
- query_table_detail: 查单桌详情。参数 {table(@string 桌号或桌ID)}。
- query_pending_orders: 查待处理/制作中的顾客点单。
- query_my_performance: 查当前服务员今日出餐处理统计。
- reply_directly: 直接终端回答（澄清、拒绝越界、总结）。参数 {narrative(@string 回复话术)}。
""";
    }

    public static List<String> allToolNames() {
        return List.of(
                "transfer_table", "rush_order", "audit_dish_return", "mark_dish_status",
                "query_tables", "query_table_detail", "query_pending_orders",
                "query_my_performance", "reply_directly");
    }
}