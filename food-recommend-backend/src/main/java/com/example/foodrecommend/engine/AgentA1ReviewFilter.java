package com.example.foodrecommend.engine;

import com.example.foodrecommend.config.AiModelConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import okhttp3.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Agent-A1: 评价摄取与智能降噪过滤智能体（双轨真智能体架构）
 * 职责：
 * 1. 垃圾与无意义字符识别（重复刷屏、极短字数、键盘乱码、广告关键词）
 * 2. 服务/环境抱怨（"服务员态度慢"、"空调太冷"）与菜品真实烹饪反馈（"偏咸"、"肉很嫩"）的语义精准剥离
 * 3. 架构：轻量 LLM 结构化语义抽取 + 本地增强规则漏斗秒级兜底
 */
@Slf4j
@Component
public class AgentA1ReviewFilter {

    private final AiModelConfig aiModelConfig;
    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AgentA1ReviewFilter() {
        this.aiModelConfig = null;
        this.httpClient = null;
    }

    @Autowired
    public AgentA1ReviewFilter(
            @Autowired(required = false) AiModelConfig aiModelConfig,
            @Autowired(required = false) OkHttpClient httpClient) {
        this.aiModelConfig = aiModelConfig;
        this.httpClient = httpClient;
    }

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
            "服务员", "服务", "服务态度", "态度", "态度差", "态度恶劣", "爱答不理", "不理人",
            "上菜慢", "上菜太慢", "上菜很慢", "上菜速度", "出餐慢", "出餐太慢", "太慢", "很慢",
            "催菜", "催了", "等太久", "等很久", "等半天", "等了", "排队", "等位",
            "买单", "结账", "收银", "前台", "老板", "小哥", "大姐", "响应", "怠慢",
            "加水", "倒水", "漏单", "错单", "慢死了", "叫号", "餐具", "纸巾", "湿巾", "差评", "上错菜"
    );

    // 环境相关关键词库
    private static final Set<String> ENVIRONMENT_LEXICON = Set.of(
            "空调", "太冷", "太热", "冷气", "暖气", "环境", "卫生", "灯光", "桌子", "地面",
            "噪音", "音乐", "厕所", "洗手间", "苍蝇", "蚊子", "烟味", "吵闹", "脏", "乱", "异味",
            "大堂", "大厅", "包厢", "菜市场", "油污", "滴水"
    );

    // 菜品烹饪相关关键词库（破除38显式白名单限制，覆盖多样化烹饪、风味、口感、食材及口语表达）
    private static final Set<String> CULINARY_LEXICON = Set.of(
            "味道", "口感", "咸", "淡", "甜", "辣", "酸", "苦", "麻", "香", "嫩", "柴", "硬",
            "脆", "老", "酥", "软", "烂", "糯", "太油", "很油", "偏油", "过油", "大油", "油水", "腻", "清淡", "重口", "下饭", "肉质",
            "食材", "新鲜", "腥", "份量", "分量", "量大", "量少", "热", "烫", "凉", "温",
            "火候", "焦", "糊", "生", "熟", "夹生", "欠火候", "配菜", "酱汁", "汤", "肉",
            "菜品", "青菜", "蔬菜", "炒菜", "热菜", "凉菜", "酸菜", "大菜", "菜量",
            "牛肉", "鸡肉", "排骨", "鱼", "虾", "米饭", "面条", "好吃", "难吃", "绝了", "入味",
            "锅气", "镬气", "多汁", "爽脆", "劲道", "筋道", "Q弹", "微辣", "麻辣", "开胃",
            "醇香", "肥腻", "发柴", "变质", "发酸", "异味", "性价比", "划算", "实惠", "便宜",
            "大碗", "管饱", "盘大", "糊味", "焦糊", "现炒", "现出", "现做", "巴适", "绝绝子",
            "化渣", "太顶", "糯叽叽", "嘎嘎香", "土腥味", "超赞", "地道", "正宗", "调味", "清鲜",
            "入口即化", "脑花", "生蚝", "毛血旺", "豆腐"
    );

    // 转折连词库（用于子句切分与语义流转判定）
    private static final Set<String> ADVERSATIVE_CONJUNCTIONS = Set.of("但是", "不过", "可是", "然而", "但");
    private static final Pattern ADVERSATIVE_PATTERN = Pattern.compile("但是|不过|可是|然而|但");

    // 分句标点符号正则表达式
    private static final Pattern CLAUSE_SPLIT_PATTERN = Pattern.compile("[,.!?;\n\r，。！？；\t]+");

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class FilterResult {
        private boolean isSpam;
        private String feedbackType;        // CULINARY, SERVICE, ENVIRONMENT, HYBRID, SPAM
        private String filterReason;        // 降噪拦截原因
        private String originalContent;     // 原始文本
        private String cleanedCulinaryText; // 纯菜品烹饪反馈文本
        private String serviceText;         // 服务与环境反馈文本
        private boolean hasCulinaryFeedback;
    }

    /**
     * 针对单条评价文本执行智能降噪与内容剥离（双轨驱动）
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

        // 1. 本地快速预检：纯符号无意义校验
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

        // 2. 本地快速预检：重复刷屏字符校验
        Set<Character> uniqueChars = new HashSet<>();
        for (char c : trimmed.toCharArray()) {
            uniqueChars.add(c);
        }
        if (uniqueChars.size() == 1 && trimmed.length() >= 3) {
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
        if (REPETITION_PATTERN.matcher(trimmed).find()) {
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

        // 3. 本地快速预检：广告及非法微商关键词过滤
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

        // 4. 双轨通道一：尝试轻量级 LLM 语义识别与结构化剥离
        FilterResult llmResult = tryLlmFilter(trimmed);
        if (llmResult != null) {
            return llmResult;
        }

        // 5. 双轨通道二：本地确定性规则与词库漏斗兜底
        return fallbackLocalFilter(trimmed);
    }

    private FilterResult tryLlmFilter(String text) {
        if (httpClient == null || aiModelConfig == null) {
            return null;
        }
        AiModelConfig.ModelProperties config = aiModelConfig.getParse();
        if (config == null || config.getApiKey() == null || config.getApiKey().isBlank()) {
            config = aiModelConfig.getRerank();
        }
        if (config == null || config.getApiKey() == null || config.getApiKey().isBlank()) {
            config = aiModelConfig.getScript();
        }
        if (config == null || config.getApiKey() == null || config.getApiKey().isBlank()) {
            return null;
        }

        try {
            OkHttpClient callClient = httpClient.newBuilder()
                    .callTimeout(2500, TimeUnit.MILLISECONDS)
                    .connectTimeout(1000, TimeUnit.MILLISECONDS)
                    .readTimeout(2000, TimeUnit.MILLISECONDS)
                    .build();

            String systemPrompt = "你是一个餐饮就餐评价语义清洗智能体。请对顾客评价进行语义降噪与服务剥离：\n"
                    + "1. 若为与餐饮无关的垃圾广告或无意义灌水，返回 is_spam=true, feedback_type=\"SPAM\", filter_reason=\"AD_SPAM\"。\n"
                    + "2. 若包含菜品味道、口感、温度、分量、品质反馈，提取纯净菜品评价放入 cleaned_culinary_text。\n"
                    + "3. 若包含服务态度、上菜速度、环境卫生温度等反馈，提取放入 service_text。\n"
                    + "4. 判定 feedback_type 为: \"CULINARY\"(纯菜品), \"SERVICE\"(纯服务/环境), \"HYBRID\"(两者兼有), \"SPAM\"(垃圾)。\n"
                    + "5. 若仅有服务/环境抱怨无任何菜品反馈，设置 has_culinary_feedback=false, filter_reason=\"SERVICE_ONLY_FEEDBACK\", cleaned_culinary_text=\"\"。\n"
                    + "请以纯 JSON 对象返回，格式为：{\"is_spam\":false,\"feedback_type\":\"HYBRID\",\"cleaned_culinary_text\":\"...\",\"service_text\":\"...\",\"has_culinary_feedback\":true,\"filter_reason\":null}";

            Map<String, Object> body = new HashMap<>();
            body.put("model", config.getModel() != null && !config.getModel().isBlank() ? config.getModel() : "qwen-flash");
            body.put("messages", List.of(
                    Map.of("role", "system", "content", systemPrompt),
                    Map.of("role", "user", "content", text)
            ));
            body.put("max_tokens", 500);
            body.put("temperature", 0.1);
            body.put("response_format", Map.of("type", "json_object"));
            body.put("thinking", Map.of("type", "disabled"));

            String baseUrl = config.getBaseUrl() != null && !config.getBaseUrl().isBlank()
                    ? config.getBaseUrl()
                    : "https://dashscope.aliyuncs.com/compatible-mode/v1";

            Request request = new Request.Builder()
                    .url(baseUrl + "/chat/completions")
                    .addHeader("Authorization", "Bearer " + config.getApiKey())
                    .addHeader("Content-Type", "application/json")
                    .post(RequestBody.create(objectMapper.writeValueAsString(body), MediaType.parse("application/json")))
                    .build();

            try (Response response = callClient.newCall(request).execute()) {
                if (response.isSuccessful() && response.body() != null) {
                    JsonNode root = objectMapper.readTree(response.body().string());
                    JsonNode choices = root.path("choices");
                    if (choices.isArray() && choices.size() > 0) {
                        String content = choices.get(0).path("message").path("content").asText("");
                        if (!content.isBlank()) {
                            JsonNode json = objectMapper.readTree(extractJson(content));
                            boolean isSpam = json.path("is_spam").asBoolean(false);
                            String feedbackType = json.path("feedback_type").asText("CULINARY");
                            String cleanedCulinary = json.path("cleaned_culinary_text").asText("");
                            String serviceText = json.path("service_text").asText("");
                            boolean hasCulinary = json.path("has_culinary_feedback").asBoolean(!cleanedCulinary.isBlank());
                            String filterReason = json.path("filter_reason").isNull() ? null : json.path("filter_reason").asText(null);

                            if ("SERVICE".equals(feedbackType) && (cleanedCulinary == null || cleanedCulinary.isBlank())) {
                                hasCulinary = false;
                                if (filterReason == null) {
                                    filterReason = "SERVICE_ONLY_FEEDBACK";
                                }
                            }

                            return FilterResult.builder()
                                    .isSpam(isSpam)
                                    .feedbackType(feedbackType)
                                    .filterReason(filterReason)
                                    .originalContent(text)
                                    .cleanedCulinaryText(cleanedCulinary != null ? cleanedCulinary : "")
                                    .serviceText(serviceText != null ? serviceText : "")
                                    .hasCulinaryFeedback(hasCulinary)
                                    .build();
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.warn("[AgentA1] LLM semantic filter timed out or degraded: {}, falling back to local rules", e.getMessage());
        }
        return null;
    }

    private static class SubClause {
        final String text;
        final boolean followsAdversative;

        SubClause(String text, boolean followsAdversative) {
            this.text = text;
            this.followsAdversative = followsAdversative;
        }
    }

    private FilterResult fallbackLocalFilter(String trimmed) {
        String[] rawClauses = CLAUSE_SPLIT_PATTERN.split(trimmed);
        List<SubClause> subClauses = new ArrayList<>();
        boolean nextIsAdversative = false;

        // 按转折连词细分子句，使 "服务员态度慢但青菜炒得很脆" 能精确分割为服务部分与菜品部分
        for (String rc : rawClauses) {
            String r = rc.trim();
            if (r.isEmpty()) continue;

            Matcher matcher = ADVERSATIVE_PATTERN.matcher(r);
            int lastEnd = 0;
            while (matcher.find()) {
                String before = r.substring(lastEnd, matcher.start()).trim();
                if (!before.isEmpty()) {
                    subClauses.add(new SubClause(before, nextIsAdversative));
                }
                nextIsAdversative = true;
                lastEnd = matcher.end();
            }
            String remaining = r.substring(lastEnd).trim();
            if (!remaining.isEmpty()) {
                subClauses.add(new SubClause(remaining, nextIsAdversative));
                nextIsAdversative = false;
            }
        }

        StringBuilder culinaryBuilder = new StringBuilder();
        StringBuilder serviceBuilder = new StringBuilder();

        for (SubClause sc : subClauses) {
            String c = sc.text;
            int serviceScore = countHits(c, SERVICE_LEXICON) + countHits(c, ENVIRONMENT_LEXICON);
            int culinaryScore = countHits(c, CULINARY_LEXICON);

            // 词义消歧：排除服务/环境关键词对单字烹饪特征的偶发误碰撞
            if (c.contains("空调") || c.contains("冷气") || c.contains("暖气")) {
                if (c.contains("热")) culinaryScore--;
                if (c.contains("凉")) culinaryScore--;
                if (c.contains("冷")) culinaryScore--;
                if (c.contains("温")) culinaryScore--;
            }
            if (c.contains("卫生")) {
                if (c.contains("生")) culinaryScore--;
            }
            if (c.contains("老板")) {
                if (c.contains("老")) culinaryScore--;
            }
            if (c.contains("厕所") || c.contains("洗手间")) {
                if (c.contains("异味")) culinaryScore--;
            }
            if (culinaryScore < 0) {
                culinaryScore = 0;
            }

            // 彻底打破 38 个菜品白名单限制：只要包含菜品烹饪相关描述，绝不被服务词静默置零
            if (serviceScore > 0 && culinaryScore == 0) {
                if (serviceBuilder.length() > 0) serviceBuilder.append("，");
                serviceBuilder.append(c);
            } else if (culinaryScore > 0 && serviceScore == 0) {
                if (culinaryBuilder.length() > 0) culinaryBuilder.append("，");
                culinaryBuilder.append(c);
            } else if (culinaryScore > 0 && serviceScore > 0) {
                // 单个复合子句同时包含两者时，烹饪反馈不丢弃，同时记录服务词
                if (culinaryBuilder.length() > 0) culinaryBuilder.append("，");
                culinaryBuilder.append(c);
                if (serviceBuilder.length() > 0) serviceBuilder.append("，");
                serviceBuilder.append(c);
            } else {
                // 未分类子句：若前置转折连词（如"但是"、"但"），或已有烹饪反馈，或尚未有服务反馈，归入烹饪反馈；否则归入服务反馈
                if (sc.followsAdversative || culinaryBuilder.length() > 0 || serviceBuilder.length() == 0) {
                    if (culinaryBuilder.length() > 0) culinaryBuilder.append("，");
                    culinaryBuilder.append(c);
                } else {
                    if (serviceBuilder.length() > 0) serviceBuilder.append("，");
                    serviceBuilder.append(c);
                }
            }
        }

        String culinaryText = culinaryBuilder.toString().trim();
        String serviceText = serviceBuilder.toString().trim();

        String feedbackType;
        boolean hasCulinary = !culinaryText.isEmpty();
        boolean hasService = !serviceText.isEmpty();

        if (hasCulinary && hasService) {
            feedbackType = "HYBRID";
        } else if (hasCulinary) {
            feedbackType = "CULINARY";
            culinaryText = trimmed;
        } else if (hasService) {
            feedbackType = "SERVICE";
            culinaryText = "";
        } else {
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

    private static boolean hasAnyHit(String text, Set<String> dictionary) {
        for (String word : dictionary) {
            if (text.contains(word)) {
                return true;
            }
        }
        return false;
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

    private String extractJson(String text) {
        if (text == null) return "{}";
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return text.substring(start, end + 1);
        }
        return text;
    }
}
