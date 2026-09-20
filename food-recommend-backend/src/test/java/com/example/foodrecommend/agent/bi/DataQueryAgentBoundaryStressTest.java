package com.example.foodrecommend.agent.bi;

import com.example.foodrecommend.agent.bi.model.*;
import com.example.foodrecommend.dto.copilot.StoreRevenueSummaryVO;
import com.example.foodrecommend.dto.copilot.TableTurnoverVO;
import com.example.foodrecommend.model.bi.*;
import com.example.foodrecommend.service.OwnerBiToolRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * Challenger 1 对抗性实证测试套件：针对 DataQueryAgent 与 ToolRegistry 的边界条件、
 * 畸形日期、非法食材、中英混合大小写与空值崩溃防卫能力进行全维度压力测试。
 */
@ExtendWith(MockitoExtension.class)
public class DataQueryAgentBoundaryStressTest {

    @Mock
    private OwnerBiToolRegistry toolRegistry;

    private DataQueryAgent agent;

    @BeforeEach
    void setUp() {
        agent = new DataQueryAgent(toolRegistry);
    }

    // =========================================================================
    // 1. 空值、Null 与极端空格边界测试
    // =========================================================================
    @Test
    @DisplayName("Stress 1: 测试 null、空字符串、全空格提问下的健壮性与防崩溃")
    void testNullAndWhitespaceHandling() {
        // 1. null query
        DataQueryResultVO rNull = agent.executeQuery(1L, null);
        assertThat(rNull).isNotNull();
        assertThat(rNull.getIntent()).isEqualTo(DataQueryIntent.UNKNOWN);
        assertThat(rNull.getHasEnoughData()).isFalse();
        assertThat(rNull.getRecordCount()).isEqualTo(0);
        assertThat(rNull.getExecutionDurationMs()).isGreaterThan(0L);

        // 2. empty query
        DataQueryResultVO rEmpty = agent.executeQuery(1L, "");
        assertThat(rEmpty).isNotNull();
        assertThat(rEmpty.getIntent()).isEqualTo(DataQueryIntent.UNKNOWN);
        assertThat(rEmpty.getHasEnoughData()).isFalse();

        // 3. all whitespace
        DataQueryResultVO rSpaces = agent.executeQuery(1L, "    \t \n   ");
        assertThat(rSpaces).isNotNull();
        assertThat(rSpaces.getIntent()).isEqualTo(DataQueryIntent.UNKNOWN);
        assertThat(rSpaces.getHasEnoughData()).isFalse();

        // 4. storeId 为 null 或非法负数时，当 toolRegistry 正常返回对象时能够稳健处理
        StoreRevenueSummaryVO mockRev = StoreRevenueSummaryVO.builder()
                .grossSales(java.math.BigDecimal.ZERO)
                .actualPaidRevenue(java.math.BigDecimal.ZERO)
                .waiterBreakdown(Collections.emptyList())
                .build();
        when(toolRegistry.queryStoreRevenueSummary(eq(1L), any(), any())).thenReturn(mockRev);

        DataQueryResultVO rNegativeStore = agent.executeQuery(-999L, "查询今天的营业额");
        assertThat(rNegativeStore).isNotNull();
        assertThat(rNegativeStore.getIntent()).isEqualTo(DataQueryIntent.REVENUE_QUERY);
    }

    // =========================================================================
    // 2. 日期解析边界条件：单日、倒序、未来日期、全部历史
    // =========================================================================
    @Test
    @DisplayName("Stress 2: 测试合法边界日期（单日、倒序、未来年份、全历史）的解析一致性")
    void testDateRangeBoundaries() {
        // 1. 单日日期
        ParsedDateRange rSingle = agent.parseDynamicDateRange("查询 2026-09-18 的翻台率");
        assertThat(rSingle.getType()).isEqualTo(DateRangeType.CUSTOM);
        assertThat(rSingle.getStartDateStr()).isEqualTo("2026-09-18");
        assertThat(rSingle.getEndDateStr()).isEqualTo("2026-09-18");

        // 2. 倒序日期（如 2026-09-20 至 2026-09-10），系统应具备自动升序排序容错
        ParsedDateRange rReversed = agent.parseDynamicDateRange("查询 2026-09-20 至 2026-09-10 期间的客流");
        assertThat(rReversed.getType()).isEqualTo(DateRangeType.CUSTOM);
        assertThat(rReversed.getStartDateStr()).isEqualTo("2026-09-10");
        assertThat(rReversed.getEndDateStr()).isEqualTo("2026-09-20");

        // 3. 未来遥远日期（2099年）
        ParsedDateRange rFuture = agent.parseDynamicDateRange("查询 2099-01-01 至 2099-01-05 猪肉消耗");
        assertThat(rFuture.getType()).isEqualTo(DateRangeType.CUSTOM);
        assertThat(rFuture.getStartDateStr()).isEqualTo("2099-01-01");
        assertThat(rFuture.getEndDateStr()).isEqualTo("2099-01-05");

        // 4. 无日期词提问，默认 ALL_TIME
        ParsedDateRange rAllTime = agent.parseDynamicDateRange("有几个人吃了猪肉");
        assertThat(rAllTime.getType()).isEqualTo(DateRangeType.ALL_TIME);
        assertThat(rAllTime.getStartDateStr()).isNull();
        assertThat(rAllTime.getEndDateStr()).isNull();
    }

