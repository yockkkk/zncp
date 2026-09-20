package com.example.foodrecommend.agent.bi;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.agent.bi.model.*;
import com.example.foodrecommend.dto.copilot.*;
import com.example.foodrecommend.entity.*;
import com.example.foodrecommend.mapper.*;
import com.example.foodrecommend.model.bi.*;
import com.example.foodrecommend.security.PrivacyCryptoService;
import com.example.foodrecommend.service.DishEvolutionEngine;
import com.example.foodrecommend.service.OwnerBiToolRegistry;
import com.example.foodrecommend.service.TableService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * Milestone 1 核心数据接口与 ToolRegistry 清洗校验单元测试套件
 */
@ExtendWith(MockitoExtension.class)
class DataQueryAgentAndToolRegistryM1Test {

    @Mock private RecommendationRecordMapper recordMapper;
    @Mock private RecommendationFeedbackMapper feedbackMapper;
    @Mock private StoreTableMapper storeTableMapper;
    @Mock private DishMapper dishMapper;
    @Mock private UserMapper userMapper;
    @Mock private DishReviewMapper dishReviewMapper;
    @Mock private DishAnomalyLogMapper dishAnomalyLogMapper;
    @Mock private TableService tableService;
    @Mock private DishEvolutionEngine dishEvolutionEngine;
    @Mock private PrivacyCryptoService privacyCryptoService;
    @Mock private DiningSessionMapper diningSessionMapper;
    @Mock private DataAnalyticsMapper dataAnalyticsMapper;

    private OwnerBiToolRegistry toolRegistry;
    private DataQueryAgent dataQueryAgent;

    @BeforeEach
    void setUp() {
        toolRegistry = new OwnerBiToolRegistry(
                recordMapper, feedbackMapper, storeTableMapper, dishMapper,
                userMapper, dishReviewMapper, dishAnomalyLogMapper,
                tableService, dishEvolutionEngine, privacyCryptoService,
                diningSessionMapper, dataAnalyticsMapper
        );
        dataQueryAgent = new DataQueryAgent(toolRegistry);
    }

    // =========================================================================
    // 1. DataQueryAgent 意图识别测试
    // =========================================================================
    @Test
    @DisplayName("M1 DataQueryAgent: 意图识别准确性测试")
    void testIntentRecognition() {
        assertThat(dataQueryAgent.recognizeIntent("有几个人吃了猪肉，一共点了多少份？"))
                .isEqualTo(DataQueryIntent.INGREDIENT_QUERY);
        assertThat(dataQueryAgent.recognizeIntent("番茄消耗多少？番茄一共吃了多少份？"))
                .isEqualTo(DataQueryIntent.INGREDIENT_QUERY);
        assertThat(dataQueryAgent.recognizeIntent("哪种食材消耗最多？做个食材消耗排行榜"))
                .isEqualTo(DataQueryIntent.INGREDIENT_QUERY);
        assertThat(dataQueryAgent.recognizeIntent("最近有几个人吃了松茸？燕窝消耗了多少？"))
                .isEqualTo(DataQueryIntent.INGREDIENT_QUERY);
        assertThat(dataQueryAgent.recognizeIntent("我们店平均每天有多少人就餐？平均就餐人数是多少？"))
                .isEqualTo(DataQueryIntent.HEADCOUNT_QUERY);
        assertThat(dataQueryAgent.recognizeIntent("帮我查一下最近30天每天多少人吃饭，输出就餐趋势"))
                .isEqualTo(DataQueryIntent.TREND_QUERY);
        assertThat(dataQueryAgent.recognizeIntent("我们店的顾客用户画像是什么？有什么饮食偏好和忌口？"))
                .isEqualTo(DataQueryIntent.PROFILE_QUERY);
        assertThat(dataQueryAgent.recognizeIntent("帮我调出最近几天的餐桌翻台率走势"))
                .isEqualTo(DataQueryIntent.TURNOVER_QUERY);
        assertThat(dataQueryAgent.recognizeIntent("查看今日全店营业额与销售实收"))
                .isEqualTo(DataQueryIntent.REVENUE_QUERY);
        assertThat(dataQueryAgent.recognizeIntent("火星基地建设进度如何"))
                .isEqualTo(DataQueryIntent.UNKNOWN);
    }

