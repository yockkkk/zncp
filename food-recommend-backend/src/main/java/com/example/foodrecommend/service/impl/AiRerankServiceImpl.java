package com.example.foodrecommend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.config.AiModelConfig;
import com.example.foodrecommend.dto.DishScriptDTO;
import com.example.foodrecommend.dto.RecommendDishDTO;
import com.example.foodrecommend.dto.RerankResultDTO;
import com.example.foodrecommend.dto.UserProfileDTO;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.entity.PromptTemplate;
import com.example.foodrecommend.mapper.DishMapper;
import com.example.foodrecommend.mapper.PromptTemplateMapper;
import com.example.foodrecommend.service.AiRerankService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import okhttp3.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.*;

@Slf4j
@Service
public class AiRerankServiceImpl implements AiRerankService {

    private final AiModelConfig aiModelConfig;
    private final PromptTemplateMapper promptTemplateMapper;
    private final ObjectMapper objectMapper;
    private final OkHttpClient httpClient;
    private final DishMapper dishMapper;

    @Autowired
    public AiRerankServiceImpl(AiModelConfig aiModelConfig,
                               PromptTemplateMapper promptTemplateMapper,
                               ObjectMapper objectMapper,
                               OkHttpClient httpClient,
                               @Autowired(required = false) DishMapper dishMapper) {
        this.aiModelConfig = aiModelConfig;
        this.promptTemplateMapper = promptTemplateMapper;
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
        this.httpClient = httpClient;
        this.dishMapper = dishMapper;
    }

    public AiRerankServiceImpl(AiModelConfig aiModelConfig,
                               PromptTemplateMapper promptTemplateMapper,
                               ObjectMapper objectMapper,
                               OkHttpClient httpClient) {
        this(aiModelConfig, promptTemplateMapper, objectMapper, httpClient, null);
    }

    private volatile String cachedRerankPrompt;

    private static final String DEFAULT_RERANK_PROMPT =
        "你是一个智能餐饮推荐专家。根据用餐画像（可能是多位顾客的组合）对候选菜品重排序并组合配菜，同时为服务员生成推荐话术。\\n"
        + "规则：\\n"
        + "1. 只能从候选菜品中选择，不允许编造数据库中不存在的菜品。\\n"
        + "2. 推荐的菜品数量应大致匹配用餐人数（1人点1-2道，2人点2-3道，3-4人点4-5道，5人以上点6-8道），并在满足核心需求的基础上再多推1-2道评分不错的备选菜，方便顾客从推荐里勾选采纳。若画像中没有明确人数，默认推荐4-5道。\\n"
        + "3. 必须绝对遵守每一位顾客的避忌限制（忌口/不吃、过敏源、疾病禁忌、习惯等）。如果某道菜包含某位顾客避忌的成分，决不能推荐给该顾客（在 suitableFor 中剔除该顾客）；如果某道菜对整桌人都存在严重过敏隐患，应剔除该菜。\\n"
        + "4. 匹配每位顾客的口味偏好（如：爱吃酸、爱吃麻、不爱甜、喜欢嫩、要下饭、要清淡等）。\\n"
        + "5. 悄悄优先推荐高毛利率菜品（grossMargin较高的菜品，例如饮品、甜点或特色高毛利菜，通常 >= 0.70），但确保整体荤素与口味搭配合理，不着痕迹，不让顾客反感。\\n"
        + "6. 对于每一道推荐的菜品，必须输出 suitableFor 字段，填入适合享用该菜品的顾客姓名列表（例如：[\\\"顾客A\\\", \\\"顾客C\\\"]），若都适合则填入所有顾客姓名或[\\\"全体顾客\\\"]。\\n"
        + "7. 同时为服务员生成推荐话术：openingScript 是简短的整桌开场推荐（30-60字，亲切自然），dishScripts 数组里每道菜对应一段 script（20-50字，突出口味/卖点，避免重复 reason）。\\n"
        + "8. 输出必须是 JSON 格式，不要加任何解释文字。\\n\\n"
        + "用户画像：\\n{{userProfile}}\\n\\n"
        + "候选菜品（含毛利率 grossMargin）：\\n{{candidateDishes}}\\n\\n"
        + "输出格式为：\\n"
        + "{\\n"
        + "  \\\"summary\\\": \\\"整体平衡配菜说明\\\",\\n"
        + "  \\\"openingScript\\\": \\\"服务员对整桌的开场推荐话术\\\",\\n"
        + "  \\\"recommendations\\\": [\\n"
        + "    {\\n"
        + "      \\\"dishId\\\": 1,\\n"
        + "      \\\"name\\\": \\\"菜品名称\\\",\\n"
        + "      \\\"rank\\\": 1,\\n"
        + "      \\\"score\\\": 95,\\n"
        + "      \\\"suitableFor\\\": [\\\"顾客A\\\", \\\"顾客C\\\"],\\n"
        + "      \\\"reason\\\": \\\"推荐理由\\\",\\n"
        + "      \\\"nutritionComment\\\": \\\"营养评价\\\",\\n"
        + "      \\\"costPerformanceComment\\\": \\\"性价比评价\\\"\\n"
        + "    }\\n"
        + "  ],\\n"
        + "  \\\"dishScripts\\\": [\\n"
        + "    { \\\"dishId\\\": 1, \\\"dishName\\\": \\\"菜品名称\\\", \\\"script\\\": \\\"针对该菜的服务员推荐话术\\\" }\\n"
        + "  ]\\n"
        + "}";

