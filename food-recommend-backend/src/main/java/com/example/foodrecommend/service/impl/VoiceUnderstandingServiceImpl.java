package com.example.foodrecommend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.config.AiModelConfig;
import com.example.foodrecommend.dto.TagInputDTO;
import com.example.foodrecommend.entity.PromptTemplate;
import com.example.foodrecommend.mapper.PromptTemplateMapper;
import com.example.foodrecommend.service.VoiceUnderstandingService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import okhttp3.*;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * Agent 0 实现: 语音理解
 * 用 LLM 将自然语言口语提取为结构化 TagInputDTO
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VoiceUnderstandingServiceImpl implements VoiceUnderstandingService {

    private final AiModelConfig aiModelConfig;
    private final PromptTemplateMapper promptTemplateMapper;
    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public TagInputDTO parseVoiceText(String voiceText) {
        if (voiceText == null || voiceText.trim().isEmpty()) {
            return null;
        }

        List<AiModelConfig.ModelProperties> candidateConfigs = new ArrayList<>();
        if (hasKey(aiModelConfig.getParse())) candidateConfigs.add(aiModelConfig.getParse());
        if (hasKey(aiModelConfig.getRerank())) candidateConfigs.add(aiModelConfig.getRerank());
        if (hasKey(aiModelConfig.getScript())) candidateConfigs.add(aiModelConfig.getScript());

        PromptTemplate template = promptTemplateMapper.selectOne(
                new LambdaQueryWrapper<PromptTemplate>()
                        .eq(PromptTemplate::getCode, "VOICE_UNDERSTAND")
                        .eq(PromptTemplate::getStatus, 1)
        );

        if (template != null) {
            String prompt = template.getContent().replace("{{voiceText}}", voiceText);
            for (AiModelConfig.ModelProperties config : candidateConfigs) {
                try {
                    TagInputDTO result = callLlmForVoice(config, prompt, voiceText);
                    if (result != null) {
                        return result;
                    }
                } catch (Exception e) {
                    log.warn("语音理解模型[{}]调用失败: {}, 尝试下一模型或兜底", config.getModel(), e.getMessage());
                }
            }
        }

        // LLM 均不可用或网络受限时，触发本地关键词规则兜底，确保顾客输入永远不报错
        return fallbackParseVoiceText(voiceText);
    }

    private boolean hasKey(AiModelConfig.ModelProperties props) {
        return props != null && props.getApiKey() != null && !props.getApiKey().trim().isEmpty();
    }

    private TagInputDTO callLlmForVoice(AiModelConfig.ModelProperties config, String prompt, String voiceText) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("model", config.getModel());
        body.put("messages", List.of(Map.of("role", "user", "content", prompt)));
        body.put("max_tokens", config.getMaxTokens() > 0 ? config.getMaxTokens() : 800);
        body.put("temperature", 0.3);
        body.put("response_format", Map.of("type", "json_object"));
        // 关闭思维链。deepseek-flash 默认会先产出大量 reasoning_content：
        // 实测同一请求开启时 completion=2978（其中 reasoning=2904）、耗时 14.49s；
        // 显式关闭后 completion=73、耗时 0.71s。本任务是确定性的标签抽取，不需要推理。
        body.put("thinking", Map.of("type", "disabled"));

        log.info("Agent0-语音理解: 使用模型 [{}] 解析, len={}", config.getModel(), voiceText.length());

        Request request = new Request.Builder()
                .url(config.getBaseUrl() + "/chat/completions")
                .addHeader("Authorization", "Bearer " + config.getApiKey())
                .addHeader("Content-Type", "application/json")
                .post(RequestBody.create(objectMapper.writeValueAsString(body),
                        MediaType.parse("application/json")))
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                log.warn("语音理解模型 [{}] 返回错误码 code={}", config.getModel(), response.code());
                return null;
            }

            JsonNode root = objectMapper.readTree(response.body().string());
            JsonNode choices = root.path("choices");
            if (!choices.isArray() || choices.size() == 0) {
                return null;
            }
            String content = choices.get(0).path("message").path("content").asText();
            if (content.isEmpty()) {
                content = choices.get(0).path("message").path("reasoning_content").asText();
            }
            if (content.isEmpty()) {
                return null;
            }

            String jsonStr = extractJson(content);
            TagInputDTO tags = objectMapper.readValue(jsonStr, TagInputDTO.class);
            log.info("Agent0-语音理解完成: peopleCount={}, scene={}", tags.getPeopleCount(), tags.getDiningScene());
            return tags;
        }
    }

    /**
     * 规则兜底解析：当所有 LLM 均不可用时保障系统高可用
     */
    private TagInputDTO fallbackParseVoiceText(String voiceText) {
        log.info("Agent0-触发规则兜底提取偏好: {}", voiceText);
        TagInputDTO dto = new TagInputDTO();
        String lower = voiceText.toLowerCase();

        // 提取人数
        if (lower.contains("一人") || lower.contains("1人") || lower.contains("自己") || lower.contains("一个人")) {
            dto.setPeopleCount("1");
        } else if (lower.contains("二人") || lower.contains("两人") || lower.contains("2人") || lower.contains("双人")) {
            dto.setPeopleCount("2");
        } else if (lower.contains("三人") || lower.contains("3人") || lower.contains("三个人")) {
            dto.setPeopleCount("3");
        } else if (lower.contains("四人") || lower.contains("4人") || lower.contains("四个人")) {
            dto.setPeopleCount("4");
        } else if (lower.contains("五人") || lower.contains("5人")) {
            dto.setPeopleCount("5");
        } else if (lower.contains("六人") || lower.contains("6人")) {
            dto.setPeopleCount("6");
        }

        // 预算
        if (lower.contains("实惠") || lower.contains("便宜") || lower.contains("性价比") || lower.contains("低预算") || lower.contains("学生")) {
            dto.setBudgetLevel("低");
        } else if (lower.contains("高端") || lower.contains("贵") || lower.contains("商务") || lower.contains("宴请")) {
            dto.setBudgetLevel("高");
        } else if (lower.contains("中等") || lower.contains("适中")) {
            dto.setBudgetLevel("中等");
        }

        // 口味
        List<String> tastes = new ArrayList<>();
        if (lower.contains("清淡") || lower.contains("不油腻") || lower.contains("原汁原味")) tastes.add("清淡");
        if (lower.contains("酸辣")) tastes.add("酸辣");
        else if (lower.contains("辣") && !lower.contains("不吃辣") && !lower.contains("不要辣") && !lower.contains("免辣") && !lower.contains("微辣")) tastes.add("麻辣");
        if (lower.contains("微辣")) tastes.add("微辣");
        if (lower.contains("酸甜") || lower.contains("甜")) tastes.add("酸甜");
        if (lower.contains("咸香")) tastes.add("咸香");
        if (!tastes.isEmpty()) dto.setTastePreferences(tastes);

        // 忌口/不吃
        List<String> avoids = new ArrayList<>();
        if (lower.contains("不要辣") || lower.contains("不吃辣") || lower.contains("免辣") || lower.contains("不辣")) avoids.add("辣");
        if (lower.contains("香菜")) avoids.add("香菜");
        if (lower.contains("葱")) avoids.add("葱");
        if (lower.contains("蒜")) avoids.add("蒜");
        if (lower.contains("羊肉")) avoids.add("羊肉");
        if (lower.contains("猪肉")) avoids.add("猪肉");
        if (lower.contains("海鲜") && (lower.contains("不吃海鲜") || lower.contains("忌海鲜"))) avoids.add("海鲜");
        if (!avoids.isEmpty()) dto.setAvoidIngredients(avoids);

        // 过敏
        List<String> allergens = new ArrayList<>();
        if (lower.contains("花生")) allergens.add("花生");
        if (lower.contains("海鲜过敏") || lower.contains("对海鲜过敏")) allergens.add("海鲜");
        if (lower.contains("芒果")) allergens.add("芒果");
        if (lower.contains("鸡蛋过敏") || lower.contains("蛋类过敏")) allergens.add("鸡蛋");
        if (!allergens.isEmpty()) dto.setAllergens(allergens);

        // 习惯
        List<String> habits = new ArrayList<>();
        if (lower.contains("清真")) habits.add("清真");
        if (lower.contains("素食") || lower.contains("吃素")) habits.add("素食");
        if (lower.contains("减脂") || lower.contains("减肥") || lower.contains("低卡")) habits.add("减脂");
        if (!habits.isEmpty()) dto.setDietLifestyles(habits);

        return dto;
    }

    private String extractJson(String text) {
        text = text.trim();
        if (text.startsWith("```")) {
            int start = text.indexOf("\n");
            int end = text.lastIndexOf("```");
            if (start >= 0 && end > start) {
                text = text.substring(start + 1, end).trim();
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