    // =========================================================================
    // 2. DataQueryAgent 动态时间区间解析测试
    // =========================================================================
    @Test
    @DisplayName("M1 DataQueryAgent: 动态时间范围解析测试")
    void testDynamicDateRangeParsing() {
        ParsedDateRange rToday = dataQueryAgent.parseDynamicDateRange("查询今天的就餐人数");
        assertThat(rToday.getType()).isEqualTo(DateRangeType.TODAY);
        assertThat(rToday.getStartDateStr()).isEqualTo(LocalDate.now().toString());

        ParsedDateRange rYesterday = dataQueryAgent.parseDynamicDateRange("昨天的营收是多少");
        assertThat(rYesterday.getType()).isEqualTo(DateRangeType.YESTERDAY);
        assertThat(rYesterday.getStartDateStr()).isEqualTo(LocalDate.now().minusDays(1).toString());

        ParsedDateRange r7d = dataQueryAgent.parseDynamicDateRange("最近7天猪肉消耗量");
        assertThat(r7d.getType()).isEqualTo(DateRangeType.LAST_7_DAYS);
        assertThat(r7d.getStartDateStr()).isEqualTo(LocalDate.now().minusDays(6).toString());

        ParsedDateRange r30d = dataQueryAgent.parseDynamicDateRange("最近30天每天多少人吃饭");
        assertThat(r30d.getType()).isEqualTo(DateRangeType.LAST_30_DAYS);
        assertThat(r30d.getStartDateStr()).isEqualTo(LocalDate.now().minusDays(29).toString());

        ParsedDateRange rCustom = dataQueryAgent.parseDynamicDateRange("查询 2026-09-13 至 2026-09-15 的客流");
        assertThat(rCustom.getType()).isEqualTo(DateRangeType.CUSTOM);
        assertThat(rCustom.getStartDateStr()).isEqualTo("2026-09-13");
        assertThat(rCustom.getEndDateStr()).isEqualTo("2026-09-15");

        ParsedDateRange rAll = dataQueryAgent.parseDynamicDateRange("总共点了多少份");
        assertThat(rAll.getType()).isEqualTo(DateRangeType.ALL_TIME);
        assertThat(rAll.getStartDateStr()).isNull();
    }

    // =========================================================================
    // 3. DataQueryAgent 标准实体提取测试
    // =========================================================================
    @Test
    @DisplayName("M1 DataQueryAgent: 标准食材与实体提取测试")
    void testCanonicalEntityExtraction() {
        var e1 = dataQueryAgent.extractEntity("有几个人吃了小炒肉和红烧排骨", DataQueryIntent.INGREDIENT_QUERY);
        assertThat(e1.canonicalKey()).isEqualTo("pork");
        assertThat(e1.displayName()).isEqualTo("猪肉");

        var e2 = dataQueryAgent.extractEntity("番茄消耗了多少份", DataQueryIntent.INGREDIENT_QUERY);
        assertThat(e2.canonicalKey()).isEqualTo("tomato");
        assertThat(e2.displayName()).isEqualTo("番茄/西红柿");

        var e3 = dataQueryAgent.extractEntity("哪种食材消耗最多", DataQueryIntent.INGREDIENT_QUERY);
        assertThat(e3.canonicalKey()).isEqualTo("ALL_RANKING");

        var e4 = dataQueryAgent.extractEntity("松茸吃了多少", DataQueryIntent.INGREDIENT_QUERY);
        assertThat(e4.canonicalKey()).isEqualTo("松茸");
        assertThat(e4.displayName()).isEqualTo("松茸");

        var e5 = dataQueryAgent.extractEntity("牛排和肥牛点了多少", DataQueryIntent.INGREDIENT_QUERY);
        assertThat(e5.canonicalKey()).isEqualTo("beef");

        var e6 = dataQueryAgent.extractEntity("白切鸡和宫保鸡丁出餐量", DataQueryIntent.INGREDIENT_QUERY);
        assertThat(e6.canonicalKey()).isEqualTo("chicken");

        var e7 = dataQueryAgent.extractEntity("皮蛋瘦肉粥中的蛋类", DataQueryIntent.INGREDIENT_QUERY);
        assertThat(e7.canonicalKey()).isEqualTo("egg");
    }

