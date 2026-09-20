package com.example.foodrecommend.mapper;

import com.example.foodrecommend.dto.copilot.TableTurnoverVO;
import com.example.foodrecommend.dto.copilot.WaiterPerformanceItemVO;
import com.example.foodrecommend.dto.copilot.WaiterPerformanceVO;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.entity.RecommendationFeedback;
import com.example.foodrecommend.entity.RecommendationRecord;
import com.example.foodrecommend.model.bi.*;
import com.example.foodrecommend.service.OwnerBiToolRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.jdbc.Sql;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Challenger 2 针对 DataAnalyticsMapper 与 OwnerBiToolRegistry 的实证对抗测试套件
 * 严格运行在真实 H2 内存库 (MySQL 兼容模式) 上，严禁任何 Mockito 桩模拟。
 */
@SpringBootTest
@Sql("classpath:db/schema.sql")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:challenger_m1_test;MODE=MySQL;DATABASE_TO_UPPER=false;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.sql.init.mode=never",
        "privacy.crypto.secret=it-privacy-secret-at-least-32-bytes",
        "customer.rate-limit.daily-ai-limit=50",
        "jwt.secret=test-secret-for-jwt-provider-at-least-32-bytes",
        "jwt.expiration=86400000"
})
public class DataAnalyticsMapperH2AdversarialTest {

    @Autowired
    private DataAnalyticsMapper dataAnalyticsMapper;

    @Autowired
    private DishMapper dishMapper;

    @Autowired
    private RecommendationRecordMapper recordMapper;

    @Autowired
    private RecommendationFeedbackMapper feedbackMapper;

    @Autowired
    private DiningSessionMapper diningSessionMapper;

    @Autowired
    private AbnormalTableClearLogMapper abnormalTableClearLogMapper;

    @Autowired
    private OwnerBiToolRegistry toolRegistry;

    @Test
    @DisplayName("Adversarial SQL 1: 测试 FIND_IN_SET 与 queryDishConsumptionDetails 在真实 H2 下的双向兼容性")
    void testQueryDishConsumptionDetailsRealH2() {
        // 插入测试菜品
        Dish dish = new Dish();
        dish.setName("农家小炒肉");
        dish.setCategory("热菜");
        dish.setPrice(new BigDecimal("38.00"));
        dish.setIngredients("pork,pepper");
        dishMapper.insert(dish);

        // 插入推荐记录与采纳反馈
        RecommendationRecord rec = new RecommendationRecord();
        rec.setStoreId(1L);
        rec.setSessionId("SESSION_CHALLENGE_1");
        recordMapper.insert(rec);

        RecommendationFeedback fb = new RecommendationFeedback();
        fb.setRecordId(rec.getId());
        fb.setAdoptedDishId(dish.getId());
        fb.setQuantity(3);
        fb.setStatus("CONFIRMED");
        fb.setCreateTime(LocalDateTime.now());
        feedbackMapper.insert(fb);

        // 执行 SQL
        List<DishConsumptionDetailVO> details = dataAnalyticsMapper.queryDishConsumptionDetails("pork", "小炒肉", null, null);

        assertThat(details).isNotNull();
        assertThat(details).isNotEmpty();
        DishConsumptionDetailVO item = details.get(0);
        assertThat(item.getDishId()).isEqualTo(dish.getId());
        assertThat(item.getDishName()).isEqualTo("农家小炒肉");
        assertThat(item.getServings()).isEqualTo(3L);
        assertThat(item.getTotalAmount()).isEqualByComparingTo(new BigDecimal("114.00"));
    }

    @Test
    @DisplayName("Adversarial SQL 2: 测试 queryIngredientEstimatedDiners 与 DISTINCT 子查询在真实 H2 下执行")
    void testQueryIngredientEstimatedDinersRealH2() {
        // 插入就餐会话
        DiningSession session = new DiningSession();
        session.setStoreId(1L);
        session.setTableId(1L);
        session.setPartySize(4);
        session.setStatus("ACTIVE");
        session.setCreateTime(LocalDateTime.now());
        diningSessionMapper.insert(session);

        Dish dish = new Dish();
        dish.setName("老北京番茄鸡蛋面");
        dish.setCategory("面食");
        dish.setPrice(new BigDecimal("22.00"));
        dish.setIngredients("egg,tomato,flour");
        dishMapper.insert(dish);

        RecommendationRecord rec = new RecommendationRecord();
        rec.setStoreId(1L);
        rec.setSessionId(String.valueOf(session.getId()));
        recordMapper.insert(rec);

        RecommendationFeedback fb = new RecommendationFeedback();
        fb.setRecordId(rec.getId());
        fb.setAdoptedDishId(dish.getId());
        fb.setQuantity(2);
        fb.setStatus("CONFIRMED");
        fb.setCreateTime(LocalDateTime.now());
        feedbackMapper.insert(fb);

        Long diners = dataAnalyticsMapper.queryIngredientEstimatedDiners("tomato", "番茄", null, null);
        assertThat(diners).isEqualTo(4L);
    }