    private String getRerankPrompt() {
        if (cachedRerankPrompt != null) return cachedRerankPrompt;
        synchronized (this) {
            if (cachedRerankPrompt != null) return cachedRerankPrompt;
            try {
                PromptTemplate t = promptTemplateMapper.selectOne(
                        new LambdaQueryWrapper<PromptTemplate>()
                                .eq(PromptTemplate::getCode, "RERANK_DISH_RECOMMEND")
                                .eq(PromptTemplate::getStatus, 1));
                if (t != null && t.getContent() != null && !t.getContent().isEmpty()) {
                    if (!t.getContent().contains("openingScript") || !t.getContent().contains("suitableFor")) {
                        t.setContent(DEFAULT_RERANK_PROMPT);
                        promptTemplateMapper.updateById(t);
                        log.info("检测到旧版重排序提示词，已自动更新为新版（合并话术）");
                    }
                    cachedRerankPrompt = t.getContent();
                    log.info("重排序提示词已从数据库加载");
                    return cachedRerankPrompt;
                }
            } catch (Exception e) {
                log.warn("从数据库加载重排序提示词失败，使用默认提示词: {}", e.getMessage());
            }
            log.info("使用默认重排序提示词");
            return DEFAULT_RERANK_PROMPT;
        }
    }

    public RerankResultDTO buildRuleBasedFallback(List<Dish> candidateDishes, UserProfileDTO profile) {
        try {
            List<Dish> candidates = candidateDishes != null ? new ArrayList<>(candidateDishes) : new ArrayList<>();
            if (candidates.isEmpty() && dishMapper != null) {
                try {
                    List<Dish> fromDb = dishMapper.selectList(new LambdaQueryWrapper<Dish>()
                            .eq(Dish::getStatus, 1)
                            .gt(Dish::getStock, 0)
                            .orderByDesc(Dish::getSales)
                            .last("LIMIT 5"));
                    if (fromDb != null && !fromDb.isEmpty()) {
                        candidates.addAll(fromDb);
                    }
                } catch (Exception e) {
                    log.warn("从数据库查询兜底候选菜品失败: {}", e.getMessage());
                }
            }

            if (candidates.isEmpty()) {
                RerankResultDTO emptyResult = new RerankResultDTO();
                emptyResult.setSummary("为您优选了以下菜品");
                emptyResult.setOpeningScript("您好，为您优选了以下招牌菜品，请您过目。");
                emptyResult.setRecommendations(new ArrayList<>());
                emptyResult.setDishScripts(new ArrayList<>());
                return emptyResult;
            }

            // 优先过滤出可售菜品（状态正常且库存充足）
            List<Dish> available = new ArrayList<>();
            for (Dish dish : candidates) {
                if (dish != null && (dish.getStatus() == null || dish.getStatus() == 1)
                        && (dish.getStock() == null || dish.getStock() > 0)) {
                    available.add(dish);
                }
            }
            if (available.isEmpty()) {
                available = new ArrayList<>(candidates);
            }

            // 按 sales 降序, grossMargin 降序排序
            available.sort((d1, d2) -> {
                int s1 = d1.getSales() != null ? d1.getSales() : 0;
                int s2 = d2.getSales() != null ? d2.getSales() : 0;
                if (s1 != s2) {
                    return Integer.compare(s2, s1);
                }
                double m1 = d1.getGrossMargin() != null ? d1.getGrossMargin().doubleValue() : 0.60;
                double m2 = d2.getGrossMargin() != null ? d2.getGrossMargin().doubleValue() : 0.60;
                return Double.compare(m2, m1);
            });

            int topN = 4;
            if (profile != null && profile.getPeopleCount() != null) {
                int peopleCount = profile.getPeopleCount();
                if (peopleCount <= 1) {
                    topN = 2;
                } else if (peopleCount == 2) {
                    topN = 3;
                } else if (peopleCount <= 4) {
                    topN = 4;
                } else {
                    topN = Math.min(6, 4 + (peopleCount - 4));
                }
            }
            int count = Math.min(topN, available.size());

            List<RecommendDishDTO> recommendations = new ArrayList<>();
            List<DishScriptDTO> dishScripts = new ArrayList<>();

            for (int i = 0; i < count; i++) {
                Dish dish = available.get(i);
                int rank = i + 1;
                int score = Math.max(70, 95 - i * 3);

                RecommendDishDTO dto = new RecommendDishDTO();
                dto.setDishId(dish.getId());
                dto.setName(dish.getName());
                dto.setPrice(dish.getPrice());
                dto.setCalories(dish.getCalories());
                dto.setProtein(dish.getProtein());
                dto.setImageUrl(dish.getImageUrl());
                dto.setRank(rank);
                dto.setScore(score);
                dto.setReason("本店热销招牌，精选口碑推荐");
                dto.setNutritionComment("营养均衡");
                dto.setCostPerformanceComment("人气招牌");
                dto.setSuitableFor(List.of("全体顾客"));
                recommendations.add(dto);

                DishScriptDTO script = new DishScriptDTO();
                script.setDishId(dish.getId());
                script.setDishName(dish.getName());
                script.setScript("这道" + dish.getName() + "是本店招牌，口感出众，非常推荐您品尝。");
                dishScripts.add(script);
            }

            RerankResultDTO result = new RerankResultDTO();
            result.setSummary("为您优选了以下菜品");
            result.setOpeningScript("您好，为您优选了以下招牌菜品，请您过目。");
            result.setRecommendations(recommendations);
            result.setDishScripts(dishScripts);
            return result;
        } catch (Exception e) {
            log.error("构建规则推荐兜底异常: {}", e.getMessage(), e);
            RerankResultDTO safe = new RerankResultDTO();
            safe.setSummary("为您优选了以下菜品");
            safe.setOpeningScript("您好，为您优选了以下招牌菜品，请您过目。");
            safe.setRecommendations(new ArrayList<>());
            safe.setDishScripts(new ArrayList<>());
            return safe;
        }
    }