    // =========================================================================
    // 4. OwnerBiToolRegistry 清洗验证：真实 waiter loss 与 table turnover 零 mock
    // =========================================================================
    @Test
    @DisplayName("M1 OwnerBiToolRegistry: 真实清台损失查询 -> 彻底根除硬编码损失")
    void testWaiterPerformanceQueriesAbnormalClearLogs() {
        when(dishMapper.selectList(null)).thenReturn(Collections.emptyList());
        when(feedbackMapper.selectList(any())).thenReturn(Collections.emptyList());
        when(recordMapper.selectList(any())).thenReturn(Collections.emptyList());

        // 模拟异常清台日志：Waiter 5 发生 2 笔损失共 250 元
        AbnormalTableClearLog log1 = new AbnormalTableClearLog();
        log1.setWaiterId(5L);
        log1.setUnpaidAmount(new BigDecimal("150.00"));
        AbnormalTableClearLog log2 = new AbnormalTableClearLog();
        log2.setWaiterId(5L);
        log2.setUnpaidAmount(new BigDecimal("100.00"));
        when(tableService.listAbnormalClearLogs(any(), any(), any())).thenReturn(List.of(log1, log2));

        User waiter5 = new User();
        waiter5.setId(5L);
        waiter5.setUsername("waiter5");
        waiter5.setRealName("李四");
        when(userMapper.selectById(5L)).thenReturn(waiter5);

        WaiterPerformanceVO result = toolRegistry.queryWaiterPerformance(1L, null, null, 5L);

        assertThat(result).isNotNull();
        assertThat(result.getItems()).hasSize(1);
        WaiterPerformanceItemVO item = result.getItems().get(0);
        assertThat(item.getWaiterId()).isEqualTo(5L);
        assertThat(item.getAbnormalLossCount()).isEqualTo(2L);
        assertThat(item.getAbnormalLossAmount()).isEqualByComparingTo(new BigDecimal("250.00"));
    }

    @Test
    @DisplayName("M1 OwnerBiToolRegistry: 翻台率统计 -> 彻底根除 mockFactors 与假兜底 28 会话")
    void testTableTurnoverRealSessionGrouping() {
        when(storeTableMapper.selectCount(any())).thenReturn(10L);

        // 零就餐会话时，真实反映 0 批次，严禁伪造成 28
        when(diningSessionMapper.selectList(any())).thenReturn(Collections.emptyList());
        TableTurnoverVO zeroResult = toolRegistry.queryTableTurnoverRate(1L, null, null);
        assertThat(zeroResult.getTotalSessions()).isEqualTo(0);
        assertThat(zeroResult.getTurnoverRate()).isEqualTo(0.0);

        // 有会话时按日期真实聚合，无 mockFactors 系数
        DiningSession s1 = new DiningSession();
        s1.setCreateTime(LocalDateTime.now());
        DiningSession s2 = new DiningSession();
        s2.setCreateTime(LocalDateTime.now());
        when(diningSessionMapper.selectList(any())).thenReturn(List.of(s1, s2));

        TableTurnoverVO realResult = toolRegistry.queryTableTurnoverRate(1L, null, null);
        assertThat(realResult.getTotalSessions()).isEqualTo(2);
        assertThat(realResult.getTurnoverRate()).isEqualTo(0.2);
        assertThat(realResult.getDailyTrend()).hasSize(7);
        // 今天的 sessionCount 必须严格等于 2，其余 6 天为 0
        Map<String, Object> todayTrend = realResult.getDailyTrend().get(6);
        assertThat(todayTrend.get("sessionCount")).isEqualTo(2);
        assertThat(todayTrend.get("turnoverRate")).isEqualTo(0.2);
    }

