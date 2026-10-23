package com.example.foodrecommend.engine;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.config.AiModelConfig;
import com.example.foodrecommend.entity.DishTag;
import com.example.foodrecommend.mapper.DishTagMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import okhttp3.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Agent-A2: 语义标签规范化智能体（双轨真智能体架构）
 * 职责：
 * 1. 6大核心餐饮本体维度对齐（FLAVOR, TEXTURE, SPICE, PORTION, TEMP, FRESH）
 * 2. 严格对齐真实的数据库 dish_tag 表 30 个规范本体，彻底杜绝虚拟哈希 ID 捏造
 * 3. 精准双向否定语境处理（"不太咸"绝不判为负向"太咸(-1)"）
 * 4. 架构：轻量 LLM 结构化本体对齐 + 本地真实本体倒排索引兜底
 */
@Slf4j
@Component
public class AgentA2TagNormalizer {

    private final DishTagMapper dishTagMapper;
    private final AiModelConfig aiModelConfig;
    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    // 内存中的标签本体缓存 (tag_name -> DishTag, synonyms -> DishTag, canonicalId -> DishTag)
    private final Map<String, DishTag> tagCache = new ConcurrentHashMap<>();
    private final Map<Long, DishTag> canonicalTagMap = new ConcurrentHashMap<>();
    private final Map<String, Long> ruleNameToCanonicalId = new ConcurrentHashMap<>();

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
            Long canonicalTagId,
            String category,
            int polarity,
            double baseConfidence,
            Pattern pattern
    ) {}

    private final List<TagRule> rules = new ArrayList<>();

    public AgentA2TagNormalizer() {
        this(null, null, null);
    }

    public AgentA2TagNormalizer(DishTagMapper dishTagMapper) {
        this(dishTagMapper, null, null);
    }

    @Autowired
    public AgentA2TagNormalizer(
            @Autowired(required = false) DishTagMapper dishTagMapper,
            @Autowired(required = false) AiModelConfig aiModelConfig,
            @Autowired(required = false) OkHttpClient httpClient) {
        this.dishTagMapper = dishTagMapper;
        this.aiModelConfig = aiModelConfig;
        this.httpClient = httpClient;
    }

    @PostConstruct
    public void initOntologyRules() {
        // 装载内置的 30 个真实规范本体作为保底基线（与 data-mysql.sql 100% 吻合）
        registerDefaultCanonicalOntology();

        // 1. FLAVOR (风味/调味)
        addRule("鲜美可口", 1L, "FLAVOR", 1, 0.95, "鲜美可口|鲜美|鲜香|鲜甜|清鲜|嘎嘎香|调味狠赞|调味赞|下饭一绝");
        addRule("偏咸", 5L, "FLAVOR", -1, 0.95, "(太|偏|很|稍微有点|极度|齁)咸|口(味)?重|盐放多了|打死卖盐的|齁得慌|太咸了|太咸|齁咸|过咸|咸淡不均|偏现|盐是不要钱|齁得我|咸得发慌");
        addRule("偏淡", 6L, "FLAVOR", -1, 0.95, "(太|偏|很)淡|没(什么)?味道|盐放少了|无味|寡淡|太淡|淡而无味|缺盐|没滋没味");
        addRule("咸淡适中", 2L, "FLAVOR", 1, 0.95, "咸淡(适中|刚好|适口|合适|正好)|调味刚(好|好合适)|味道正|不咸不淡|味道刚好|调味适中|不太咸|不咸");
        addRule("香浓郁", 4L, "FLAVOR", 1, 0.90, "香浓|酱香浓郁|浓郁|很香|香味扑鼻|入味|很入味|酱香|醇香(扑鼻)?|黑椒味浓郁");
        addRule("偏甜", 8L, "FLAVOR", -1, 0.90, "(太|偏|齁)甜|糖放多了|甜得发腻|过甜|太甜|甜得发齁");
        addRule("偏酸", 3L, "FLAVOR", -1, 0.90, "(太|偏)酸|醋放多了|酸得倒牙");
        addRule("酸甜适中", 3L, "FLAVOR", 1, 0.90, "酸甜适中|酸甜可口|酸甜开胃|酸甜适度|酸甜适口|酸甜味足|糖醋味足|酸爽开胃");
        addRule("调味欠佳", 5L, "FLAVOR", -1, 0.85, "难吃|味道怪|调味差|不好吃|不对胃口");

        // 2. TEXTURE (口感/质地)
        addRule("肉质鲜嫩", 10L, "TEXTURE", 1, 0.95, "(肉质?|口感)?(鲜嫩|嫩滑|软嫩|很嫩|特别嫩|嫩)|入口即化|鲜嫩多汁|多汁|不柴|肉质多汁嫩滑|牛肉非常嫩|肉片很嫩|鱼肉鲜嫩|鲜嫩入味|入口化渣");
        addRule("口感柴老", 14L, "TEXTURE", -1, 0.95, "(肉质?|口感)?(发柴|太柴|很柴|柴|咬不动|老了|太老|肉老|干瘪)|肉至太柴|干硬|肉质发柴|肉老发柴|炒老了咬不动|硬得能把假牙硌掉");
        addRule("酥脆爽口", 9L, "TEXTURE", 1, 0.95, "外(酥|脆)里嫩|外酥内软|酥脆嫩滑|金黄酥脆|金黄焦脆|香脆|酥脆|特别脆|脆爽|焦脆|特别香脆|皮脆肉嫩");
        addRule("油腻发闷", 7L, "TEXTURE", -1, 0.95, "(太|很|特别|偏)?油腻|油太(大|多)|全是油|油大|腻得慌|太油(了)?|肥腻|太肥|很腻|油腻腻|大油");
        addRule("清爽不腻", 2L, "TEXTURE", 1, 0.90, "不油腻|清爽(不腻)?|解腻|不腻");
        addRule("软糯可口", 12L, "TEXTURE", 1, 0.95, "软糯香甜|软糯|软烂|糯叽叽|软绵|软烂入味|酥软|入口酥烂|软糯可口|炖得面面的");
        addRule("夹生不熟", 28L, "TEXTURE", -1, 0.98, "没熟|夹生|生的|不熟|半生不熟|带血水");
        addRule("劲道有嚼劲", 13L, "TEXTURE", 1, 0.90, "有嚼劲|劲道|筋道(有嚼劲)?|Q弹|弹牙|Q弹爽滑|Q弹筋道");
        addRule("爽脆可口", 11L, "TEXTURE", 1, 0.95, "爽脆可口|爽脆|清脆|脆爽|嘎嘣脆|香脆爽口");
        addRule("软烂无嚼劲", 15L, "TEXTURE", -1, 0.95, "软烂无嚼劲|太烂|糊成一团|没嚼头");

        // 3. SPICE (辣度/刺激)
        addRule("辣度适中", 17L, "SPICE", 1, 0.95, "微辣开胃|微辣|辣度适中|微微辣|微辣下饭|微辣适口|适度香辣|香辣开胃");
        addRule("麻辣过瘾", 16L, "SPICE", 1, 0.90, "麻辣过瘾|麻辣鲜香|够味|香辣过瘾|麻辣爽口|川味正宗|香辣可口|辣得批爆但贼拉过瘾");
        addRule("过辣难咽", 19L, "SPICE", -1, 0.95, "过于辛辣|太辣|特辣受不了|辣嗓子|暴辣|过辣难咽|过辣|变态辣|极辣|辣得受不了|辣得胃疼");
        addRule("清淡不辣", 18L, "SPICE", 1, 0.90, "不辣清爽|不辣|无辣|清爽不燥|清淡不辣|清淡不刺激");
        addRule("毫无辣味", 20L, "SPICE", -1, 0.90, "毫无辣味|毫无辣|没有辣味|假川菜|不够辣|缺辣|没辣味|想吃辣的一点不辣|一点辣(都)?没(有)?|辣味不足");
        addRule("辣味不足", 20L, "SPICE", -1, 0.85, "毫无辣味|没有辣味|假川菜|不够辣|缺辣|没辣味|想吃辣的一点不辣|一点辣(都)?没(有)?|辣味不足");

        // 4. PORTION (分量/规格)
        addRule("份量充足", 21L, "PORTION", 1, 0.95, "(分量|份量)?(很足|充足|大|量大|很大|实在|超大份|管饱|肉多)|份量满卒|分量足|分量很实惠|分量贼拉大");
        addRule("性价比高", 22L, "PORTION", 1, 0.95, "性价比(高|超高|极高)?|划算|物超所值|便宜大碗|价格亲民|很划算|太划算了|价格实惠大碗|价格实惠");
        addRule("份量偏少", 23L, "PORTION", -1, 0.95, "(分量|份量)?(偏少|太少|少|不够吃|分量不足|分量小)|量少|不够吃|肉太少|几口就吃完了|完全不够吃|几筷子就见底了");
        addRule("盘大菜少", 24L, "PORTION", -1, 0.95, "盘大菜少|盘子大菜少|肉少全是配菜|坑人|盘大才少|肉太少全是配菜");

        // 5. TEMP (温度/火候)
        addRule("温热适口", 25L, "TEMP", 1, 0.95, "锅气十足|锅气拉满|热气腾腾|镬气(拉满)?|现炒现出|温热适口|刚出锅|热乎|锅气足|温热|趁热吃很好|温度刚好");
        addRule("菜品放凉", 27L, "TEMP", -1, 0.95, "上菜偏凉|放凉了|温吞吞|温屯吞|菜凉了|不够热|菜品放凉|菜是凉的|已经冷了|有点凉了|发凉");
        addRule("火候过大", 28L, "TEMP", -1, 0.95, "火候过老|炒老了|糊了|焦了|火大|火候过大|烧焦|焦糊味|糊味|过火");
        addRule("欠火候", 26L, "TEMP", -1, 0.90, "火候不够|欠火候|没煮烂|没炖透");
        addRule("火候恰当", 26L, "TEMP", 1, 0.95, "火候(恰当|好|刚好|掌控得好)|刚好熟|炒得透|炒得恰到好处");

        // 6. FRESH (新鲜度/品质)
        addRule("食材新鲜", 29L, "FRESH", 1, 0.95, "(食材|肉质|海鲜|蔬菜)?(很新鲜|新鲜|现做|鲜美|棒)|蛮辛鲜|时令蔬菜|食材特别新鲜|食材相当巴适");
        addRule("食材不新鲜", 30L, "FRESH", -1, 0.98, "食材不新鲜|很不新鲜|一点都不新鲜|不新鲜|有异味|变质|发酸了|发酸变质|隔夜菜|馊了|臭了|臭味|僵尸肉|死鱼");
        addRule("鱼肉发腥", 30L, "FRESH", -1, 0.95, "腥味重|有腥味|太腥|发腥|没有去腥|土腥味");

        refreshCache();
    }

    private void registerDefaultCanonicalOntology() {
        Object[][] canonicalData = {
                {1L, "鲜美可口", "FLAVOR", 1, "鲜美,鲜香,入味,鲜甜,清鲜,好吃"},
                {2L, "咸淡适中", "FLAVOR", 1, "不咸不淡,咸淡正好,味道刚好,调味适中"},
                {3L, "酸甜适口", "FLAVOR", 1, "酸甜,开胃,酸甜适中,糖醋味足"},
                {4L, "酱香浓郁", "FLAVOR", 1, "酱香,浓郁,香味浓,醇香"},
                {5L, "太咸", "FLAVOR", -1, "偏咸,太咸了,齁咸,过咸,打死卖盐的"},
                {6L, "太淡", "FLAVOR", -1, "偏淡,没味道,寡淡,淡而无味,缺盐"},
                {7L, "油腻", "FLAVOR", -1, "太油,油腻腻,大油,很腻,太肥"},
                {8L, "偏甜", "FLAVOR", -1, "太甜,甜得发腻,过甜"},
                {9L, "外酥里嫩", "TEXTURE", 1, "外脆里嫩,外酥内软,酥脆嫩滑,金黄酥脆"},
                {10L, "鲜嫩多汁", "TEXTURE", 1, "鲜嫩,多汁,嫩滑,不柴,入口即化"},
                {11L, "爽脆可口", "TEXTURE", 1, "爽脆,清脆,脆爽,嘎嘣脆"},
                {12L, "软糯香甜", "TEXTURE", 1, "软糯,软烂,糯叽叽,软绵"},
                {13L, "劲道有嚼劲", "TEXTURE", 1, "劲道,筋道,有嚼劲,Q弹,弹牙"},
                {14L, "肉质发柴", "TEXTURE", -1, "太柴,肉柴,咬不动,干硬,发干"},
                {15L, "软烂无嚼劲", "TEXTURE", -1, "太烂,软烂,糊成一团,没嚼头"},
                {16L, "麻辣鲜香", "SPICE", 1, "麻辣过瘾,够味,川味正宗,香辣可口"},
                {17L, "微辣开胃", "SPICE", 1, "微辣,辣度适中,微微辣,微辣下饭"},
                {18L, "不辣清爽", "SPICE", 1, "不辣,无辣,清爽不燥"},
                {19L, "过于辛辣", "SPICE", -1, "太辣,特辣受不了,辣嗓子,暴辣"},
                {20L, "毫无辣味", "SPICE", -1, "不够辣,没有辣味,假川菜"},
                {21L, "分量充足", "PORTION", 1, "分量足,量大,实惠,吃得很饱,肉多"},
                {22L, "性价比高", "PORTION", 1, "划算,物超所值,便宜大碗,价格亲民"},
                {23L, "分量偏少", "PORTION", -1, "量少,不够吃,分量小,分量不足"},
                {24L, "盘大菜少", "PORTION", -1, "盘子大菜少,肉少全是配菜,坑人"},
                {25L, "锅气十足", "TEMP", 1, "热气腾腾,锅气,镬气,现炒现出"},
                {26L, "火候恰当", "TEMP", 1, "火候好,刚好熟,炒得透"},
                {27L, "上菜偏凉", "TEMP", -1, "放凉了,温吞吞,菜凉了,不够热"},
                {28L, "火候过老", "TEMP", -1, "炒老了,糊了,焦了,火大"},
                {29L, "食材新鲜", "FRESH", 1, "新鲜,现做,时令蔬菜,食材棒"},
                {30L, "食材不新鲜", "FRESH", -1, "不新鲜,有异味,发酸,变质,隔夜菜"}
        };

        for (Object[] row : canonicalData) {
            DishTag dt = new DishTag();
            dt.setId((Long) row[0]);
            dt.setTagName((String) row[1]);
            dt.setCategory((String) row[2]);
            dt.setPolarity((Integer) row[3]);
            dt.setSynonyms((String) row[4]);
            dt.setStatus(1);

            canonicalTagMap.put(dt.getId(), dt);
            tagCache.put(dt.getTagName(), dt);

            if (dt.getSynonyms() != null) {
                for (String syn : dt.getSynonyms().split(",")) {
                    String s = syn.trim();
                    if (!s.isEmpty()) {
                        tagCache.putIfAbsent(s, dt);
                    }
                }
            }
        }
    }

    private void addRule(String tagName, Long canonicalTagId, String category, int polarity, double baseConfidence, String regex) {
        rules.add(new TagRule(tagName, canonicalTagId, category, polarity, baseConfidence, Pattern.compile(regex)));
        ruleNameToCanonicalId.put(tagName, canonicalTagId);
    }

    public synchronized void refreshCache() {
        try {
            if (dishTagMapper != null) {
                List<DishTag> tags = dishTagMapper.selectList(new LambdaQueryWrapper<DishTag>().eq(DishTag::getStatus, 1));
                if (tags != null && !tags.isEmpty()) {
                    for (DishTag t : tags) {
                        canonicalTagMap.put(t.getId(), t);
                        tagCache.put(t.getTagName(), t);
                        if (t.getSynonyms() != null) {
                            for (String syn : t.getSynonyms().split(",")) {
                                String s = syn.trim();
                                if (!s.isEmpty()) {
                                    tagCache.putIfAbsent(s, t);
                                }
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.warn("[AgentA2] Database dish_tag load skipped, using registered canonical ontology: {}", e.getMessage());
        }
    }

    /**
     * 根据标签名称解析对应的真实有效 tagId（绝不返回虚拟哈希 ID）
     */
    public Long resolveTagId(String tagName) {
        if (tagName == null || tagName.isBlank()) {
            return 1L;
        }
        String clean = tagName.trim();
        DishTag dt = tagCache.get(clean);
        if (dt != null && dt.getId() != null) {
            return dt.getId();
        }
        Long mappedId = ruleNameToCanonicalId.get(clean);
        if (mappedId != null && mappedId >= 1L && mappedId <= 30L) {
            return mappedId;
        }
        for (DishTag tag : canonicalTagMap.values()) {
            if (clean.equals(tag.getTagName())) {
                return tag.getId();
            }
        }
        return 1L; // 保证有效 ID (1..30)
    }

    /**
     * 对清洗后的菜品评价文本进行规范化抽取（双轨真智能体）
     */
    public List<NormalizedTag> normalize(Long dishId, String culinaryText, Integer rating) {
        if (culinaryText == null || culinaryText.isBlank()) {
            return Collections.emptyList();
        }

        // 1. 尝试 LLM 智能体结构化本体对齐
        List<NormalizedTag> llmTags = tryLlmNormalize(culinaryText, rating);
        if (llmTags != null && !llmTags.isEmpty()) {
            return llmTags;
        }

        // 2. 本地真实本体与正则倒排索引兜底
        return fallbackLocalNormalize(dishId, culinaryText, rating);
    }

    private List<NormalizedTag> tryLlmNormalize(String culinaryText, Integer rating) {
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

            String systemPrompt = "你是一个餐饮菜品评价标签本体标准化抽取智能体。请从顾客菜品评语中抽取符合六大维度餐饮本体的规范标签。\n"
                    + "必须严格映射至以下30个规范标签之一（tag_id 必须为 1..30 对应整数）：\n"
                    + "【风味 FLAVOR】: 鲜美可口(1), 咸淡适中(2), 酸甜适口(3), 酱香浓郁(4), 太咸(5), 太淡(6), 油腻(7), 偏甜(8)\n"
                    + "【口感 TEXTURE】: 外酥里嫩(9), 鲜嫩多汁(10), 爽脆可口(11), 软糯香甜(12), 劲道有嚼劲(13), 肉质发柴(14), 软烂无嚼劲(15)\n"
                    + "【辣度 SPICE】: 麻辣鲜香(16), 微辣开胃(17), 不辣清爽(18), 过于辛辣(19), 毫无辣味(20)\n"
                    + "【分量 PORTION】: 分量充足(21), 性价比高(22), 分量偏少(23), 盘大菜少(24)\n"
                    + "【温度 TEMP】: 锅气十足(25), 火候恰当(26), 上菜偏凉(27), 火候过老(28)\n"
                    + "【新鲜度 FRESH】: 食材新鲜(29), 食材不新鲜(30)\n"
                    + "重要规则：准确识别否定语义（如'不太咸'不是太咸，属于咸淡适中(2)；'不油腻'不是油腻；'毫无辣味'是毫无辣味(20)）。\n"
                    + "请以纯 JSON 输出，格式：{\"tags\":[{\"tag_id\":5,\"tag_name\":\"太咸\",\"category\":\"FLAVOR\",\"polarity\":-1,\"confidence\":0.95,\"snippet\":\"稍微有点咸\"}]}";

            Map<String, Object> body = new HashMap<>();
            body.put("model", config.getModel() != null && !config.getModel().isBlank() ? config.getModel() : "qwen-flash");
            body.put("messages", List.of(
                    Map.of("role", "system", "content", systemPrompt),
                    Map.of("role", "user", "content", culinaryText)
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
                            JsonNode tagsNode = json.path("tags");
                            if (tagsNode.isArray() && tagsNode.size() > 0) {
                                List<NormalizedTag> result = new ArrayList<>();
                                for (JsonNode item : tagsNode) {
                                    String tagName = item.path("tag_name").asText("");
                                    Long tagId = item.has("tag_id") && item.path("tag_id").asLong() > 0
                                            ? item.path("tag_id").asLong()
                                            : null;
                                    if (tagId == null || tagId < 1L || tagId > 30L) {
                                        tagId = resolveTagId(tagName);
                                    }
                                    DishTag canonical = canonicalTagMap.get(tagId);
                                    String category = canonical != null ? canonical.getCategory() : item.path("category").asText("FLAVOR");
                                    int polarity = canonical != null ? canonical.getPolarity() : item.path("polarity").asInt(1);
                                    String finalTagName = !tagName.isBlank() ? tagName : (canonical != null ? canonical.getTagName() : "鲜美可口");
                                    double confidence = item.path("confidence").asDouble(0.95);
                                    String snippet = item.path("snippet").asText(finalTagName);

                                    result.add(NormalizedTag.builder()
                                            .tagId(tagId)
                                            .tagName(finalTagName)
                                            .category(category)
                                            .polarity(polarity)
                                            .confidence(Math.max(0.1, Math.min(1.0, confidence)))
                                            .snippet(snippet)
                                            .build());
                                }
                                if (!result.isEmpty()) {
                                    return result;
                                }
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.warn("[AgentA2] LLM tag normalization timed out or degraded: {}, falling back to local ontology", e.getMessage());
        }
        return null;
    }

    private List<NormalizedTag> fallbackLocalNormalize(Long dishId, String culinaryText, Integer rating) {
        Map<String, NormalizedTag> extracted = new LinkedHashMap<>();

        for (TagRule rule : rules) {
            Matcher m = rule.pattern().matcher(culinaryText);
            if (m.find()) {
                String snippet = m.group(0);

                // 双向否定词前置检查
                int matchStart = m.start();
                if (matchStart > 0 && !snippet.startsWith("不") && !snippet.startsWith("没")
                        && !snippet.startsWith("毫无") && !snippet.startsWith("假")) {
                    // 回看前 1~5 个字符检测否定前缀（如 "不", "没", "不太", "不是很", "并不", "不算", "不会", "没有", "没那么", "算不上", "谈不上", "没有一点", "绝不"）
                    String prefix = culinaryText.substring(Math.max(0, matchStart - 5), matchStart);
                    String p = prefix.stripTrailing();
                    boolean isNegated = p.endsWith("不") || p.endsWith("没")
                            || p.endsWith("不太") || p.endsWith("不是很") || p.endsWith("并不")
                            || p.endsWith("不算") || p.endsWith("不会") || p.endsWith("没有")
                            || p.endsWith("没那么") || p.endsWith("算不上") || p.endsWith("谈不上")
                            || p.endsWith("没有一点") || p.endsWith("绝不");

                    if (isNegated) {
                        // 若正向标签被否定（例如 "不新鲜"、"不嫩"、"不脆"），跳过正向规则
                        if (rule.polarity() == 1) {
                            continue;
                        }
                        // 若负向标签被否定（例如 "不太咸"、"不是很辣"、"不柴"、"不油腻"），跳过负向惩罚
                        if (rule.polarity() == -1) {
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

                // 确保 tagId 100% 映射到真实本体数据库 ID，彻底杜绝哈希虚拟 ID
                Long tagId = rule.canonicalTagId();
                DishTag cachedTag = tagCache.get(rule.tagName());
                if (cachedTag != null && cachedTag.getId() != null) {
                    tagId = cachedTag.getId();
                }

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
