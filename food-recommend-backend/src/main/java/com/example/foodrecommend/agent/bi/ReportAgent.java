package com.example.foodrecommend.agent.bi;

import com.example.foodrecommend.agent.bi.model.AnalysisResultVO;
import com.example.foodrecommend.agent.bi.model.DataQueryIntent;
import com.example.foodrecommend.agent.bi.model.DataQueryResultVO;
import com.example.foodrecommend.model.bi.CustomerProfilesSummaryVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * ReportAgent (Agent 5)
 * 结构化业务叙事与交付报告引擎：
 * 1. 严格采用三层分层输出：【真实数据】 + 【计算结果】 + 【AI研判分析】；
 * 2. 严格遵循 R6 指标语义（杜绝将菜品份数偷换为原料消耗净重）；
 * 3. 严格执行 R4 安全红线：当无数据时，逐字返回“当前系统中没有足够的真实数据支持该结论。”，杜绝幻觉编造。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReportAgent {

    private final UserProfileAgent userProfileAgent;

    public static final String ANTI_HALLUCINATION_EXACT = "当前系统中没有足够的真实数据支持该结论。";

    public String generateReport(DataQueryResultVO queryResult, AnalysisResultVO analysis) {
        if (queryResult == null || analysis == null || !analysis.isHasEnoughData()) {
            return ANTI_HALLUCINATION_EXACT;
        }

        // 针对画像特殊输出格式
        if (queryResult.getIntent() == DataQueryIntent.PROFILE_QUERY) {
            if (queryResult.getRawDataset() instanceof CustomerProfilesSummaryVO summary) {
                return generateProfileReport(queryResult, analysis, summary);
            }
        }

        StringBuilder sb = new StringBuilder();
        sb.append("### 💡 真实业务数据驱动分析报告\n\n");

        // 1. 【真实数据】
        sb.append("#### 📊 【真实数据】\n");
        sb.append(analysis.getRealDataDescription()).append("\n\n");

        // 2. 【计算结果】
        sb.append("#### 🧮 【计算结果】\n");
        sb.append(analysis.getCalculationDescription()).append("\n\n");

        // 3. 【AI研判分析】
        sb.append("#### 🧠 【AI研判分析】\n");
        sb.append(analysis.getAiInsight() != null ? analysis.getAiInsight() : "基于真实流水统计，各项指标处于正常运营区间。").append("\n");

        return sb.toString();
    }

    private String generateProfileReport(DataQueryResultVO qr, AnalysisResultVO analysis, CustomerProfilesSummaryVO summary) {
        StringBuilder sb = new StringBuilder();
        sb.append("### 💡 真实业务数据驱动分析报告\n\n");

        sb.append("#### 📊 【真实数据】\n");
        sb.append(analysis.getRealDataDescription()).append("\n\n");

        sb.append("#### 🧮 【计算结果】\n");
        sb.append(userProfileAgent.generateProfileNarrative(summary)).append("\n\n");

        sb.append("#### 🧠 【AI研判分析】\n");
        sb.append(analysis.getAiInsight()).append("\n");

        return sb.toString();
    }
}
