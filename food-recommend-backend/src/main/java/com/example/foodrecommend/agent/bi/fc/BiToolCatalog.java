package com.example.foodrecommend.agent.bi.fc;

import java.util.List;

/**
 * BI 智能体工具目录（暴露给 LLM 的工具清单与参数说明）。
 * 所有查询工具均映射到真实 SQL（OwnerBiToolRegistry / DataAnalyticsMapper），
 * render_chart / navigate / reply_directly 由 Orchestrator 直接处理。
 */
public final class BiToolCatalog {

    public record ToolDef(String name, String description, String params) {}

    public static final List<ToolDef> TOOLS = List.of(
            new ToolDef("query_sales_aggregation",
                    "通用销售聚合：按菜品/分类/日期/服务员维度统计出餐份数、销售额、订单明细数（排除已冲销 CANCELLED 流水）。适合：最火爆的菜、各菜品销量排行、哪天营业额最高、谁出餐最多。",
                    "{\"dimension\":\"dish|category|day|waiter 必填\",\"dish_name\":\"可选，菜品名模糊过滤\",\"category\":\"可选，菜品分类精确过滤\",\"start\":\"可选 yyyy-MM-dd\",\"end\":\"可选 yyyy-MM-dd\",\"limit\":\"可选 1-50 默认10，按出餐份数降序\"}"),
            new ToolDef("compare_ingredients",
                    "多食材出餐对比：分别统计每种食材关联菜品的出餐份数、订单明细数、就餐人次、关联桌次。适合：客人点了多少份猪肉多少份牛肉这类对比问题。",
                    "{\"ingredients\":\"字符串数组，1-5 个食材名，如 [\\\"猪肉\\\",\\\"牛肉\\\"]\",\"start\":\"可选\",\"end\":\"可选\"}"),
            new ToolDef("query_ingredient_detail",
                    "单食材出餐明细：含该食材的各菜品出餐明细、就餐人次、关联桌次、配方理论消耗估算。",
                    "{\"ingredient\":\"食材名 必填\",\"start\":\"可选\",\"end\":\"可选\"}"),
            new ToolDef("query_all_ingredients_ranking",
                    "全食材出餐排行榜：六大核心食材类（鸡肉/猪肉/蛋/鱼/虾/牛肉）关联出餐量降序排名。",
                    "{\"start\":\"可选\",\"end\":\"可选\"}"),
            new ToolDef("search_dishes",
                    "菜品目录检索：按名称/分类/配料反查在售菜品与价格、销量、库存、毛利率。",
                    "{\"keyword\":\"可选，菜名模糊\",\"category\":\"可选\",\"ingredient\":\"可选，含该配料\",\"limit\":\"可选 1-20 默认10\"}"),
            new ToolDef("query_dish_reviews",
                    "顾客评价检索：已审核通过的真实评价明细，支持按菜名、星级、正负面过滤。",
                    "{\"dish_name\":\"可选，菜名模糊\",\"sentiment\":\"可选 positive|negative|all\",\"rating_min\":\"可选 1-5\",\"start\":\"可选\",\"end\":\"可选\",\"limit\":\"可选 1-20 默认10\"}"),
            new ToolDef("query_session_stats",
                    "就餐会话统计：day=每日就餐人数/批次走势与日均（严谨口径：有效营业日总和÷有效天数）；table=餐桌翻台率与近7天走势。",
                    "{\"dimension\":\"day|table 必填\",\"start\":\"可选\",\"end\":\"可选\"}"),
            new ToolDef("query_revenue_summary",
                    "全店营收对账：总销售额、实收营业额、异常清台损失（跑单/换桌未结）与损耗率、服务员营收分解。",
                    "{\"start\":\"可选\",\"end\":\"可选\"}"),
            new ToolDef("query_waiter_performance",
                    "服务员绩效：个人营收、完成单量、推荐采纳率、责任异常损失。支持按姓名过滤。",
                    "{\"waiter_name\":\"可选，如 小李\",\"start\":\"可选\",\"end\":\"可选\"}"),
            new ToolDef("query_table_panorama",
                    "餐桌全景实时状态：空闲/就餐中/待清理桌数与每张桌的状态。",
                    "{}"),
            new ToolDef("query_abnormal_clear_logs",
                    "异常清台日志明细：跑单、换桌未结的桌号、责任人、原因与金额。",
                    "{\"start\":\"可选\",\"end\":\"可选\",\"limit\":\"可选 1-20 默认10\"}"),
            new ToolDef("query_customer_profiles",
                    "顾客全局画像分布：饮食生活方式、忌口食材、过敏原、疾病、口味标签分布统计。",
                    "{}"),
            new ToolDef("render_chart",
                    "生成可视化图表（对比/趋势/占比时才调用）。data/categories/indicators 必须逐字引用你刚通过查询工具拿到的真实数据点，严禁编造。选型：占比构成→pie/donut/rose；时间趋势→line/area；排行榜→hbar；多维指标对比→radar；份数与金额等多指标并存→dual_axis；简单少量对比→bar。",
                    "{\"type\":\"bar|line|pie|area|hbar|donut|rose|radar|dual_axis 必填\",\"title\":\"图表标题\","
                    + "\"data\":\"单系列用：[{\\\"name\\\":\\\"农家小炒肉\\\",\\\"value\\\":12},...] 1-50 个点\","
                    + "\"categories\":\"dual_axis 用：类目名数组，如 [\\\"红烧牛肉\\\",\\\"农家小炒肉\\\"] 1-50 个\","
                    + "\"indicators\":\"radar 用：[{\\\"name\\\":\\\"出餐份数\\\",\\\"max\\\":50},...] 2-8 个维度\","
                    + "\"series\":\"多系列用：[{\\\"name\\\":\\\"份数\\\",\\\"type\\\":\\\"bar\\\",\\\"data\\\":[12,5]}]（dual_axis 2-3 个，type=bar|line；radar 1-4 个且用 values 代替 data）；长度必须与 categories/indicators 对齐\","
                    + "\"x_label\":\"可选\",\"y_label\":\"可选\",\"series_name\":\"可选\"}"),
            new ToolDef("navigate",
                    "提供跳转管理页面的深链卡片（用户问在哪看/带我去/打开看板，或答案有对应管理页时调用）。",
                    "{\"page\":\"analytics|dishes|tables|users|dish-reputation|records|dashboard 必填\",\"reason\":\"一句话说明为什么推荐去这个页面\",\"params\":\"可选，预填筛选参数对象\"}"),
            new ToolDef("reply_directly",
                    "最终回答（结束循环）。narrative 为给店主看的一段完整 markdown 回答；也可用于需要澄清时的礼貌追问、或职责范围外的礼貌拒答。",
                    "{\"narrative\":\"markdown 文本 必填\"}"),

            // ================= 写操作（统一走审批框架，绝不直接落库）=================
            new ToolDef("create_dish",
                    "新增单个菜品。调用后会生成「待店主确认」卡片，确认后才真正入库——所以你要在 narrative 里说明已提交待确认。",
                    "{\"name\":\"菜品名称 必填\",\"price\":\"价格 必填，0-99999\",\"category\":\"分类 可选\",\"taste\":\"口味 可选\",\"ingredients\":\"配料，逗号分隔 可选\",\"description\":\"描述 可选\",\"stock\":\"库存 可选\",\"status\":\"1上架/0下架，默认1\"}"),
            new ToolDef("update_dish",
                    "修改已有菜品（先用 search_dishes 查到 id）。调用后生成待确认卡片。",
                    "{\"id\":\"菜品ID 必填\",\"price\":\"可选\",\"category\":\"可选\",\"taste\":\"可选\",\"description\":\"可选\",\"stock\":\"可选\",\"status\":\"可选 1上架/0下架\"}"),
            new ToolDef("delete_dish",
                    "删除菜品（高危不可逆）。调用后生成待确认卡片，需店主确认。",
                    "{\"id\":\"菜品ID 必填\",\"name\":\"菜品名，用于摘要展示 可选\"}"),
            new ToolDef("batch_update_dish_status",
                    "批量上架/下架菜品（高危批量操作）。调用后生成待确认卡片。",
                    "{\"ids\":\"菜品ID数组 必填\",\"status\":\"1上架/0下架 必填\"}"),
            new ToolDef("create_table",
                    "新增餐桌。调用后生成待确认卡片。",
                    "{\"tableNumber\":\"桌号 必填\",\"storeId\":\"门店ID 可选默认1\",\"status\":\"状态 可选，默认0空闲\"}"),
            new ToolDef("update_table",
                    "修改餐桌（先用 query_table_panorama 查 id）。调用后生成待确认卡片。",
                    "{\"id\":\"桌台ID 必填\",\"tableNumber\":\"可选\",\"status\":\"可选\"}"),
            new ToolDef("delete_table",
                    "删除餐桌（高危不可逆）。调用后生成待确认卡片。",
                    "{\"id\":\"桌台ID 必填\",\"tableNumber\":\"桌号，用于摘要展示 可选\"}"),
            new ToolDef("reset_table",
                    "重置餐桌状态（清空占用）。调用后生成待确认卡片。",
                    "{\"id\":\"桌台ID 必填\"}"),

            // ---------- 财务类（高危） ----------
            new ToolDef("abnormal_clear_table",
                    "异常清台（高危财务操作）：客人跑单/换桌未结时释放餐桌，会记入损失审计日志并影响实收营业额。务必先向店主确认桌号与原因，调用后生成待确认卡片。",
                    "{\"id\":\"桌台ID 必填（先 query_table_panorama 查）\",\"reason\":\"异常原因 必填，如 跑单/换桌未结\",\"remark\":\"补充备注 可选\"}"),

            // ---------- 权限类（高危） ----------
            new ToolDef("create_staff",
                    "新增员工账号（高危权限操作）。调用后生成待确认卡片，店主确认后才创建。",
                    "{\"username\":\"登录用户名 必填\",\"password\":\"初始密码 必填(至少6位)\",\"realName\":\"姓名 可选\",\"phone\":\"手机号 可选\"}"),
            new ToolDef("update_staff",
                    "修改员工姓名/手机号（高危权限操作）。调用后生成待确认卡片。",
                    "{\"id\":\"员工ID 必填\",\"realName\":\"新姓名 可选\",\"phone\":\"新手机号 可选\",\"name\":\"员工姓名，用于摘要 可选\"}"),
            new ToolDef("update_staff_status",
                    "启用或停用员工账号（高危权限操作，停用后该员工无法登录）。调用后生成待确认卡片。",
                    "{\"id\":\"员工ID 必填\",\"status\":\"1启用/0停用 必填\",\"name\":\"员工姓名，用于摘要 可选\"}"),
            new ToolDef("reset_staff_password",
                    "重置员工登录密码（高危权限操作）。摘要与日志都不会回显密码明文；调用后生成待确认卡片。",
                    "{\"id\":\"员工ID 必填\",\"password\":\"新密码 必填(至少6位)\",\"name\":\"员工姓名，用于摘要 可选\"}"),
            new ToolDef("delete_staff",
                    "删除员工账号（高危不可逆）。调用后生成待确认卡片。",
                    "{\"id\":\"员工ID 必填\",\"name\":\"员工姓名，用于摘要 可选\"}"),

            // ---------- 桌台运营与品质运营（第三批） ----------
            new ToolDef("clean_table",
                    "正常清台：客人已结账离店后释放餐桌（与 abnormal_clear_table 不同，清台不涉及损失）。调用后生成待确认卡片。",
                    "{\"id\":\"桌台ID 必填（先 query_table_panorama 查）\",\"tableNumber\":\"桌号，用于摘要 可选\"}"),
            new ToolDef("init_default_tables",
                    "初始化本店默认桌台（高危批量操作：会一次性创建一批餐桌）。仅在门店尚未配置桌台、或店主明确要求重置桌台时调用；调用后生成待确认卡片。",
                    "{\"storeId\":\"门店ID 可选默认1\"}"),
            new ToolDef("resolve_dish_anomaly",
                    "把一条菜品品质预警标记为「已处理」并归档（如后厨已调整配方）。先 list 出异常再用本工具。",
                    "{\"id\":\"异常记录ID 必填\",\"notes\":\"处理说明 可选，如 已调整辣度\",\"dishName\":\"菜品名，用于摘要 可选\"}")
    );

    private BiToolCatalog() {}

    /** 渲染进 System Prompt 的紧凑工具目录文本 */
    public static String render() {
        StringBuilder sb = new StringBuilder();
        for (ToolDef t : TOOLS) {
            sb.append("- ").append(t.name()).append("：").append(t.description()).append("\n  参数: ").append(t.params()).append("\n");
        }
        return sb.toString();
    }
}