    @Override
    public RerankResultDTO rerank(UserProfileDTO profile, List<Dish> candidateDishes, String remark) {
        AiModelConfig.ModelProperties config = aiModelConfig != null ? aiModelConfig.getRerank() : null;
        if (config == null || config.getApiKey() == null || config.getApiKey().trim().isEmpty()) {
            log.warn("DeepSeek API Key 未配置或为空，平滑降级为规则推荐兜底");
            return buildRuleBasedFallback(candidateDishes, profile);
        }

        try {
            String promptTemplate = getRerankPrompt();
            String userProfileStr = objectMapper.writeValueAsString(profile);

            List<Map<String, Object>> dishList = new ArrayList<>();
            if (candidateDishes != null) {
                for (Dish dish : candidateDishes) {
                    Map<String, Object> dishMap = new LinkedHashMap<>();
                    dishMap.put("dishId", dish.getId());
                    dishMap.put("name", dish.getName());
                    dishMap.put("category", dish.getCategory());
                    dishMap.put("price", dish.getPrice());
                    dishMap.put("calories", dish.getCalories());
                    dishMap.put("protein", dish.getProtein());
                    dishMap.put("taste", dish.getTaste());
                    dishMap.put("grossMargin", dish.getGrossMargin() != null ? dish.getGrossMargin().doubleValue() : 0.60);
                    dishList.add(dishMap);
                }
            }
            String candidateDishesStr = objectMapper.writeValueAsString(dishList);

            String remarkSection = (remark != null && !remark.trim().isEmpty())
                    ? "\n\n用户特别备注（最高优先级，必须优先满足）：" + remark.trim()
                    : "";

            String prompt = promptTemplate
                    .replace("{{userProfile}}", userProfileStr + remarkSection)
                    .replace("{{candidateDishes}}", candidateDishesStr);

            Map<String, Object> body = new HashMap<>();
            body.put("model", config.getModel());
            body.put("messages", List.of(Map.of("role", "user", "content", prompt)));
            body.put("max_tokens", config.getMaxTokens());
            body.put("temperature", 0.5);
            // deepseek-chat / deepseek-v4-pro 都支持 JSON 模式。显式开启后
            // message.content 本身就是可直接解析的 JSON，避免推理模型把
            // 思考过程写进 content 导致 extractJson 取到不可解析的内容。
            body.put("response_format", Map.of("type", "json_object"));
            // 关闭思维链（实测开启时 reasoning 消耗 2200~2900 token、耗时 10~15s，关闭后 0.7s）。
            // 排序是确定性任务，不需要推理。
            body.put("thinking", Map.of("type", "disabled"));

            String baseUrl = (config.getBaseUrl() != null && !config.getBaseUrl().trim().isEmpty())
                    ? config.getBaseUrl()
                    : "https://api.deepseek.com";

            Request request = new Request.Builder()
                    .url(baseUrl + "/chat/completions")
                    .addHeader("Authorization", "Bearer " + config.getApiKey())
                    .addHeader("Content-Type", "application/json")
                    .post(RequestBody.create(objectMapper.writeValueAsString(body),
                            MediaType.parse("application/json")))
                    .build();

            try (Response response = httpClient.newCall(request).execute()) {
                if (!response.isSuccessful() || response.body() == null) {
                    log.warn("重排序模型调用非成功响应 (code={})，平滑降级为规则推荐兜底", response != null ? response.code() : "unknown");
                    return buildRuleBasedFallback(candidateDishes, profile);
                }

                String responseBody = response.body().string();
                log.info("重排序模型返回长度: {}", responseBody.length());
                JsonNode root = objectMapper.readTree(responseBody);
                JsonNode choices = root.path("choices");
                if (!choices.isArray() || choices.size() == 0) {
                    log.warn("重排序模型返回结构缺少 choices，降级为规则推荐兜底");
                    return buildRuleBasedFallback(candidateDishes, profile);
                }
                String content = choices.get(0).path("message").path("content").asText();
                log.info("Rerank LLM raw content (len={}): {}", content.length(), content.length() > 500 ? content.substring(0, 500) + "...[truncated]" : content);

                if ((content == null || content.isEmpty()) && !choices.get(0).path("message").path("reasoning_content").isMissingNode()) {
                    content = choices.get(0).path("message").path("reasoning_content").asText();
                    log.info("从 reasoning_content 提取内容, 长度: {}", content.length());
                }

                if (content == null || content.isEmpty()) {
                    String finishReason = choices.get(0).path("finish_reason").asText();
                    log.warn("重排序模型空内容, finish_reason={}, usage={}, 降级为规则推荐兜底", finishReason, root.path("usage").toString());
                    return buildRuleBasedFallback(candidateDishes, profile);
                }

                String jsonStr = extractJson(content);
                log.info("Extracted jsonStr to parse: {}", jsonStr);
                List<RecommendDishDTO> results;
                String summary;
                String openingScript = null;
                List<DishScriptDTO> dishScripts = null;

                try {
                    JsonNode resultNode = objectMapper.readTree(jsonStr);
                    summary = resultNode.path("summary").asText("");
                    openingScript = resultNode.path("openingScript").asText(null);
                    results = readRecommendations(resultNode);
                    JsonNode dishScriptsNode = resultNode.path("dishScripts");
                    if (!dishScriptsNode.isMissingNode() && dishScriptsNode.isArray()) {
                        dishScripts = objectMapper.readValue(
                                dishScriptsNode.toString(),
                                new TypeReference<List<DishScriptDTO>>() {}
                        );
                    }
                } catch (Exception parseEx) {
                    log.warn("JSON完整解析失败，尝试截断恢复: {}", parseEx.getMessage());
                    // 尝试从截断的JSON中恢复已解析的菜品
                    String repaired = repairTruncatedJson(jsonStr);
                    JsonNode resultNode = objectMapper.readTree(repaired);
                    summary = resultNode.path("summary").asText("");
                    openingScript = resultNode.path("openingScript").asText(null);
                    results = readRecommendations(resultNode);
                    JsonNode dishScriptsNode = resultNode.path("dishScripts");
                    if (!dishScriptsNode.isMissingNode() && dishScriptsNode.isArray()) {
                        try {
                            dishScripts = objectMapper.readValue(
                                    dishScriptsNode.toString(),
                                    new TypeReference<List<DishScriptDTO>>() {}
                            );
                        } catch (Exception ignore) {
                            // 截断时 dishScripts 可能缺失，话术可由 Agent5 兜底
                        }
                    }
                    log.info("截断恢复成功，解析出 {} 条推荐", results.size());
                }

                Map<Long, Dish> dishMap = new HashMap<>();
                if (candidateDishes != null) {
                    for (Dish dish : candidateDishes) {
                        dishMap.put(dish.getId(), dish);
                    }
                }

                // ---- 成员断言 D ⊆ S (P0) ----------------------------------------
                // 生成层不保证输出是候选集的子集：模型可能编造 dishId、编造菜名、或
                // 返回已售罄/已下架的菜（stock 与 status 都不在下发的 8 个字段里，
                // 模型原理上无法自查）。这里在信任模型输出之前强制求交。
                int rejectedUnknownId = 0, rejectedNameMismatch = 0, rejectedUnavailable = 0;
                Iterator<RecommendDishDTO> it = results.iterator();
                while (it.hasNext()) {
                    RecommendDishDTO dto = it.next();
                    Dish dish = dto.getDishId() != null ? dishMap.get(dto.getDishId()) : null;
                    if (dish == null) {
                        // 不在候选集 S 中：幻觉菜品
                        log.warn("成员断言拦截-dishId 不在候选集: dishId={}, name={}", dto.getDishId(), dto.getName());
                        rejectedUnknownId++;
                        it.remove();
                        continue;
                    }
                    if (dto.getName() != null && !dto.getName().equals(dish.getName())) {
                        // id 存在但名称被篡改/编造，以权威菜单为准直接拒绝
                        log.warn("成员断言拦截-菜名与候选集不一致: dishId={}, 模型={}, 菜单={}",
                                dto.getDishId(), dto.getName(), dish.getName());
                        rejectedNameMismatch++;
                        it.remove();
                        continue;
                    }
                    if (dish.getStatus() == null || dish.getStatus() != 1
                            || dish.getStock() == null || dish.getStock() <= 0) {
                        // 候选集构建后库存/上架状态可能已变化，成单前复核
                        log.warn("成员断言拦截-菜品不可售: dishId={}, status={}, stock={}",
                                dto.getDishId(), dish.getStatus(), dish.getStock());
                        rejectedUnavailable++;
                        it.remove();
                    }
                }
                if (rejectedUnknownId + rejectedNameMismatch + rejectedUnavailable > 0) {
                    log.warn("成员断言 D⊆S 生效: 未知id={} 菜名不符={} 不可售={}",
                            rejectedUnknownId, rejectedNameMismatch, rejectedUnavailable);
                }

                for (RecommendDishDTO dto : results) {
                    Dish dish = dishMap.get(dto.getDishId());
                    if (dish != null) {
                        dto.setImageUrl(dish.getImageUrl());
                        if (dto.getPrice() == null) dto.setPrice(dish.getPrice());
                        if (dto.getCalories() == null) dto.setCalories(dish.getCalories());
                        if (dto.getProtein() == null) dto.setProtein(dish.getProtein());
                    }
                }

                // 兜底也必须留在候选集内：从 S 补齐，而不是放回被拒绝的模型输出
                List<RecommendDishDTO> verified = new ArrayList<>(results);
                results.removeIf(dto -> dto.getScore() != null && dto.getScore() < 60);
                if (results.isEmpty() && !verified.isEmpty()) {
                    log.warn("重排序结果全部低于阈值，回退取已验证的前 3 条");
                    verified.sort((a, b) -> {
                        int sa = a.getScore() != null ? a.getScore() : 0;
                        int sb2 = b.getScore() != null ? b.getScore() : 0;
                        return Integer.compare(sb2, sa);
                    });
                    results = new ArrayList<>(verified.subList(0, Math.min(3, verified.size())));
                }
                if (results.isEmpty()) {
                    // 模型输出被断言全部拒绝：退回规则推荐兜底。
                    log.warn("模型输出被成员断言全部拒绝，转入规则推荐兜底");
                    return buildRuleBasedFallback(candidateDishes, profile);
                }

                RerankResultDTO result = new RerankResultDTO();
                result.setSummary(summary != null && !summary.isEmpty() ? summary : "为您优选了以下菜品");
                result.setRecommendations(results);
                result.setOpeningScript(openingScript != null ? openingScript : "您好，为您优选了以下招牌菜品，请您过目。");
                result.setDishScripts(dishScripts != null ? dishScripts : new ArrayList<>());
                return result;
            }
        } catch (Exception e) {
            log.warn("重排序模型调用或解析异常，平滑降级为规则推荐兜底: {}", e.getMessage(), e);
            return buildRuleBasedFallback(candidateDishes, profile);
        }
    }

