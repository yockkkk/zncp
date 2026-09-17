package com.example.foodrecommend.engine;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Agent-A1: 评价摄取与智能降噪过滤智能体
 * 职责：
 * 1. 垃圾与无意义字符识别（重复刷屏、极短字数、键盘乱码、广告关键词）
 * 2. 服务/环境抱怨（"服务员态度慢"、"空调太冷"）与菜品真实烹饪反馈（"偏咸"、"肉很嫩"）的语义精准剥离
 */
@Slf4j
@Component
public class AgentA1ReviewFilter {

    private static final int MIN_CONTENT_LENGTH = 2;

    // 重复字符匹配（同一个字符连续出现5次及以上）
    private static final Pattern REPETITION_PATTERN = Pattern.compile("(.)\\1{4,}");

    // 纯符号/标点无意义匹配
    private static final Pattern SYMBOL_ONLY_PATTERN = Pattern.compile("^[\\p{P}\\p{S}\\s]+$");

    // 广告、微商与刷单特征
    private static final List<String> SPAM_KEYWORDS = List.of(
            "加微信", "兼职", "刷单", "办证", "免费领", "点击链接", "http://", "https://", "贷款", "博彩", "微信号", "威信"
    );

    // 服务相关关键词库
    private static final Set<String> SERVICE_LEXICON = Set.of(
            "服务员", "服务", "服务态度", "态度", "上菜慢", "催菜", "催了", "等太久", "排队", "等位",
            "买单", "结账", "收银", "前台", "老板", "小哥", "大姐", "响应", "怠慢", "不理人",
            "加水", "漏单", "错单", "慢死了", "叫号", "餐具", "纸巾", "湿巾"
    );

    // 环境相关关键词库
    private static final Set<String> ENVIRONMENT_LEXICON = Set.of(
            "空调", "太冷", "太热", "冷气", "暖气", "环境", "卫生", "灯光", "桌子", "地面",
            "噪音", "音乐", "厕所", "洗手间", "苍蝇", "蚊子", "烟味", "吵闹", "脏", "乱", "异味"
    );

    // 菜品烹饪相关关键词库
    private static final Set<String> CULINARY_LEXICON = Set.of(
            "味道", "口感", "咸", "淡", "甜", "辣", "酸", "苦", "麻", "香", "嫩", "柴", "硬",
            "脆", "老", "酥", "软", "烂", "糯", "油", "腻", "清淡", "重口", "下饭", "肉质",
            "食材", "新鲜", "腥", "份量", "分量", "量大", "量少", "热", "烫", "凉", "温",
            "火候", "焦", "糊", "生", "熟", "夹生", "欠火候", "配菜", "酱汁", "汤", "肉", "菜",
            "牛肉", "鸡肉", "排骨", "鱼", "虾", "米饭", "面条", "好吃", "难吃", "绝了", "入味"
    );

    private static final Set<String> EXPLICIT_CULINARY_NOUNS = Set.of(
            "肉", "牛肉", "羊肉", "猪肉", "鸡肉", "鸭肉", "鱼", "虾", "米饭", "面条",
            "汤", "锅", "份量", "分量", "味道", "口感", "火候", "酱汁", "下饭", "肉质", "食材",
            "咸", "淡", "辣", "甜", "酸", "苦", "麻", "嫩", "柴", "脆", "酥", "软", "烂", "糯", "好吃", "难吃", "入味"
    );

    private static boolean hasAnyHit(String text, Set<String> dictionary) {
        for (String word : dictionary) {
            if (text.contains(word)) {
                return true;
            }
        }
        return false;
    }

    // 分句标点符号正则表达式
    private static final Pattern CLAUSE_SPLIT_PATTERN = Pattern.compile("[,.!?;\n\r，。！？；\t]+");

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class FilterResult {
        private boolean isSpam;
        private String feedbackType;      // CULINARY, SERVICE, ENVIRONMENT, HYBRID, SPAM
        private String filterReason;      // 降噪拦截原因
        private String originalContent;   // 原始文本
        private String cleanedCulinaryText; // 纯菜品烹饪反馈文本
        private String serviceText;       // 服务与环境反馈文本
        private boolean hasCulinaryFeedback;
    }

