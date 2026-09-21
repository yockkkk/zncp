package com.example.foodrecommend.agent.bi.fc;

import com.example.foodrecommend.config.AiModelConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * DeepSeek Chat 薄客户端（BI 智能体 FC 循环专用）。
 * 复用 AiRerankServiceImpl 验证过的调用模式：JSON mode + baseUrl 回退 + Key 判空。
 * Key 缺失 / 超时 / 非 200 / 空回包 → 抛 BiAgentUnavailableException（诚实降级，不伪造）。
 * 类刻意保持可继承：单测通过子类覆写 chat() 注入脚本化假响应。
 */
@Slf4j
@Component
public class DeepSeekChatClient {

    private final OkHttpClient baseClient;
    private final AiModelConfig aiModelConfig;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public DeepSeekChatClient(OkHttpClient baseClient, AiModelConfig aiModelConfig) {
        this.baseClient = baseClient;
        this.aiModelConfig = aiModelConfig;
    }

    /**
     * 发起一轮 chat 请求（强制 JSON 输出），返回模型 content 文本。
     */
    public String chat(List<Map<String, String>> messages) {
        AiModelConfig.Bi cfg = aiModelConfig != null ? aiModelConfig.getBi() : null;
        if (cfg == null || !cfg.isEnabled()) {
            throw new BiAgentUnavailableException("BI 智能体未启用（ai.bi.enabled=false）");
        }
        if (cfg.getApiKey() == null || cfg.getApiKey().trim().isEmpty()) {
            throw new BiAgentUnavailableException("DEEPSEEK_API_KEY 未配置，BI 智能体无法工作");
        }

        Map<String, Object> body = new java.util.HashMap<>();
        body.put("model", cfg.getModel() != null ? cfg.getModel() : "deepseek-flash");
        body.put("messages", messages);
        body.put("max_tokens", 2000);
        body.put("temperature", 0.2);
        body.put("response_format", Map.of("type", "json_object"));

        String baseUrl = (cfg.getBaseUrl() != null && !cfg.getBaseUrl().trim().isEmpty())
                ? cfg.getBaseUrl() : "https://api.deepseek.com";

        OkHttpClient client = baseClient.newBuilder()
                .callTimeout(cfg.getTimeoutMs() > 0 ? cfg.getTimeoutMs() : 20000, TimeUnit.MILLISECONDS)
                .build();

        Request request = new Request.Builder()
                .url(baseUrl + "/chat/completions")
                .addHeader("Authorization", "Bearer " + cfg.getApiKey())
                .addHeader("Content-Type", "application/json")
                .post(RequestBody.create(json(body), MediaType.parse("application/json")))
                .build();

        long t0 = System.currentTimeMillis();
        try (Response response = client.newCall(request).execute()) {
            long cost = System.currentTimeMillis() - t0;
            if (!response.isSuccessful() || response.body() == null) {
                int code = response.code();
                log.warn("BI 智能体模型调用非成功响应 code={} cost={}ms", code, cost);
                throw new BiAgentUnavailableException("模型服务返回异常（HTTP " + code + "）");
            }
            String responseBody = response.body().string();
            com.fasterxml.jackson.databind.JsonNode root = objectMapper.readTree(responseBody);
            com.fasterxml.jackson.databind.JsonNode choices = root.path("choices");
            if (!choices.isArray() || choices.isEmpty()) {
                throw new BiAgentUnavailableException("模型返回结构缺少 choices");
            }
            String content = choices.get(0).path("message").path("content").asText("");
            if (content == null || content.trim().isEmpty()) {
                throw new BiAgentUnavailableException("模型返回空内容 (finish_reason="
                        + choices.get(0).path("finish_reason").asText("") + ")");
            }
            log.info("BI Copilot LLM 轮次调用成功 len={} cost={}ms", content.length(), System.currentTimeMillis() - t0);
            return content;
        } catch (BiAgentUnavailableException e) {
            throw e;
        } catch (java.net.SocketTimeoutException e) {
            throw new BiAgentUnavailableException("模型服务超时（>" + cfg.getTimeoutMs() + "ms）", e);
        } catch (Exception e) {
            throw new BiAgentUnavailableException("模型服务调用失败: " + e.getMessage(), e);
        }
    }

    private String json(Object o) {
        try {
            return objectMapper.writeValueAsString(o);
        } catch (Exception e) {
            throw new BiAgentUnavailableException("请求体序列化失败", e);
        }
    }
}