    /**
     * 安全读取 recommendations 数组。
     * 模型可能返回错误的键名、null、或截断后缺失该字段；此时返回空列表交由
     * 候选集兜底逻辑处理，而不是抛异常让整个推荐请求 500。
     */
    private List<RecommendDishDTO> readRecommendations(JsonNode resultNode) throws Exception {
        JsonNode node = resultNode.path("recommendations");
        if (!node.isArray() || node.isEmpty()) {
            log.warn("模型返回缺少可用的 recommendations 数组，转入兜底逻辑");
            return new ArrayList<>();
        }
        return objectMapper.readValue(node.toString(), new TypeReference<List<RecommendDishDTO>>() {});
    }

    /**
     * 修复被截断的 JSON：保留最后一个完整闭合的容器，再按嵌套顺序补全括号。
     *
     * 关键点：截断响应里最有价值的是已经完整生成的那几道菜，必须保住。
     * 因此扫描时记录"最后一次干净闭合"的位置与当时的括号栈，截断到该位置后
     * 按 LIFO 逆序补全——而不是先补全部 '}' 再补全部 ']'（会产生 }}] 这种非法序列）。
     * 字符串内的括号与转义字符不参与计数。
     */
    private String repairTruncatedJson(String json) {
        if (json == null || json.isEmpty()) return "{}";

        Deque<Character> stack = new ArrayDeque<>();
        boolean inString = false;
        int bestCut = -1;
        String bestStack = null;

        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);