    /**
     * 针对单条评价文本执行智能降噪与内容剥离
     */
    public FilterResult filter(String content) {
        if (content == null || content.trim().length() < MIN_CONTENT_LENGTH) {
            return FilterResult.builder()
                    .isSpam(true)
                    .feedbackType("SPAM")
                    .filterReason("CONTENT_TOO_SHORT")
                    .originalContent(content)
                    .cleanedCulinaryText("")
                    .serviceText("")
                    .hasCulinaryFeedback(false)
                    .build();
        }

        String trimmed = content.trim();

        // 1. 纯符号无意义校验
        if (SYMBOL_ONLY_PATTERN.matcher(trimmed).matches()) {
            return FilterResult.builder()
                    .isSpam(true)
                    .feedbackType("SPAM")
                    .filterReason("SYMBOL_GIBBERISH")
                    .originalContent(trimmed)
                    .cleanedCulinaryText("")
                    .serviceText("")
                    .hasCulinaryFeedback(false)
                    .build();
        }

        // 2. 重复刷屏字符校验
        if (REPETITION_PATTERN.matcher(trimmed).find()) {
            // 计算字符多样性
            Set<Character> uniqueChars = new HashSet<>();
            for (char c : trimmed.toCharArray()) {
                uniqueChars.add(c);
            }
            double diversity = (double) uniqueChars.size() / trimmed.length();
            if (diversity < 0.25 || trimmed.length() <= 10) {
                return FilterResult.builder()
                        .isSpam(true)
                        .feedbackType("SPAM")
                        .filterReason("REPETITION_SPAM")
                        .originalContent(trimmed)
                        .cleanedCulinaryText("")
                        .serviceText("")
                        .hasCulinaryFeedback(false)
                        .build();
            }
        }

        // 3. 广告及非法微商关键词过滤
        for (String spamKeyword : SPAM_KEYWORDS) {
            if (trimmed.contains(spamKeyword)) {
                return FilterResult.builder()
                        .isSpam(true)
                        .feedbackType("SPAM")
                        .filterReason("AD_SPAM_KEYWORD")
                        .originalContent(trimmed)
                        .cleanedCulinaryText("")
                        .serviceText("")
                        .hasCulinaryFeedback(false)
                        .build();
            }
        }

        // 4. 服务/环境与菜品反馈分句语义剥离
        String[] clauses = CLAUSE_SPLIT_PATTERN.split(trimmed);
        StringBuilder culinaryBuilder = new StringBuilder();
        StringBuilder serviceBuilder = new StringBuilder();

        for (String clause : clauses) {
            String c = clause.trim();
            if (c.isEmpty()) continue;

            int serviceScore = countHits(c, SERVICE_LEXICON) + countHits(c, ENVIRONMENT_LEXICON);
            int culinaryScore = countHits(c, CULINARY_LEXICON);

            if (serviceScore > 0 && !hasAnyHit(c, EXPLICIT_CULINARY_NOUNS)) {
                culinaryScore = 0;
            }

            if (serviceScore > 0 && culinaryScore == 0) {
                if (serviceBuilder.length() > 0) serviceBuilder.append("，");
                serviceBuilder.append(c);
            } else if (culinaryScore > 0) {
                if (culinaryBuilder.length() > 0) culinaryBuilder.append("，");
                culinaryBuilder.append(c);
            } else {
                // 无强关键词的中性/情感小句（如 "总体还可以"、"下次再来"）
                if (culinaryBuilder.length() > 0 || serviceBuilder.length() == 0) {
                    if (culinaryBuilder.length() > 0) culinaryBuilder.append("，");
                    culinaryBuilder.append(c);
                } else {
                    serviceBuilder.append("，").append(c);
                }
            }
        }

        String culinaryText = culinaryBuilder.toString().trim();
        String serviceText = serviceBuilder.toString().trim();

        // 5. 判定最终反馈类型
        String feedbackType;
        boolean hasCulinary = !culinaryText.isEmpty();
        boolean hasService = !serviceText.isEmpty();

        if (hasCulinary && hasService) {
            feedbackType = "HYBRID";
        } else if (hasCulinary) {
            feedbackType = "CULINARY";
            culinaryText = trimmed; // 保持纯菜品原始文本完整标点符号
        } else if (hasService) {
            feedbackType = "SERVICE";
            culinaryText = "";
        } else {
            // 保底兜底：若未命中任何明确词库，默认视为全量菜品反馈
            culinaryText = trimmed;
            hasCulinary = true;
            feedbackType = "CULINARY";
        }

        String filterReason = null;
        if (!hasCulinary && hasService) {
            filterReason = "SERVICE_ONLY_FEEDBACK";
        }

        return FilterResult.builder()
                .isSpam(false)
                .feedbackType(feedbackType)
                .filterReason(filterReason)
                .originalContent(trimmed)
                .cleanedCulinaryText(culinaryText)
                .serviceText(serviceText)
                .hasCulinaryFeedback(hasCulinary)
                .build();
    }

    private int countHits(String text, Set<String> dictionary) {
        int hits = 0;
        for (String word : dictionary) {
            if (text.contains(word)) {
                hits++;
            }
        }
        return hits;
    }
}