    // =========================================================================
    // 5. OwnerBiToolRegistry 4 个新增语义工具调用测试
    // =========================================================================
    @Test
    @DisplayName("M1 OwnerBiToolRegistry: Tool 8 ~ Tool 11 语义工具闭环测试")
    void testFourNewSemanticTools() {
        // Tool 8: queryIngredientServings
        IngredientConsumptionVO mockConsumption = IngredientConsumptionVO.builder()
                .ingredientKey("pork")
                .ingredientDisplayName("猪肉")
                .totalServings(6L)
                .orderLineCount(3L)
                .sessionCount(3L)
                .estimatedDiners(9L)
                .hasEnoughData(true)
                .build();
        when(dataAnalyticsMapper.queryIngredientConsumption(eq("pork"), any(), any(), any()))
                .thenReturn(mockConsumption);

        IngredientConsumptionVO consumptionResult = toolRegistry.queryIngredientServings(1L, "pork", null, null);
        assertThat(consumptionResult.getTotalServings()).isEqualTo(6L);
        assertThat(consumptionResult.getEstimatedDiners()).isEqualTo(9L);

        // Tool 9: queryAllIngredientsRanking
        IngredientServingsVO rank1 = IngredientServingsVO.builder()
                .ingredientKey("chicken").ingredientDisplayName("鸡肉").totalServings(10L).build();
        IngredientServingsVO rank2 = IngredientServingsVO.builder()
                .ingredientKey("pork").ingredientDisplayName("猪肉").totalServings(6L).build();
        when(dataAnalyticsMapper.queryAllIngredientServings(any(), any()))
                .thenReturn(List.of(rank1, rank2));

        IngredientRankingVO rankingResult = toolRegistry.queryAllIngredientsRanking(1L, null, null);
        assertThat(rankingResult.getRankings()).hasSize(2);
        assertThat(rankingResult.getTotalServingsAll()).isEqualTo(16L);
        assertThat(rankingResult.getHasEnoughData()).isTrue();

        // Tool 10: queryDiningHeadcountStats
        DiningHeadcountStatsVO mockHeadcount = DiningHeadcountStatsVO.builder()
                .totalHeadcount(16L)
                .validDaysCount(3)
                .averageHeadcountPerDay(5.33)
                .formulaDescription("平均就餐人数 = 16人 / 3天 = 5.33 人/天")
                .hasEnoughData(true)
                .build();
        when(dataAnalyticsMapper.queryHeadcountStats(any(), any())).thenReturn(mockHeadcount);

        DiningHeadcountStatsVO headcountResult = toolRegistry.queryDiningHeadcountStats(1L, null, null);
        assertThat(headcountResult.getAverageHeadcountPerDay()).isEqualTo(5.33);
        assertThat(headcountResult.getValidDaysCount()).isEqualTo(3);

        // Tool 11: queryCustomerProfilesSummary
        CustomerProfilesSummaryVO mockProfile = CustomerProfilesSummaryVO.builder()
                .totalProfiles(14)
                .dietLifestyleDistribution(Map.of("减脂", 4L, "清淡", 6L))
                .hasEnoughData(true)
                .build();
        when(dataAnalyticsMapper.queryCustomerProfiles()).thenReturn(mockProfile);

        CustomerProfilesSummaryVO profileResult = toolRegistry.queryCustomerProfilesSummary(1L);
        assertThat(profileResult.getTotalProfiles()).isEqualTo(14);
        assertThat(profileResult.getDietLifestyleDistribution()).containsEntry("减脂", 4L);
    }

    // =========================================================================
    // 6. DataQueryAgent 端到端全链路执行测试
    // =========================================================================
    @Test
    @DisplayName("M1 DataQueryAgent: 端到端意图识别与工具执行测试")
    void testDataQueryAgentEndToEndExecution() {
        IngredientConsumptionVO mockConsumption = IngredientConsumptionVO.builder()
                .ingredientKey("pork")
                .ingredientDisplayName("猪肉")
                .totalServings(34L)
                .orderLineCount(31L)
                .sessionCount(28L)
                .estimatedDiners(28L)
                .hasEnoughData(true)
                .build();
        when(dataAnalyticsMapper.queryIngredientConsumption(eq("pork"), any(), any(), any()))
                .thenReturn(mockConsumption);

        DataQueryResultVO result = dataQueryAgent.executeQuery(1L, "最近30天有几个人吃了猪肉？");

        assertThat(result).isNotNull();
        assertThat(result.getIntent()).isEqualTo(DataQueryIntent.INGREDIENT_QUERY);
        assertThat(result.getDateRange().getType()).isEqualTo(DateRangeType.LAST_30_DAYS);
        assertThat(result.getTargetEntity()).isEqualTo("pork");
        assertThat(result.getRecordCount()).isEqualTo(31);
        assertThat(result.getHasEnoughData()).isTrue();
        assertThat(result.getRawDataset()).isInstanceOf(IngredientConsumptionVO.class);
        assertThat(result.getExecutionDurationMs()).isGreaterThan(0L);
    }
}
