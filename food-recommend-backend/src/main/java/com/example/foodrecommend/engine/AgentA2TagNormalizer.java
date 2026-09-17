package com.example.foodrecommend.engine;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.entity.DishTag;
import com.example.foodrecommend.mapper.DishTagMapper;
import jakarta.annotation.PostConstruct;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Agent-A2: 语义标签规范化智能体
 * 职责：
 * 1. 6大核心餐饮本体维度对齐（FLAVOR, TEXTURE, SPICE, PORTION, TEMP, FRESH）
 * 2. 情感极性判定（+1 正向，-1 负向）
 * 3. 基于语义匹配与评分语境的置信度评分（0.000 ~ 1.000）
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgentA2TagNormalizer {

    private final DishTagMapper dishTagMapper;

    // 内存中的标签本体缓存 (tag_name -> DishTag)
    private final Map<String, DishTag> tagCache = new ConcurrentHashMap<>();

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class NormalizedTag {
        private Long tagId;
        private String tagName;
        private String category;    // FLAVOR, TEXTURE, SPICE, PORTION, TEMP, FRESH
        private Integer polarity;   // +1 或 -1
        private Double confidence;  // 0.000 ~ 1.000
        private String snippet;     // 匹配原文片段
    }

    private record TagRule(
            String tagName,
            String category,
            int polarity,
            double baseConfidence,
            Pattern pattern
    ) {}

    private final List<TagRule> rules = new ArrayList<>();

    @PostConstruct
    public void initOntologyRules() {
        // 1. FLAVOR (风味/调味)
        addRule("偏咸", "FLAVOR", -1, 0.95, "(太|偏|很|稍微有点|极度|齁)咸|口(味)?重|盐放多了|打死卖盐的|齁得慌");
        addRule("偏淡", "FLAVOR", -1, 0.95, "(太|偏|很)淡|没(什么)?味道|盐放少了|无味|寡淡");
        addRule("咸淡适中", "FLAVOR", 1, 0.95, "咸淡(适中|刚好|适口)|调味刚(好|好合适)|味道正");
        addRule("香浓郁", "FLAVOR", 1, 0.90, "香浓|酱香浓郁|浓郁|很香|香味扑鼻|入味|很入味");
        addRule("偏甜", "FLAVOR", -1, 0.90, "(太|偏|齁)甜|糖放多了|甜得发腻");
        addRule("偏酸", "FLAVOR", -1, 0.90, "(太|偏)酸|醋放多了|酸得倒牙");
        addRule("酸甜适中", "FLAVOR", 1, 0.90, "酸甜适中|酸甜可口|酸甜开胃|酸甜适度");
        addRule("调味欠佳", "FLAVOR", -1, 0.85, "难吃|味道怪|调味差|不好吃|不对胃口");

        // 2. TEXTURE (口感/质地)
        addRule("肉质鲜嫩", "TEXTURE", 1, 0.95, "(肉质?|口感)?(鲜嫩|嫩滑|软嫩|很嫩|特别嫩|嫩)|入口即化");
        addRule("口感柴老", "TEXTURE", -1, 0.95, "(肉质?|口感)?(发柴|太柴|很柴|柴|咬不动|老了|太老|肉老|干瘪)");
        addRule("酥脆爽口", "TEXTURE", 1, 0.95, "外酥里嫩|香脆|酥脆|特别脆|脆爽|焦脆");
        addRule("油腻发闷", "TEXTURE", -1, 0.95, "(太|很|特别)?油腻|油太(大|多)|全是油|油大|腻得慌");
        addRule("清爽不腻", "TEXTURE", 1, 0.90, "不油腻|清爽|解腻|不腻");
        addRule("软糯可口", "TEXTURE", 1, 0.95, "软糯|软烂|软烂入味|酥软|入口酥烂");
        addRule("夹生不熟", "TEXTURE", -1, 0.98, "没熟|夹生|生的|不熟|半生不熟|带血水");
        addRule("劲道有嚼劲", "TEXTURE", 1, 0.90, "有嚼劲|劲道|筋道|Q弹|弹牙");

        // 3. SPICE (辣度/刺激)
        addRule("辣度适中", "SPICE", 1, 0.95, "微辣|辣度适中|微辣适口|适度香辣");
        addRule("麻辣过瘾", "SPICE", 1, 0.90, "麻辣过瘾|麻辣鲜香|够味|香辣过瘾|麻辣爽口");
        addRule("过辣难咽", "SPICE", -1, 0.95, "太辣|过辣|极辣|特辣|辣得受不了|变态辣|辣得胃疼");
        addRule("清淡不辣", "SPICE", 1, 0.90, "不辣|清淡不刺激|没有辣味");
        addRule("辣味不足", "SPICE", -1, 0.85, "不够辣|缺辣|没辣味|想吃辣的一点不辣");

        // 4. PORTION (分量/规格)
        addRule("份量充足", "PORTION", 1, 0.95, "(分量|份量)?(很足|充足|大|量大|很大|实在|超大份|管饱|肉多|性价比高)");
        addRule("份量偏少", "PORTION", -1, 0.95, "(分量|份量)?(偏少|太少|少|不够吃|盘大菜少|一口没了|肉太少|几口就吃完了)");

        // 5. TEMP (温度/火候)
        addRule("温热适口", "TEMP", 1, 0.95, "热乎|锅气足|热气腾腾|温热|刚出锅|趁热吃很好|温度刚好");
        addRule("菜品放凉", "TEMP", -1, 0.95, "菜是凉的|放凉了|已经冷了|不够热|温吞吞|凉了|发凉");
        addRule("火候过大", "TEMP", -1, 0.95, "烧焦|焦了|糊了|焦糊味|糊味|过火");
        addRule("欠火候", "TEMP", -1, 0.90, "火候不够|欠火候|没煮烂|没炖透");

        // 6. FRESH (新鲜度/品质)
        addRule("食材新鲜", "FRESH", 1, 0.95, "(食材|肉质|海鲜|蔬菜)?(很新鲜|新鲜|现做|鲜美)");
        addRule("食材不新鲜", "FRESH", -1, 0.98, "不新鲜|有异味|变质|发酸了|馊了|臭了|臭味|僵尸肉|死鱼");
        addRule("鱼肉发腥", "FRESH", -1, 0.95, "腥味重|有腥味|太腥|发腥|没有去腥");

        refreshCache();
    }

    private void addRule(String tagName, String category, int polarity, double baseConfidence, String regex) {
        rules.add(new TagRule(tagName, category, polarity, baseConfidence, Pattern.compile(regex)));
    }

    public synchronized void refreshCache() {
        try {
            if (dishTagMapper != null) {
                List<DishTag> tags = dishTagMapper.selectList(new LambdaQueryWrapper<DishTag>().eq(DishTag::getStatus, 1));
                if (tags != null) {
                    for (DishTag t : tags) {
                        tagCache.put(t.getTagName(), t);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Database dish_tag load skipped during initialization or test: {}", e.getMessage());
        }
    }

    /**
     * 对清洗后的菜品评价文本进行规范化抽取
     *
     * @param dishId 菜品ID
     * @param culinaryText 菜品文本
     * @param rating 顾客打分（1-5星）
     * @return 抽取归一化后的标签列表
     */
    public List<NormalizedTag> normalize(Long dishId, String culinaryText, Integer rating) {
        if (culinaryText == null || culinaryText.isBlank()) {
            return Collections.emptyList();
        }

        Map<String, NormalizedTag> extracted = new LinkedHashMap<>();

        for (TagRule rule : rules) {
            Matcher m = rule.pattern().matcher(culinaryText);
            if (m.find()) {
                String snippet = m.group(0);

                // 否定词前置反转检查（例如 "不新鲜" 不得误判为 "食材新鲜"）
                int matchStart = m.start();
                if (matchStart > 0) {
                    char prevChar = culinaryText.charAt(matchStart - 1);
                    if (prevChar == '不' || prevChar == '没') {
                        // 若当前是正向标签但被"不"否定，跳过本正向规则
                        if (rule.polarity() == 1) {
                            continue;
                        }
                    }
                }

                // 结合星级上下文进行置信度动态校准
                double calibratedConfidence = rule.baseConfidence();
                if (rating != null) {
                    if (rule.polarity() == 1) {
                        if (rating >= 4) calibratedConfidence = Math.min(1.000, calibratedConfidence + 0.05);
                        else if (rating <= 2) calibratedConfidence = Math.max(0.600, calibratedConfidence - 0.20);
                    } else if (rule.polarity() == -1) {
                        if (rating <= 2) calibratedConfidence = Math.min(1.000, calibratedConfidence + 0.05);
                        else if (rating >= 4) calibratedConfidence = Math.max(0.600, calibratedConfidence - 0.15);
                    }
                }

                // 查找或模拟 tagId
                DishTag cachedTag = tagCache.get(rule.tagName());
                Long tagId = cachedTag != null ? cachedTag.getId() : (long) (Math.abs(rule.tagName().hashCode()) % 10000 + 1);

                NormalizedTag tag = NormalizedTag.builder()
                        .tagId(tagId)
                        .tagName(rule.tagName())
                        .category(rule.category())
                        .polarity(rule.polarity())
                        .confidence(Math.round(calibratedConfidence * 1000.0) / 1000.0)
                        .snippet(snippet)
                        .build();

                extracted.put(rule.tagName(), tag);
            }
        }

        return new ArrayList<>(extracted.values());
    }
}