    @Test
    @DisplayName("Adversarial SQL 3: 测试 queryIngredientOrderAndSessionCount 在真实 H2 下执行")
    void testQueryIngredientOrderAndSessionCountRealH2() {
        Map<String, Object> counts = dataAnalyticsMapper.queryIngredientOrderAndSessionCount("beef", "牛肉", null, null);
        assertThat(counts).isNotNull();
    }

    @Test
    @DisplayName("Adversarial SQL 4: 测试 queryDailyDiningTrend 与 queryHeadcountStatsAggregate 在真实 H2 下执行")
    void testQueryDailyDiningTrendAndAggregateRealH2() {
        // 插入会话
        DiningSession s1 = new DiningSession();
        s1.setStoreId(1L);
        s1.setTableId(1L);
        s1.setPartySize(3);
        s1.setStatus("ACTIVE");
        s1.setCreateTime(LocalDateTime.now().minusDays(1));
        diningSessionMapper.insert(s1);

        DiningSession s2 = new DiningSession();
        s2.setStoreId(1L);
        s2.setTableId(2L);
        s2.setPartySize(5);
        s2.setStatus("ACTIVE");
        s2.setCreateTime(LocalDateTime.now());
        diningSessionMapper.insert(s2);

        List<DailyDiningTrendVO> trend = dataAnalyticsMapper.queryDailyDiningTrend(null, null);
        assertThat(trend).isNotNull();
        assertThat(trend).hasSize(2);

        DiningHeadcountStatsVO stats = dataAnalyticsMapper.queryHeadcountStatsAggregate(null, null);
        assertThat(stats).isNotNull();
        assertThat(stats.getTotalHeadcount()).isEqualTo(8L);
        assertThat(stats.getTotalSessions()).isEqualTo(2L);
        assertThat(stats.getValidDaysCount()).isEqualTo(2);
        assertThat(stats.getAverageHeadcountPerDay()).isEqualTo(4.0);
    }

    @Test
    @DisplayName("Adversarial SQL 5: 测试 UNION ALL 聚合 queryAllIngredientServingsRaw 在真实 H2 下执行")
    void testQueryAllIngredientServingsRawRealH2() {
        List<IngredientServingsVO> raw = dataAnalyticsMapper.queryAllIngredientServingsRaw(null, null);
        assertThat(raw).isNotNull();
        assertThat(raw).hasSize(6);
    }

    @Test
    @DisplayName("Adversarial Red Line 1: 会话表完全为空时，翻台率与批次严禁返回 2.8 或 28")
    void testTurnoverRateWhenSessionTableEmpty() {
        // 清空 dining_session
        diningSessionMapper.delete(null);

        TableTurnoverVO result = toolRegistry.queryTableTurnoverRate(1L, null, null);
        assertThat(result).isNotNull();
        assertThat(result.getTotalSessions())
                .as("翻台率统计在空表时 session 数必须严格为 0，严禁假兜底为 28")
                .isEqualTo(0);
        assertThat(result.getTurnoverRate())
                .as("翻台率在空表时必须严格为 0.0，严禁写死 2.8")
                .isEqualTo(0.0);
    }

    @Test
    @DisplayName("Adversarial Red Line 2: 异常清台日志完全为空时，服务员绩效严禁硬编码 117.0 或 60.0 损失")
    void testWaiterPerformanceWhenAbnormalClearLogEmpty() {
        // 清空异常清台日志
        abnormalTableClearLogMapper.delete(null);

        // 查询服务员 2
        WaiterPerformanceVO result2 = toolRegistry.queryWaiterPerformance(1L, null, null, 2L);
        assertThat(result2).isNotNull();
        if (!result2.getItems().isEmpty()) {
            WaiterPerformanceItemVO item2 = result2.getItems().get(0);
            assertThat(item2.getAbnormalLossCount())
                    .as("空日志时异常清台次数必须为 0，严禁伪造为 1")
                    .isEqualTo(0L);
            assertThat(item2.getAbnormalLossAmount())
                    .as("空日志时异常清台金额必须为 0，严禁硬编码为 117.0")
                    .isEqualByComparingTo(BigDecimal.ZERO);
        }

        // 查询服务员 3
        WaiterPerformanceVO result3 = toolRegistry.queryWaiterPerformance(1L, null, null, 3L);
        assertThat(result3).isNotNull();
        if (!result3.getItems().isEmpty()) {
            WaiterPerformanceItemVO item3 = result3.getItems().get(0);
            assertThat(item3.getAbnormalLossCount())
                    .as("空日志时异常清台次数必须为 0，严禁伪造为 1")
                    .isEqualTo(0L);
            assertThat(item3.getAbnormalLossAmount())
                    .as("空日志时异常清台金额必须为 0，严禁硬编码为 60.0")
                    .isEqualByComparingTo(BigDecimal.ZERO);
        }
    }
}
