package com.example.foodrecommend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.config.AiModelConfig;
import com.example.foodrecommend.dto.copilot.*;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.mapper.*;
import com.example.foodrecommend.security.PrivacyCryptoService;
import com.example.foodrecommend.service.DishEvolutionEngine;
import com.example.foodrecommend.service.OwnerBiToolRegistry;
import com.example.foodrecommend.service.TableService;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
public class OwnerBiServiceGenerativeUiTest {

    @Mock
    private OwnerBiToolRegistry toolRegistry;

    @Mock
    private AiModelConfig aiModelConfig;

    @Mock
    private OkHttpClient httpClient;

    @InjectMocks
    private OwnerBiServiceImpl ownerBiService;

    // Tool registry mocks
    @Mock private StoreTableMapper storeTableMapper;
    @Mock private DiningSessionMapper diningSessionMapper;
    @Mock private RecommendationRecordMapper recordMapper;
    @Mock private RecommendationFeedbackMapper feedbackMapper;
    @Mock private DishMapper dishMapper;
    @Mock private UserMapper userMapper;
    @Mock private DishReviewMapper dishReviewMapper;
    @Mock private DishAnomalyLogMapper dishAnomalyLogMapper;
    @Mock private TableService tableService;
    @Mock private DishEvolutionEngine dishEvolutionEngine;
    @Mock private PrivacyCryptoService privacyCryptoService;