            if (inString) {
                if (c == '\\') { i++; continue; }   // 整体跳过被转义的字符
                if (c == '"') inString = false;
                continue;
            }
            if (c == '"') { inString = true; continue; }

            if (c == '{' || c == '[') {
                stack.push(c);
            } else if (c == '}' || c == ']') {
                char open = (c == '}') ? '{' : '[';
                if (!stack.isEmpty() && stack.peek() == open) {
                    stack.pop();
                    // 此处容器干净闭合：截断到这里一定是合法前缀，
                    // 剩余栈内容即为需要补全的括号。
                    bestCut = i + 1;
                    StringBuilder rem = new StringBuilder();
                    for (char open2 : stack) rem.append(open2);   // 栈顶 -> 栈底
                    bestStack = rem.toString();
                }
                // 多余的闭合括号：忽略
            }
        }

        if (stack.isEmpty() && !inString) return json;   // 本来就是平衡的
        if (bestCut < 0) return "{}";                    // 没有任何可挽救的完整内容

        StringBuilder out = new StringBuilder(json.substring(0, bestCut));
        for (int i = 0; i < bestStack.length(); i++) {
            out.append(bestStack.charAt(i) == '{' ? '}' : ']');
        }
        return out.toString();
    }

    private String extractJson(String text) {
        text = text.trim();
        if (text.startsWith("```")) {
            int start = text.indexOf("\n");
            int end = text.lastIndexOf("```");
            if (start >= 0 && end > start) {
                text = text.substring(start + 1, end);
            }
        }
        int braceStart = text.indexOf("{");
        int braceEnd = text.lastIndexOf("}");
        if (braceStart >= 0 && braceEnd > braceStart) {
            return text.substring(braceStart, braceEnd + 1);
        }
        return text;
    }
}
