package com.example.foodrecommend.agent.bi;

import com.example.foodrecommend.agent.bi.model.*;
import com.example.foodrecommend.model.bi.*;
import com.example.foodrecommend.service.OwnerBiToolRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * DataQueryAgent (Agent 1)
 * 职责：
 * 1. 语义意图识别 (INGREDIENT_QUERY, HEADCOUNT_QUERY, TREND_QUERY, PROFILE_QUERY, REVENUE_QUERY, TURNOVER_QUERY)
 * 2. 动态时间范围解析 (TODAY, YESTERDAY, LAST_7_DAYS, LAST_30_DAYS, ALL_TIME, CUSTOM)
 * 3. 标准食材/实体提取与映射 (猪肉->pork, 番茄->tomato, 牛肉->beef, 鸡肉->chicken, 鸡蛋->egg, 海鲜->seafood)
 * 4. 底层工具路由调度并返回结构化数据结果
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DataQueryAgent {

    private final OwnerBiToolRegistry toolRegistry;

    private static final Pattern DATE_PATTERN = Pattern.compile("(\\d{4}[-/年]\\d{1,2}[-/月]\\d{1,2}日?|\\d{4}-\\d{2}-\\d{2})");

    /**
     * 核心统一入口：分析自然语言提问，执行真实业务数据检索
     */
    public DataQueryResultVO executeQuery(Long storeId, String userMessage) {
        long startTime = System.currentTimeMillis();
        long effectiveStoreId = (storeId != null && storeId > 0) ? storeId : 1L;
        String query = userMessage != null ? userMessage.trim() : "";

        // 1. 动态时间范围解析
        ParsedDateRange dateRange = parseDynamicDateRange(query);

        // 2. 语义意图与目标实体识别
        DataQueryIntent intent = recognizeIntent(query);
        ExtractedEntity entity = extractEntity(query, intent);

        // 3. 路由调度工具中心执行真实业务查询
        Object rawDataset = null;
        int recordCount = 0;
        boolean hasEnoughData = false;
        String querySummary = "";

        switch (intent) {
            case INGREDIENT_QUERY -> {
                if ("ALL_RANKING".equals(entity.canonicalKey)) {
                    IngredientRankingVO ranking = toolRegistry.queryAllIngredientsRanking(
                            effectiveStoreId, dateRange.getStartDateStr(), dateRange.getEndDateStr());
                    rawDataset = ranking;
                    recordCount = (ranking != null && ranking.getRankings() != null) ? ranking.getRankings().size() : 0;
                    hasEnoughData = ranking != null && Boolean.TRUE.equals(ranking.getHasEnoughData());
                    querySummary = String.format("执行全食材出餐排行榜查询，共检索 %d 项主要食材流水", recordCount);
                } else {
                    IngredientConsumptionVO consumption = toolRegistry.queryIngredientServings(
                            effectiveStoreId, entity.canonicalKey, dateRange.getStartDateStr(), dateRange.getEndDateStr());
                    rawDataset = consumption;
                    recordCount = (consumption != null && consumption.getOrderLineCount() != null) ? consumption.getOrderLineCount().intValue() : 0;
                    hasEnoughData = consumption != null && Boolean.TRUE.equals(consumption.getHasEnoughData());
                    querySummary = String.format("检索包含【%s】食材的出餐销售记录，匹配 %d 笔订单流水",
                            entity.displayName, recordCount);
                }
            }
            case HEADCOUNT_QUERY, TREND_QUERY -> {
                DiningHeadcountStatsVO stats = toolRegistry.queryDiningHeadcountStats(
                        effectiveStoreId, dateRange.getStartDateStr(), dateRange.getEndDateStr());
                rawDataset = stats;
                recordCount = (stats != null && stats.getValidDaysCount() != null) ? stats.getValidDaysCount() : 0;
                hasEnoughData = stats != null && Boolean.TRUE.equals(stats.getHasEnoughData());
                querySummary = String.format("检索【%s】期间的客流会话，统计包含 %d 个有效就餐营业日",
                        dateRange.getLabel(), recordCount);
            }
            case PROFILE_QUERY -> {
                CustomerProfilesSummaryVO profileSummary = toolRegistry.queryCustomerProfilesSummary(effectiveStoreId);
                rawDataset = profileSummary;
                recordCount = (profileSummary != null && profileSummary.getTotalProfiles() != null) ? profileSummary.getTotalProfiles() : 0;
                hasEnoughData = profileSummary != null && Boolean.TRUE.equals(profileSummary.getHasEnoughData());
                querySummary = String.format("检索系统顾客全局健康与偏好档案库，匹配 %d 位顾客画像", recordCount);
            }
            case TURNOVER_QUERY -> {
                var turnover = toolRegistry.queryTableTurnoverRate(
                        effectiveStoreId, dateRange.getStartDateStr(), dateRange.getEndDateStr());
                rawDataset = turnover;
                recordCount = (turnover != null && turnover.getTotalSessions() != null) ? turnover.getTotalSessions() : 0;
                hasEnoughData = recordCount > 0;
                querySummary = String.format("统计【%s】期间餐桌周转率，涵盖 %d 批接待会话",
                        dateRange.getLabel(), recordCount);
            }
            case REVENUE_QUERY -> {
                var rev = toolRegistry.queryStoreRevenueSummary(
                        effectiveStoreId, dateRange.getStartDateStr(), dateRange.getEndDateStr());
                rawDataset = rev;
                recordCount = (rev != null && rev.getWaiterBreakdown() != null) ? rev.getWaiterBreakdown().size() : 0;
                hasEnoughData = rev != null && rev.getGrossSales() != null;
                querySummary = String.format("统计【%s】营业额与服务员出餐实收流水", dateRange.getLabel());
            }
            default -> {
                querySummary = "未识别出明确数据统计意图";
                hasEnoughData = false;
            }
        }

        long duration = System.currentTimeMillis() - startTime;
        return DataQueryResultVO.builder()
                .intent(intent)
                .dateRange(dateRange)
                .rawQuery(query)
                .targetEntity(entity.canonicalKey)
                .targetDisplayName(entity.displayName)
                .rawDataset(rawDataset)
                .recordCount(recordCount)
                .hasEnoughData(hasEnoughData)
                .executionDurationMs(Math.max(duration, 5L))
                .querySummary(querySummary)
                .build();
    }

    /**
     * 识别查询意图
     */
    public DataQueryIntent recognizeIntent(String query) {
        if (query == null || query.trim().isEmpty()) {
            return DataQueryIntent.UNKNOWN;
        }
        String q = query.toLowerCase();

        // 0. 排除菜品热销榜等专用经营工具查询（避免误入食材分析）
        if ((containsAny(q, "热销", "爆款", "畅销", "卖得好", "菜品排行", "销量榜") && !q.contains("食材"))
                || containsAny(q, "服务员", "员工绩效", "提成", "阿强", "小李")) {
            return DataQueryIntent.UNKNOWN;
        }

        // 1. 食材排行与单品食材查询
        if (q.contains("哪种食材") || q.contains("食材排行") || q.contains("食材榜") || q.contains("食材消耗最多") || q.contains("食材统计")) {
            return DataQueryIntent.INGREDIENT_QUERY;
        }
        if (containsAny(q, "猪肉", "排骨", "五花肉", "小炒肉", "回锅肉", "番茄", "西红柿", "牛肉", "牛排", "牛腩",
                "鸡肉", "鸡胸", "辣子鸡", "鸡蛋", "蛋类", "皮蛋", "海鲜", "鱼", "虾", "松茸", "燕窝", "松露", "鹅肝", "鲍鱼", "羊肉", "鸭肉")
                || ((q.contains("吃了") || q.contains("消耗")) && containsAny(q, "肉", "蛋", "鱼", "虾", "海鲜"))) {
            return DataQueryIntent.INGREDIENT_QUERY;
        }

        // 2. 用户画像查询 (Case 5)
        if (containsAny(q, "用户画像", "顾客画像", "客群画像", "顾客群体", "客群特征", "人群特征", "忌口", "过敏", "偏好分布")) {
            return DataQueryIntent.PROFILE_QUERY;
        }

        // 3. 就餐人数与均值严谨统计 (Case 3)
        if (containsAny(q, "平均", "日均", "平均人数", "平均就餐", "日均客流", "日均就餐", "几个人吃饭")) {
            return DataQueryIntent.HEADCOUNT_QUERY;
        }

        // 4. 餐桌翻台率
        if (containsAny(q, "翻台", "周转", "桌台使用率")) {
            return DataQueryIntent.TURNOVER_QUERY;
        }

        // 5. 营业额与销售额
        if (containsAny(q, "营业额", "销售额", "营收", "跑单", "逃单", "收入", "实收")) {
            return DataQueryIntent.REVENUE_QUERY;
        }

        // 6. 就餐人数走势与时间序列 (Case 4, Case 7)
        if (containsAny(q, "趋势", "走势", "折线图", "每天", "连续") && containsAny(q, "人", "客流", "吃饭", "就餐")) {
            return DataQueryIntent.TREND_QUERY;
        }
        if (containsAny(q, "就餐人数", "客流量", "客流", "多少人就餐", "多少人吃饭", "几个人就餐", "就餐")) {
            return DataQueryIntent.HEADCOUNT_QUERY;
        }

        return DataQueryIntent.UNKNOWN;
    }

    /**
     * 动态时间范围解析
     */
    public ParsedDateRange parseDynamicDateRange(String query) {
        LocalDate today = LocalDate.now();
        if (query == null || query.trim().isEmpty()) {
            return buildAllTimeRange();
        }

        Matcher matcher = DATE_PATTERN.matcher(query);
        String firstDate = null;
        String secondDate = null;
        if (matcher.find()) {
            firstDate = normalizeDateStr(matcher.group(1));
            if (matcher.find()) {
                secondDate = normalizeDateStr(matcher.group(1));
            }
        }

        if (firstDate != null && secondDate != null) {
            LocalDate d1 = LocalDate.parse(firstDate);
            LocalDate d2 = LocalDate.parse(secondDate);
            LocalDate start = d1.isBefore(d2) ? d1 : d2;
            LocalDate end = d1.isBefore(d2) ? d2 : d1;
            return ParsedDateRange.builder()
                    .type(DateRangeType.CUSTOM)
                    .label(start + " 至 " + end)
                    .startDateStr(start.toString())
                    .endDateStr(end.toString())
                    .startDateTime(start.atStartOfDay())
                    .endDateTime(end.atTime(LocalTime.MAX))
                    .build();
        } else if (firstDate != null) {
            LocalDate d = LocalDate.parse(firstDate);
            return ParsedDateRange.builder()
                    .type(DateRangeType.CUSTOM)
                    .label(firstDate)
                    .startDateStr(d.toString())
                    .endDateStr(d.toString())
                    .startDateTime(d.atStartOfDay())
                    .endDateTime(d.atTime(LocalTime.MAX))
                    .build();
        }

        if (query.contains("今天") || query.contains("今日")) {
            return ParsedDateRange.builder()
                    .type(DateRangeType.TODAY)
                    .label("今天")
                    .startDateStr(today.toString())
                    .endDateStr(today.toString())
                    .startDateTime(today.atStartOfDay())
                    .endDateTime(today.atTime(LocalTime.MAX))
                    .build();
        }

        if (query.contains("昨天") || query.contains("昨日")) {
            LocalDate yesterday = today.minusDays(1);
            return ParsedDateRange.builder()
                    .type(DateRangeType.YESTERDAY)
                    .label("昨天")
                    .startDateStr(yesterday.toString())
                    .endDateStr(yesterday.toString())
                    .startDateTime(yesterday.atStartOfDay())
                    .endDateTime(yesterday.atTime(LocalTime.MAX))
                    .build();
        }

        if (query.contains("最近7天") || query.contains("近7天") || query.contains("本周") || query.contains("近一周")) {
            LocalDate start = today.minusDays(6);
            return ParsedDateRange.builder()
                    .type(DateRangeType.LAST_7_DAYS)
                    .label("最近7天")
                    .startDateStr(start.toString())
                    .endDateStr(today.toString())
                    .startDateTime(start.atStartOfDay())
                    .endDateTime(today.atTime(LocalTime.MAX))
                    .build();
        }

        if (query.contains("最近30天") || query.contains("近30天") || query.contains("本月") || query.contains("近一月") || query.contains("近一个月")) {
            LocalDate start = today.minusDays(29);
            return ParsedDateRange.builder()
                    .type(DateRangeType.LAST_30_DAYS)
                    .label("最近30天")
                    .startDateStr(start.toString())
                    .endDateStr(today.toString())
                    .startDateTime(start.atStartOfDay())
                    .endDateTime(today.atTime(LocalTime.MAX))
                    .build();
        }

        return buildAllTimeRange();
    }

    private ParsedDateRange buildAllTimeRange() {
        return ParsedDateRange.builder()
                .type(DateRangeType.ALL_TIME)
                .label("全部历史")
                .startDateStr(null)
                .endDateStr(null)
                .startDateTime(null)
                .endDateTime(null)
                .build();
    }

    /**
     * 提取标准食材/实体
     */
    public ExtractedEntity extractEntity(String query, DataQueryIntent intent) {
        if (intent == DataQueryIntent.INGREDIENT_QUERY) {
            if (query.contains("哪种食材") || query.contains("食材排行") || query.contains("食材榜") || query.contains("食材消耗最多")) {
                return new ExtractedEntity("ALL_RANKING", "全食材排行");
            }
            if (containsAny(query, "猪肉", "排骨", "五花肉", "小炒肉", "回锅肉", "里脊")) {
                return new ExtractedEntity("pork", "猪肉");
            }
            if (containsAny(query, "番茄", "西红柿")) {
                return new ExtractedEntity("tomato", "番茄/西红柿");
            }
            if (containsAny(query, "牛肉", "牛排", "牛腩", "牛柳", "肥牛")) {
                return new ExtractedEntity("beef", "牛肉");
            }
            if (containsAny(query, "鸡肉", "鸡胸", "辣子鸡", "白切鸡", "黄焖鸡", "口水鸡", "鸡丁")) {
                return new ExtractedEntity("chicken", "鸡肉");
            }
            if (containsAny(query, "鸡蛋", "蛋类", "皮蛋", "炒蛋")) {
                return new ExtractedEntity("egg", "蛋类");
            }
            if (containsAny(query, "虾", "白灼虾", "虾仁", "虾饺")) {
                return new ExtractedEntity("shrimp", "虾类");
            }
            if (containsAny(query, "鱼", "水煮鱼", "酸菜鱼", "鲈鱼", "三文鱼", "鳕鱼")) {
                return new ExtractedEntity("fish", "鱼类");
            }
            if (containsAny(query, "海鲜", "花甲", "扇贝", "小龙虾", "鱿鱼", "蟹")) {
                return new ExtractedEntity("seafood", "海鲜");
            }

            // 检查特定食材关键词（如松茸、松露、燕窝等，支持 Case 8 零数据真实判定）
            String[] candidateKeywords = {"松茸", "松露", "燕窝", "鹅肝", "鲍鱼", "海参", "龙虾", "羊肉", "鸭肉"};
            for (String kw : candidateKeywords) {
                if (query.contains(kw)) {
                    return new ExtractedEntity(kw, kw);
                }
            }

            // 正则兜底提取：提取 "xxx吃了多少" 或 "xxx消耗" 中的实体
            Pattern p = Pattern.compile("([\\u4e00-\\u9fa5]{2,4})(?:吃了多少|消耗多少|吃了|消耗)");
            Matcher m = p.matcher(query);
            if (m.find()) {
                String term = m.group(1);
                return new ExtractedEntity(term, term);
            }
        }

        return new ExtractedEntity("GENERAL", "综合经营数据");
    }

    private static boolean containsAny(String str, String... keywords) {
        if (str == null) return false;
        for (String kw : keywords) {
            if (str.contains(kw)) return true;
        }
        return false;
    }

    private String normalizeDateStr(String raw) {
        if (raw == null) return null;
        String clean = raw.replace("年", "-").replace("月", "-").replace("日", "").replace("/", "-").trim();
        String[] parts = clean.split("-");
        if (parts.length == 3) {
            try {
                int y = Integer.parseInt(parts[0]);
                int m = Integer.parseInt(parts[1]);
                int d = Integer.parseInt(parts[2]);
                return String.format("%04d-%02d-%02d", y, m, d);
            } catch (Exception ignored) {}
        }
        return clean;
    }

    public record ExtractedEntity(String canonicalKey, String displayName) {}
}
