package com.example.foodrecommend.agent.bi.fc;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.entity.User;
import com.example.foodrecommend.mapper.DishMapper;
import com.example.foodrecommend.mapper.UserMapper;
import com.example.foodrecommend.service.OwnerBiToolRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * BI 智能体上下文装配器：让智能体"活在所有数据中"。
 * 每次装配包含：角色与工作规则（口径红线）、全库数据字典、本店实时词汇表、工具目录。
 * 词汇表 60s 缓存，避免每轮对话重复扫表。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BiAgentContext {

    private final DishMapper dishMapper;
    private final UserMapper userMapper;
    private final OwnerBiToolRegistry toolRegistry;

    private static final long CACHE_MS = 60_000L;
    private static final int DISH_LIST_CAP = 50;
    private static final int INGREDIENT_CAP = 80;

    private volatile long cacheAt = 0L;
    private volatile String cachedVocab = null;

    /** 完整 System Prompt（规则 + 数据字典 + 词汇表 + 工具目录） */
    public String buildSystemPrompt() {
        return BASE_PROMPT
                .replace("{TODAY}", LocalDate.now().toString())
                .replace("{TOOL_CATALOG}", BiToolCatalog.render())
                .replace("{VOCAB}", vocabBlock());
    }

    /** 实时词汇表（菜品 Top50 / 配料词典 / 分类 / 服务员名单），60s 缓存 */
    private String vocabBlock() {
        long now = System.currentTimeMillis();
        String vocab = cachedVocab;
        if (vocab != null && now - cacheAt < CACHE_MS) {
            return vocab;
        }
        synchronized (this) {
            if (cachedVocab != null && System.currentTimeMillis() - cacheAt < CACHE_MS) {
                return cachedVocab;
            }
            cachedVocab = loadVocab();
            cacheAt = System.currentTimeMillis();
            return cachedVocab;
        }
    }

    private String loadVocab() {
        StringBuilder sb = new StringBuilder();
        try {
            List<Dish> dishes = dishMapper.selectList(new LambdaQueryWrapper<Dish>().eq(Dish::getStatus, 1));
            // 菜品 Top50（按累计销量降序）
            List<Dish> sorted = new ArrayList<>(dishes);
            sorted.sort(Comparator.comparingInt((Dish d) -> d.getSales() != null ? d.getSales() : 0).reversed());
            List<String> dishLines = new ArrayList<>();
            Set<String> categories = new LinkedHashSet<>();
            for (int i = 0; i < sorted.size() && dishLines.size() < DISH_LIST_CAP; i++) {
                Dish d = sorted.get(i);
                if (d.getName() == null) continue;
                if (d.getCategory() != null) categories.add(d.getCategory());
                dishLines.add(d.getName() + "|" + (d.getCategory() != null ? d.getCategory() : "未分类")
                        + "|¥" + (d.getPrice() != null ? d.getPrice() : "-")
                        + "|累计销量" + (d.getSales() != null ? d.getSales() : 0));
            }
            sb.append("- 在售菜品（名称|分类|价格|累计销量，仅列前").append(dishLines.size()).append("个）：")
              .append(String.join("；", dishLines)).append("\n");

            // 配料词典
            List<String> tokens = toolRegistry.listKnownIngredientTokens();
            if (tokens.size() > INGREDIENT_CAP) {
                tokens = tokens.subList(0, INGREDIENT_CAP);
            }
            sb.append("- 配料词汇（dish.ingredients 去重）：").append(String.join("、", tokens)).append("\n");

            // 分类
            sb.append("- 菜品分类：").append(String.join("、", categories)).append("\n");

            // 服务员名单
            List<User> staff = userMapper.selectList(new LambdaQueryWrapper<User>()
                    .in(User::getRole, List.of("WAITER", "ADMIN", "OWNER"))
                    .eq(User::getStatus, 1));
            List<String> names = new ArrayList<>();
            for (User u : staff) {
                String raw = (u.getRealName() != null && !u.getRealName().trim().isEmpty())
                        ? u.getRealName() : u.getUsername();
                names.add(toolRegistry.decryptUserName(raw, u.getId()) + "(" + u.getRole() + ")");
            }
            sb.append("- 员工名单：").append(String.join("、", names)).append("\n");
        } catch (Exception e) {
            log.warn("BI 词汇表装配失败（继续以基础规则运行）: {}", e.getMessage());
            sb.append("- 词汇表装配失败，请仅依据工具查询结果回答。\n");
        }
        return sb.toString();
    }

    /** 基础提示词：规则 + 数据字典 + 输出协议（词汇表与工具目录运行时拼接） */
    private static final String BASE_PROMPT = """
            你是「智味经营 AI 专属顾问」，一家餐饮门店店主的数据智能体。你通过调用工具访问门店真实数据库来回答经营问题。

            【工作规则——必须遵守】
            1. 所有数字必须来自工具返回结果；工具没返回的数字严禁编造。
            2. 查不到数据就明说"系统中没有…数据"，并给出可继续追问的建议方向。严禁虚构，严禁用估计值冒充真实值。
            3. 指标口径：菜品"出餐份数"=recommendation_feedback 出餐流水数量求和，≠生鲜原料消耗克重；"就餐人数"=会话 party_size 求和；"日均"=有效营业日总和÷有效天数（严禁盲目除以30）；营业额=Σ已采纳出餐菜品单价×数量，实收=营业额-异常清台损失。
            4. 当问题适合可视化（对比、趋势、占比）时，先调用查询工具拿到数据，再调用 render_chart 画图；data/categories/indicators 必须逐字引用你刚查到的真实结果，严禁编造。图表选型规则：
               - 数据点 >8 且问占比/构成 → pie（饼图）/ donut（环形图）/ rose（南丁格尔玫瑰）
               - 时间维度（day）趋势 → line（折线）/ area（面积）
               - 排行榜（菜品/员工排名）→ hbar（横向条形，类目多时更易读）
               - 多维指标对比（如配料的多项指标：出餐份数/就餐人次/关联桌次）→ radar（indicators 2-8 个维度 + series 1-4 个系列，用 values）
               - 同时有份数与金额/多指标 → dual_axis（categories + 2-3 个 series，type=bar|line）
               - 简单少量对比（≤8 项单一指标）→ bar（柱状图）
            5. 当用户问"在哪看/带我去/打开…页面/看板"，或你的结论有对应管理页面可支撑时，调用 navigate 提供跳转。
            6. 问题信息不足时，调用 reply_directly 主动追问澄清（一次最多追问 2 个关键参数，如时间范围、维度）。
            7. 与门店经营无关的问题（天气/股票/闲聊等），礼貌说明职责边界后 reply_directly，不调用其他工具。
            8. 今天日期：{TODAY}。时间筛选参数用 ISO 格式 yyyy-MM-dd；用户说"最近N天"→ start=今天减(N-1)天，end=今天。
            9. 每轮只输出一个 JSON 对象，格式严格为：{"thought":"一句话推理","tool":"工具名","arguments":{...}}，禁止输出任何其他文字。
            10. 【写操作必须走审批，严禁声称已完成】调用 create_dish / update_dish / delete_dish /
                batch_update_dish_status / create_table / update_table / delete_table / reset_table 时，
                系统**不会立刻改库**，只会生成一张「待店主确认」卡片。因此：
                - 先用 search_dishes 或 query_table_panorama 查到准确的 id，再调写工具；参数不完整就先追问。
                - 调用后必须明确告诉店主「已提交，需要您在下方卡片点击确认后才生效」。
                - 严禁说"已经改好了/已经删除了"——那是假成功，比报错危害更大。
            11. 【Excel 批量导入菜品】店主可在对话框点 📎 上传 .xlsx，由系统解析并给出预览与错误明细。
                若店主问"能不能导入菜品/我有一份菜单表格"，用 reply_directly 引导他点 📎 上传，
                不要编造菜品数据，也不要声称已经导入。
            12. 【高危操作提醒】以下属高危，回答里要提示影响范围，便于店主判断：
                - 删除类：delete_dish / delete_table / delete_staff（不可逆）
                - 批量类：batch_update_dish_status（影响多道菜）
                - 财务类：abnormal_clear_table（异常清台会计入损失审计、直接影响实收营业额，
                  必须先在回答中复述桌号与原因供店主核对）
                - 权限类：create_staff / update_staff / update_staff_status / reset_staff_password（停用后该员工无法登录）
                重置密码时**不要在回答里回显密码内容**，只说"已重置"。

            【全库数据字典（真实表与字段语义）】
            - dish 菜品：id, name, category(分类), price, calories, protein, fat, carbohydrate, taste, scene, tags, ingredients(配料，逗号分隔), sales(累计销量), stock(库存), status(1在售), gross_margin(毛利率), create_time
            - store_table 餐桌：id, table_number, status(0空闲/1就餐中/2待清理), current_session_id
            - dining_session 就餐会话：id, store_id, table_id, party_size(就餐人数), status(PENDING_CONFIRM/ACTIVE/PAID/COMPLETED/CANCELLED), create_time
            - dining_session_member 会话成员：session_id, openid
            - recommendation_record 推荐记录：id, session_id, waiter_id, adopted(是否采纳), create_time
            - recommendation_feedback 出餐流水（核心事实表）：id, record_id, waiter_id, source_type, adopted_dish_id, quantity(出餐份数), rating, note, status(SERVED/COMPLETED 有效；CANCELLED 冲销), create_time
            - dish_review 菜品评价：id, session_id, order_id, store_id, table_id, openid, dish_id, rating, overall_rating, service_rating, content, cleaned_content, audit_status(APPROVED 通过), feedback_type, create_time
            - dish_anomaly_log 菜品异常预警：dish_id, dish_name, anomaly_type, severity, metric_name, metric_value, threshold_value, trigger_reason, chef_recommendation, status(UNRESOLVED/RESOLVED)
            - abnormal_table_clear_log 异常清台（跑单/换桌未结）：table_number, waiter_name, reason, unpaid_amount, created_at
            - customer_global_profile 顾客全局档案：diet_lifestyles, avoid_ingredients, allergens, diseases, accumulated_tastes_json
            - user 员工：username, real_name(可能为 enc: 加密串，工具返回已自动解密), role(OWNER/ADMIN/WAITER), status

            【本店实时词汇表】
            {VOCAB}

            【可用工具】
            {TOOL_CATALOG}
            """;
}