    // =========================================================================
    // 3. 畸形日期导致 DateTimeParseException 崩溃的实证复现 (Critical Finding)
    // =========================================================================
    @Test
    @DisplayName("Stress 3 (Vulnerability): 实证复现畸形日期导致的 DateTimeParseException 崩溃")
    void testMalformedDateParseExceptionVulnerability() {
        // 畸形日期：月份 99，正则 \\d{4}-\\d{2}-\\d{2} 能匹配，但 LocalDate.parse 会直接抛异常并打崩接口
        assertThatThrownBy(() -> agent.parseDynamicDateRange("查询 2026-99-99 的猪肉消耗"))
                .isInstanceOf(DateTimeParseException.class)
                .hasMessageContaining("99");

        // 畸形日期：平年 2 月 30 日
        assertThatThrownBy(() -> agent.parseDynamicDateRange("查询 2026-02-30 至 2026-02-31 的就餐人数"))
                .isInstanceOf(DateTimeParseException.class)
                .hasMessageMatching("(?i).*february 30.*");

        // 畸形日期：月份 13
        assertThatThrownBy(() -> agent.parseDynamicDateRange("2026-13-40 营收是多少"))
                .isInstanceOf(DateTimeParseException.class);
    }

    // =========================================================================
    // 4. 中英大小写混合与非标准意图识别压力测试
    // =========================================================================
    @Test
    @DisplayName("Stress 4: 测试中英文大小写混合与特殊食材意图识别")
    void testMixedCasingAndUnusualIngredientQueries() {
        // 1. 中文大写或混合："PORK 消耗多少"
        // 现行实现：recognizeIntent 要求 containsAny(q, "肉", "菜", "份", "人")
        // 若用户只提 "PORK 消耗多少"，无 "肉", "菜", "份", "人"，将退化为 UNKNOWN
        DataQueryIntent intentPorkOnly = agent.recognizeIntent("Pork 消耗多少");
        // 记录实际表现：当前代码因为缺乏英文食材词典，返回 UNKNOWN
        assertThat(intentPorkOnly).isEqualTo(DataQueryIntent.UNKNOWN);

        // 2. 若带有 "份"："Pork 消耗了多少份"
        DataQueryIntent intentPorkWithServing = agent.recognizeIntent("Pork 消耗了多少份");
        assertThat(intentPorkWithServing).isEqualTo(DataQueryIntent.INGREDIENT_QUERY);

        // 但提取实体时，由于 extractEntity 只匹配中文与 candidateKeywords，导致无法提取 "pork"
        var entity = agent.extractEntity("Pork 消耗了多少份", DataQueryIntent.INGREDIENT_QUERY);
        // 实际输出为 GENERAL，无法精准映射到 canonicalKey "pork"
        assertThat(entity.canonicalKey()).isEqualTo("GENERAL");

        // 3. 特殊食材：松茸 (Case 8 验收案例)
        DataQueryIntent intentMatsutake = agent.recognizeIntent("最近有几个人吃了松茸？松茸消耗多少？");
        assertThat(intentMatsutake).isEqualTo(DataQueryIntent.INGREDIENT_QUERY);
        var entityMatsutake = agent.extractEntity("最近有几个人吃了松茸？松茸消耗多少？", DataQueryIntent.INGREDIENT_QUERY);
        assertThat(entityMatsutake.canonicalKey()).isEqualTo("松茸");
        assertThat(entityMatsutake.displayName()).isEqualTo("松茸");

        // 4. 特殊食材：燕窝
        var entityBirdNest = agent.extractEntity("燕窝总共吃了多少份", DataQueryIntent.INGREDIENT_QUERY);
        assertThat(entityBirdNest.canonicalKey()).isEqualTo("燕窝");

        // 5. 纯无关与火星问题
        DataQueryIntent intentAlien = agent.recognizeIntent("明天下不下雨？");
        assertThat(intentAlien).isEqualTo(DataQueryIntent.UNKNOWN);
    }

