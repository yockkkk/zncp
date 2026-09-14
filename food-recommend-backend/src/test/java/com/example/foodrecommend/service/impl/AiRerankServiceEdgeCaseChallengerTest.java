package com.example.foodrecommend.service.impl;

import com.example.foodrecommend.config.AiModelConfig;
import com.example.foodrecommend.dto.DishScriptDTO;
import com.example.foodrecommend.dto.RecommendDishDTO;
import com.example.foodrecommend.dto.RerankResultDTO;
import com.example.foodrecommend.dto.UserProfileDTO;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.mapper.DishMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Challenger Adversarial Edge Case Test Suite for Milestone 1 (R1).
 * Verifies rule-based fallback and rerank under boundary and pathological conditions:
 * - Empty candidate list, null candidate list, null profile
 * - People count boundary values: 0, 1, 2, 4, 10, null
 * - Candidate dishes with null sales, null grossMargin, null price, null stock, or all stock=0
 * - Invariant: buildRuleBasedFallback and rank never throw an exception and always return valid DTO
 */
class AiRerankServiceEdgeCaseChallengerTest {

    private DishMapper mockDishMapper;
    private OkHttpClient mockHttpClient;
    private AiRerankServiceImpl serviceWithDb;
    private AiRerankServiceImpl serviceNoDb;
    private RecommendationRankingServiceImpl rankingService;

    @BeforeEach
    void setUp() {
        mockDishMapper = mock(DishMapper.class);
        mockHttpClient = mock(OkHttpClient.class);

        AiModelConfig config = new AiModelConfig();
        AiModelConfig.ModelProperties rerank = new AiModelConfig.ModelProperties();
        rerank.setApiKey(""); // Blank key forces fallback
        config.setRerank(rerank);

        serviceWithDb = new AiRerankServiceImpl(config, null, new ObjectMapper(), mockHttpClient, mockDishMapper);
        serviceNoDb = new AiRerankServiceImpl(config, null, new ObjectMapper(), mockHttpClient, null);
        rankingService = new RecommendationRankingServiceImpl(serviceWithDb);
    }

    private Dish createDish(Long id, String name, Integer sales, Double margin, BigDecimal price, Integer stock, Integer status) {
        Dish dish = new Dish();
        dish.setId(id);
        dish.setName(name);
        dish.setSales(sales);
        dish.setGrossMargin(margin != null ? BigDecimal.valueOf(margin) : null);
        dish.setPrice(price);
        dish.setStock(stock);
        dish.setStatus(status);
        dish.setCalories(400);
        dish.setProtein(BigDecimal.valueOf(20.0));
        return dish;
    }