    @Test
    @DisplayName("Milestone 3: 自然语言查询热销菜品柱状图 -> 生成式 ECharts 选项与导出数据集")
    @SuppressWarnings("unchecked")
    void testOwnerBiChatTopDishesGeneratesBarEChartsAndExportData() {
        DishSalesMetricVO item1 = DishSalesMetricVO.builder()
                .dishId(1L)
                .dishName("招牌小炒肉")
                .salesCount(120L)
                .grossAmount(new BigDecimal("3840.00"))
                .category("热炒")
                .salesSharePercent(25.0)
                .build();
        DishSalesMetricVO item2 = DishSalesMetricVO.builder()
                .dishId(2L)
                .dishName("麻婆豆腐")
                .salesCount(95L)
                .grossAmount(new BigDecimal("1900.00"))
                .category("热炒")
                .salesSharePercent(19.8)
                .build();

        TopDishesVO topDishesVO = TopDishesVO.builder()
                .totalTopCount(2)
                .totalTopGrossAmount(new BigDecimal("5740.00"))
                .items(List.of(item1, item2))
                .build();

        when(toolRegistry.queryTopDishesBySales(eq(1L), any(), any(), any(), eq(5)))
                .thenReturn(topDishesVO);

        OwnerCopilotChatRequest request = OwnerCopilotChatRequest.builder()
                .storeId(1L)
                .message("帮我分析一下最近热销爆款菜品的出餐量柱状图")
                .build();

        OwnerCopilotChatResponse response = ownerBiService.chat(request);

        assertThat(response).isNotNull();
        assertThat(response.getThoughtSteps()).isNotEmpty();
        assertThat(response.getGenerativeWidgets()).isNotEmpty();

        GenerativeWidgetVO barWidget = response.getGenerativeWidgets().stream()
                .filter(w -> "BAR_CHART".equals(w.getType()))
                .findFirst()
                .orElse(null);

        assertThat(barWidget).isNotNull();
        assertThat(barWidget.getTitle()).contains("畅销菜品出餐量 TOP 5");
        
        // ECharts Option 结构断言
        Map<String, Object> echartsOption = (Map<String, Object>) barWidget.getEchartsOption();
        assertThat(echartsOption).isNotNull();
        assertThat(echartsOption).containsKeys("tooltip", "xAxis", "yAxis", "series");
        
        Map<String, Object> xAxis = (Map<String, Object>) echartsOption.get("xAxis");
        assertThat(xAxis.get("data")).asList().containsExactly("招牌小炒肉", "麻婆豆腐");

        List<Map<String, Object>> series = (List<Map<String, Object>>) echartsOption.get("series");
        assertThat(series).hasSize(1);
        assertThat(series.get(0).get("type")).isEqualTo("bar");
        assertThat(series.get(0).get("data")).asList().containsExactly(120L, 95L);

        // 数据集导出断言
        Map<String, Object> exportData = (Map<String, Object>) barWidget.getExportData();
        assertThat(exportData).isNotNull();
        assertThat(exportData.get("headers")).asList().contains("菜品名称", "出餐量(份)", "销售额(元)", "品类", "销售占比");
        
        List<List<Object>> rows = (List<List<Object>>) exportData.get("rows");
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0)).contains("招牌小炒肉", 120L);
    }

    @Test
    @DisplayName("Milestone 3: 自然语言查询翻台率趋势折线图 -> 生成式 ECharts 走势图与周转数据集")
    @SuppressWarnings("unchecked")
    void testOwnerBiChatTurnoverTrendGeneratesLineEChartsAndExportData() {
        List<Map<String, Object>> trend = new ArrayList<>();
        trend.add(Map.of("date", "2026-09-14", "turnoverRate", 2.5, "tableCount", 10, "sessionCount", 25));
        trend.add(Map.of("date", "2026-09-15", "turnoverRate", 3.1, "tableCount", 10, "sessionCount", 31));

        TableTurnoverVO turnoverVO = TableTurnoverVO.builder()
                .storeId(1L)
                .totalTables(10)
                .totalSessions(56)
                .turnoverRate(2.8)
                .averageDiningMinutes(52)
                .peakTimeWindow("18:00 - 20:30 (晚市峰值)")
                .dailyTrend(trend)
                .build();

        when(toolRegistry.queryTableTurnoverRate(eq(1L), any(), any()))
                .thenReturn(turnoverVO);

        OwnerCopilotChatRequest request = OwnerCopilotChatRequest.builder()
                .storeId(1L)
                .message("帮我调出最近几天的餐桌翻台率走势折线图，看看客流周转")
                .build();

        OwnerCopilotChatResponse response = ownerBiService.chat(request);

        assertThat(response).isNotNull();
        assertThat(response.getGenerativeWidgets()).isNotEmpty();

        GenerativeWidgetVO lineWidget = response.getGenerativeWidgets().stream()
                .filter(w -> "LINE_CHART".equals(w.getType()))
                .findFirst()
                .orElse(null);

        assertThat(lineWidget).isNotNull();
        assertThat(lineWidget.getTitle()).contains("全店餐桌翻台率走势");

        // ECharts Option 结构断言
        Map<String, Object> echartsOption = (Map<String, Object>) lineWidget.getEchartsOption();
        assertThat(echartsOption).isNotNull();
        assertThat(echartsOption).containsKeys("tooltip", "xAxis", "yAxis", "series");

        Map<String, Object> xAxis = (Map<String, Object>) echartsOption.get("xAxis");
        assertThat(xAxis.get("data")).asList().containsExactly("2026-09-14", "2026-09-15");

        List<Map<String, Object>> series = (List<Map<String, Object>>) echartsOption.get("series");
        assertThat(series).hasSize(1);
        assertThat(series.get(0).get("type")).isEqualTo("line");
        assertThat(series.get(0).get("smooth")).isEqualTo(true);

        // 数据集导出断言
        Map<String, Object> exportData = (Map<String, Object>) lineWidget.getExportData();
        assertThat(exportData).isNotNull();
        assertThat(exportData.get("headers")).asList().contains("日期", "翻台率(次/天)", "餐桌总数", "接待客流批次");
    }

    @Test
    @DisplayName("Milestone 3: 越界或无关咨询 (买飞机票/股票) -> 礼貌边界提示与深度链接兜底")
    void testOwnerBiOutOfBoundsRequestReturnsPoliteClarification() {
        OwnerCopilotChatRequest request = OwnerCopilotChatRequest.builder()
                .storeId(1L)
                .message("我想查一下去北京的飞机票和今日股票大盘")
                .build();

        OwnerCopilotChatResponse response = ownerBiService.chat(request);

        assertThat(response).isNotNull();
        assertThat(response.getNarrative()).contains("店主专属智能经营决策助手");
        assertThat(response.getGenerativeWidgets()).isEmpty();
        assertThat(response.getDeepLinks()).isNotEmpty();
        assertThat(response.getDeepLinks().get(0).getPath()).isEqualTo("/owner/analytics");
    }

    @Test
    @DisplayName("Milestone 3: 意图过于宽泛 -> 返回五大多维经营切入点澄清卡片")
    void testOwnerBiVagueIntentPromptsDimensionClarification() {
        OwnerCopilotChatRequest request = OwnerCopilotChatRequest.builder()
                .storeId(1L)
                .message("分析一下")
                .build();

        OwnerCopilotChatResponse response = ownerBiService.chat(request);

        assertThat(response).isNotNull();
        assertThat(response.getNarrative()).contains("请问您想深入分析哪一个维度的经营数据呢");
        assertThat(response.getGenerativeWidgets()).hasSize(1);
        assertThat(response.getGenerativeWidgets().get(0).getType()).isEqualTo("KPI_CARD");
        assertThat(response.getGenerativeWidgets().get(0).getTitle()).isEqualTo("多维经营洞察维度选择");
    }

    @Test
    @DisplayName("Milestone 3: ToolRegistry Tool 7 计算全店综合翻台率与近7天走势")
    void testOwnerBiToolRegistryTableTurnoverRateCalculation() {
        OwnerBiToolRegistry registry = new OwnerBiToolRegistry(
                recordMapper, feedbackMapper, storeTableMapper, dishMapper,
                userMapper, dishReviewMapper, dishAnomalyLogMapper,
                tableService, dishEvolutionEngine, privacyCryptoService, diningSessionMapper,
                org.mockito.Mockito.mock(DataAnalyticsMapper.class)
        );

        when(storeTableMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(10L);
        List<DiningSession> mockSessions = new ArrayList<>();
        for (int i = 0; i < 32; i++) {
            mockSessions.add(new DiningSession());
        }
        when(diningSessionMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(mockSessions);

        TableTurnoverVO result = registry.queryTableTurnoverRate(1L, null, null);

        assertThat(result).isNotNull();
        assertThat(result.getStoreId()).isEqualTo(1L);
        assertThat(result.getTotalTables()).isEqualTo(10);
        assertThat(result.getTotalSessions()).isEqualTo(32);
        assertThat(result.getTurnoverRate()).isEqualTo(3.2);
        assertThat(result.getAverageDiningMinutes()).isEqualTo(55);
        assertThat(result.getDailyTrend()).hasSize(7);
        assertThat(result.getDailyTrend().get(0)).containsKeys("date", "turnoverRate", "tableCount", "sessionCount");
    }
}
