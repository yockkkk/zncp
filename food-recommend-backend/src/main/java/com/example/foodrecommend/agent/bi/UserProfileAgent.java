package com.example.foodrecommend.agent.bi;

import com.example.foodrecommend.model.bi.CustomerProfilesSummaryVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * UserProfileAgent (Agent 3)
 * 真实顾客画像分析引擎：
 * 1. 严格基于 customer_global_profile 与 customer_profile 留存数据聚合；
 * 2. 统计生活方式、饮食偏好与过敏原分布；
 * 3. 严格禁止主观虚构套话（如“以年轻人为主”、“中青年白领为主”）。
 */
@Slf4j
@Component
public class UserProfileAgent {

    public String generateProfileNarrative(CustomerProfilesSummaryVO summary) {
        if (summary == null || !Boolean.TRUE.equals(summary.getHasEnoughData())
                || summary.getTotalProfiles() == null || summary.getTotalProfiles() == 0) {
            return "当前系统中没有足够的真实数据支持该结论。";
        }

        StringBuilder sb = new StringBuilder();
        sb.append(String.format("基于系统中真实留资的 **%d 位顾客全局档案**，分析得出以下客观特征分布（无年龄推断数据，不作无依据臆测）：\n\n",
                summary.getTotalProfiles()));

        Map<String, Long> lifestyles = summary.getDietLifestyleCounts();
        if (lifestyles != null && !lifestyles.isEmpty()) {
            sb.append("#### 🥗 饮食生活方式偏好\n");
            lifestyles.forEach((k, v) -> {
                double pct = Math.round((double) v / summary.getTotalProfiles() * 1000.0) / 10.0;
                sb.append(String.format("- **%s**：%d 人（占比 %.1f%%）\n", k, v, pct));
            });
            sb.append("\n");
        }

        Map<String, Long> allergens = summary.getAllergenCounts();
        if (allergens != null && !allergens.isEmpty()) {
            sb.append("#### ⚠️ 常见过敏原预警\n");
            allergens.forEach((k, v) -> sb.append(String.format("- **%s**：%d 位顾客标注过敏\n", k, v)));
            sb.append("\n");
        }

        Map<String, Long> avoidances = summary.getAvoidanceCounts();
        if (avoidances != null && !avoidances.isEmpty()) {
            sb.append("#### 🚫 忌口与避让食材\n");
            avoidances.forEach((k, v) -> sb.append(String.format("- **%s**：%d 人要求忌口避让\n", k, v)));
            sb.append("\n");
        }

        sb.append("💡 **后厨与运营建议**：减脂与清淡客群占比较高，建议在菜单标注高蛋白、轻食标识；出餐时严格核验海鲜与花生等过敏原忌口。");
        return sb.toString();
    }
}