    private List<Dish> createNormalCandidates(int count) {
        List<Dish> list = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            list.add(createDish((long) i, "菜品" + i, 100 + i * 10, 0.60 + (i * 0.02), BigDecimal.valueOf(30 + i), 50, 1));
        }
        return list;
    }

    // =========================================================================
    // 1. Empty & Null Candidate Lists
    // =========================================================================

    @Test
    @DisplayName("Empty candidate list with null dishMapper returns safe empty DTO without exception")
    void fallback_emptyCandidates_noDb_returnsValidDto() {
        assertThatNoException().isThrownBy(() -> {
            RerankResultDTO result = serviceNoDb.buildRuleBasedFallback(Collections.emptyList(), new UserProfileDTO());
            assertThat(result).isNotNull();
            assertThat(result.getSummary()).isNotBlank();
            assertThat(result.getOpeningScript()).isNotBlank();
            assertThat(result.getRecommendations()).isEmpty();
            assertThat(result.getDishScripts()).isEmpty();
        });
    }

    @Test
    @DisplayName("Null candidate list with null dishMapper returns safe empty DTO without exception")
    void fallback_nullCandidates_noDb_returnsValidDto() {
        assertThatNoException().isThrownBy(() -> {
            RerankResultDTO result = serviceNoDb.buildRuleBasedFallback(null, new UserProfileDTO());
            assertThat(result).isNotNull();
            assertThat(result.getSummary()).isNotBlank();
            assertThat(result.getOpeningScript()).isNotBlank();
            assertThat(result.getRecommendations()).isEmpty();
            assertThat(result.getDishScripts()).isEmpty();
        });
    }

    @Test
    @DisplayName("Empty candidate list with dishMapper loads hot dishes from DB")
    void fallback_emptyCandidates_withDb_loadsHotDishes() {
        Dish dbDish = createDish(99L, "热销红烧肉", 500, 0.70, BigDecimal.valueOf(68), 30, 1);
        when(mockDishMapper.selectList(any())).thenReturn(List.of(dbDish));

        RerankResultDTO result = serviceWithDb.buildRuleBasedFallback(Collections.emptyList(), new UserProfileDTO());
        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(1);
        assertThat(result.getRecommendations().get(0).getDishId()).isEqualTo(99L);
        assertThat(result.getRecommendations().get(0).getName()).isEqualTo("热销红烧肉");
    }

    @Test
    @DisplayName("Null candidate list with dishMapper loads hot dishes from DB")
    void fallback_nullCandidates_withDb_loadsHotDishes() {
        Dish dbDish = createDish(99L, "热销红烧肉", 500, 0.70, BigDecimal.valueOf(68), 30, 1);
        when(mockDishMapper.selectList(any())).thenReturn(List.of(dbDish));

        RerankResultDTO result = serviceWithDb.buildRuleBasedFallback(null, new UserProfileDTO());
        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(1);
        assertThat(result.getRecommendations().get(0).getDishId()).isEqualTo(99L);
    }

    @Test
    @DisplayName("Candidate list with null element does not throw NPE")
    void fallback_candidatesContainingNullElement_doesNotThrowNpe() {
        List<Dish> candidatesWithNull = new ArrayList<>();
        candidatesWithNull.add(null);
        candidatesWithNull.add(createDish(1L, "菜品1", 100, 0.65, BigDecimal.valueOf(50), 10, 1));

        assertThatNoException().isThrownBy(() -> {
            RerankResultDTO result = serviceNoDb.buildRuleBasedFallback(candidatesWithNull, new UserProfileDTO());
            assertThat(result).isNotNull();
            assertThat(result.getRecommendations()).hasSize(1);
            assertThat(result.getRecommendations().get(0).getDishId()).isEqualTo(1L);
        });
    }

    // =========================================================================
    // 2. UserProfile & People Count Boundaries
    // =========================================================================

    @Test
    @DisplayName("Null UserProfileDTO falls back to default topN = 4")
    void fallback_nullProfile_defaultsToTop4() {
        List<Dish> candidates = createNormalCandidates(8);
        RerankResultDTO result = serviceNoDb.buildRuleBasedFallback(candidates, null);

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(4);
    }

    @ParameterizedTest
    @NullSource
    @DisplayName("UserProfile with null peopleCount falls back to topN = 4")
    void fallback_nullPeopleCount_defaultsToTop4(Integer peopleCount) {
        UserProfileDTO profile = new UserProfileDTO();
        profile.setPeopleCount(peopleCount);

        List<Dish> candidates = createNormalCandidates(8);
        RerankResultDTO result = serviceNoDb.buildRuleBasedFallback(candidates, profile);

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(4);
    }

    @Test
    @DisplayName("People count = 0 falls back to 2 dishes")
    void fallback_peopleCount0_yields2Dishes() {
        UserProfileDTO profile = new UserProfileDTO();
        profile.setPeopleCount(0);

        List<Dish> candidates = createNormalCandidates(8);
        RerankResultDTO result = serviceNoDb.buildRuleBasedFallback(candidates, profile);

        assertThat(result.getRecommendations()).hasSize(2);
    }

    @Test
    @DisplayName("People count = 1 yields 2 dishes")
    void fallback_peopleCount1_yields2Dishes() {
        UserProfileDTO profile = new UserProfileDTO();
        profile.setPeopleCount(1);

        List<Dish> candidates = createNormalCandidates(8);
        RerankResultDTO result = serviceNoDb.buildRuleBasedFallback(candidates, profile);

        assertThat(result.getRecommendations()).hasSize(2);
    }

    @Test
    @DisplayName("People count = 2 yields 3 dishes")
    void fallback_peopleCount2_yields3Dishes() {
        UserProfileDTO profile = new UserProfileDTO();
        profile.setPeopleCount(2);

        List<Dish> candidates = createNormalCandidates(8);
        RerankResultDTO result = serviceNoDb.buildRuleBasedFallback(candidates, profile);

        assertThat(result.getRecommendations()).hasSize(3);
    }

    @Test
    @DisplayName("People count = 4 yields 4 dishes")
    void fallback_peopleCount4_yields4Dishes() {
        UserProfileDTO profile = new UserProfileDTO();
        profile.setPeopleCount(4);

        List<Dish> candidates = createNormalCandidates(8);
        RerankResultDTO result = serviceNoDb.buildRuleBasedFallback(candidates, profile);

        assertThat(result.getRecommendations()).hasSize(4);
    }

    @Test
    @DisplayName("People count = 10 caps at 6 dishes")
    void fallback_peopleCount10_capsAt6Dishes() {
        UserProfileDTO profile = new UserProfileDTO();
        profile.setPeopleCount(10);

        List<Dish> candidates = createNormalCandidates(8);
        RerankResultDTO result = serviceNoDb.buildRuleBasedFallback(candidates, profile);

        assertThat(result.getRecommendations()).hasSize(6);
    }

    // =========================================================================
    // 3. Null Attributes in Candidate Dishes
    // =========================================================================

    @Test
    @DisplayName("Candidate dishes with null sales sort properly without NPE")
    void fallback_nullSales_sortsProperlyWithoutNpe() {
        Dish d1 = createDish(1L, "菜品无销量", null, 0.70, BigDecimal.valueOf(50), 10, 1);
        Dish d2 = createDish(2L, "菜品高销量", 300, 0.70, BigDecimal.valueOf(50), 10, 1);
        Dish d3 = createDish(3L, "菜品零销量", 0, 0.70, BigDecimal.valueOf(50), 10, 1);

        RerankResultDTO result = serviceNoDb.buildRuleBasedFallback(List.of(d1, d2, d3), new UserProfileDTO());

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(3);
        // d2 (300) first
        assertThat(result.getRecommendations().get(0).getDishId()).isEqualTo(2L);
    }

    @Test
    @DisplayName("Candidate dishes with null grossMargin sort with default margin (0.60)")
    void fallback_nullGrossMargin_sortsWithDefaultMargin() {
        // Both have sales=100. d1 has margin=0.75, d2 has null margin (defaults to 0.60), d3 has margin=0.50
        Dish d1 = createDish(1L, "毛利高", 100, 0.75, BigDecimal.valueOf(50), 10, 1);
        Dish d2 = createDish(2L, "毛利空", 100, null, BigDecimal.valueOf(50), 10, 1);
        Dish d3 = createDish(3L, "毛利低", 100, 0.50, BigDecimal.valueOf(50), 10, 1);

        RerankResultDTO result = serviceNoDb.buildRuleBasedFallback(List.of(d1, d2, d3), new UserProfileDTO());

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(3);
        assertThat(result.getRecommendations().get(0).getDishId()).isEqualTo(1L); // 0.75
        assertThat(result.getRecommendations().get(1).getDishId()).isEqualTo(2L); // default 0.60
        assertThat(result.getRecommendations().get(2).getDishId()).isEqualTo(3L); // 0.50
    }

    @Test
    @DisplayName("Candidate dishes with null price populate DTO without NPE")
    void fallback_nullPrice_populatesDto() {
        Dish d1 = createDish(1L, "菜品价格为空", 200, 0.65, null, 10, 1);

        RerankResultDTO result = serviceNoDb.buildRuleBasedFallback(List.of(d1), new UserProfileDTO());

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(1);
        assertThat(result.getRecommendations().get(0).getPrice()).isNull();
    }

    @Test
    @DisplayName("Candidate dishes with null stock are treated as available")
    void fallback_nullStock_treatedAsAvailable() {
        Dish d1 = createDish(1L, "库存为空菜品", 150, 0.65, BigDecimal.valueOf(40), null, 1);

        RerankResultDTO result = serviceNoDb.buildRuleBasedFallback(List.of(d1), new UserProfileDTO());

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(1);
        assertThat(result.getRecommendations().get(0).getDishId()).isEqualTo(1L);
    }

    @Test
    @DisplayName("All candidate dishes out of stock (stock = 0) fallback to returning them rather than empty")
    void fallback_allDishesOutOfStock_fallsBackToRecommendingThem() {
        Dish d1 = createDish(1L, "已售罄招牌A", 300, 0.80, BigDecimal.valueOf(88), 0, 1);
        Dish d2 = createDish(2L, "已售罄招牌B", 200, 0.70, BigDecimal.valueOf(68), 0, 1);

        RerankResultDTO result = serviceNoDb.buildRuleBasedFallback(List.of(d1, d2), new UserProfileDTO());

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(2);
        assertThat(result.getRecommendations().get(0).getDishId()).isEqualTo(1L); // Sorted by sales 300 > 200
        assertThat(result.getRecommendations().get(1).getDishId()).isEqualTo(2L);
    }

    @Test
    @DisplayName("Pathological dish: all fields null except id does not throw exception")
    void fallback_pathologicalAllNullFields_handledSafely() {
        Dish d = new Dish();
        d.setId(999L);

        assertThatNoException().isThrownBy(() -> {
            RerankResultDTO result = serviceNoDb.buildRuleBasedFallback(List.of(d), null);
            assertThat(result).isNotNull();
            assertThat(result.getRecommendations()).hasSize(1);
            assertThat(result.getRecommendations().get(0).getDishId()).isEqualTo(999L);
            assertThat(result.getDishScripts()).hasSize(1);
        });
    }

    // =========================================================================
    // 4. RecommendationRankingService Integration with Edge Cases
    // =========================================================================

    @Test
    @DisplayName("RecommendationRankingServiceImpl rank handles null candidates and null profile safely")
    void rankingService_handlesNullsSafely() {
        assertThatNoException().isThrownBy(() -> {
            RerankResultDTO res1 = rankingService.rank(null, null);
            assertThat(res1).isNotNull();
            assertThat(res1.getRecommendations()).isNotNull();

            RerankResultDTO res2 = rankingService.rank(new UserProfileDTO(), Collections.emptyList());
            assertThat(res2).isNotNull();
            assertThat(res2.getRecommendations()).isNotNull();
        });
    }
}