    // =========================================================================
    // 5. Case 8 数据缺失红线防卫实证测试 (Anti-Hallucination)
    // =========================================================================
    @Test
    @DisplayName("Stress 5: 测试查询不存在食材（松茸）时，严格遵循 Case 8 红线，严禁胡编乱造与兜底大盘")
    void testNonExistentIngredientAntiHallucination() {
        // 模拟 toolRegistry 返回 0 条真实数据的空对象
        IngredientConsumptionVO emptyMatsutake = IngredientConsumptionVO.builder()
                .ingredientKey("松茸")
                .ingredientDisplayName("松茸")
                .totalServings(0L)
                .orderLineCount(0L)
                .sessionCount(0L)
                .estimatedDiners(0L)
                .hasEnoughData(false)
                .semanticNote("当前系统中没有足够的真实数据支持该结论。")
                .build();

        when(toolRegistry.queryIngredientServings(eq(1L), eq("松茸"), any(), any()))
                .thenReturn(emptyMatsutake);

        DataQueryResultVO result = agent.executeQuery(1L, "最近有几个人吃了松茸？");

        assertThat(result).isNotNull();
        assertThat(result.getIntent()).isEqualTo(DataQueryIntent.INGREDIENT_QUERY);
        assertThat(result.getTargetEntity()).isEqualTo("松茸");
        assertThat(result.getRecordCount()).isEqualTo(0);
        assertThat(result.getHasEnoughData()).isFalse();

        IngredientConsumptionVO dataset = (IngredientConsumptionVO) result.getRawDataset();
        assertThat(dataset.getTotalServings()).isEqualTo(0L);
        assertThat(dataset.getHasEnoughData()).isFalse();
        assertThat(dataset.getSemanticNote()).isEqualTo("当前系统中没有足够的真实数据支持该结论。");
    }

    // =========================================================================
    // 6. 全食材排行榜 0 记录时的 hasEnoughData 校验
    // =========================================================================
    @Test
    @DisplayName("Stress 6: 测试未来时间区间全食材排行榜无数据时的表现")
    void testAllIngredientsRankingZeroData() {
        IngredientRankingVO emptyRanking = IngredientRankingVO.builder()
                .rankings(Collections.emptyList())
                .totalServingsAll(0L)
                .hasEnoughData(false)
                .semanticNote("核心食材关联菜品累计出餐排行榜（按出餐份数降序排列）")
                .build();

        when(toolRegistry.queryAllIngredientsRanking(eq(1L), any(), any()))
                .thenReturn(emptyRanking);

        DataQueryResultVO result = agent.executeQuery(1L, "查询 2099-01-01 至 2099-01-02 哪种食材消耗最多");

        assertThat(result.getIntent()).isEqualTo(DataQueryIntent.INGREDIENT_QUERY);
        assertThat(result.getTargetEntity()).isEqualTo("ALL_RANKING");
        assertThat(result.getRecordCount()).isEqualTo(0);
        assertThat(result.getHasEnoughData()).isFalse();
    }

    // =========================================================================
    // 7. 工具返回 Null 时的空指针崩溃脆弱性实证测试 (Critical Finding)
    // =========================================================================
    @Test
    @DisplayName("Stress 7 (Vulnerability): 实证复现底层 Tool 返回 null 时 DataQueryAgent 抛出 NPE 崩溃")
    void testNullToolRegistryResultThrowsNPEVulnerability() {
        // 当底层数据组件出现异常或超时返回 null 时：
        when(toolRegistry.queryStoreRevenueSummary(eq(1L), any(), any())).thenReturn(null);

        // executeQuery 未做 rev != null 防御，直接调用 rev.getWaiterBreakdown() 触发 NPE
        assertThatThrownBy(() -> agent.executeQuery(1L, "查看今日全店营业额与销售实收"))
                .isInstanceOf(NullPointerException.class);

        // 翻台率工具返回 null
        when(toolRegistry.queryTableTurnoverRate(eq(1L), any(), any())).thenReturn(null);
        assertThatThrownBy(() -> agent.executeQuery(1L, "帮我调出最近几天的餐桌翻台率走势"))
                .isInstanceOf(NullPointerException.class);

        // 食材出餐工具返回 null
        when(toolRegistry.queryIngredientServings(eq(1L), eq("pork"), any(), any())).thenReturn(null);
        assertThatThrownBy(() -> agent.executeQuery(1L, "猪肉吃了多少份"))
                .isInstanceOf(NullPointerException.class);
    }
}
