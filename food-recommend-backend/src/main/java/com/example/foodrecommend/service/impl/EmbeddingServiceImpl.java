package com.example.foodrecommend.service.impl;

import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.config.AiModelConfig;
import com.example.foodrecommend.service.EmbeddingService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import okhttp3.*;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmbeddingServiceImpl implements EmbeddingService {

    private final AiModelConfig aiModelConfig;
    private final ObjectMapper objectMapper;
    private final OkHttpClient httpClient;

    /** DashScope 偶发 TLS/连接抖动（如 "Remote host terminated the handshake"）时的快速有界重试。 */
    private static final int MAX_ATTEMPTS = 3;

    @Override
    public List<Float> getEmbedding(String text) {
        AiModelConfig.ModelProperties config = aiModelConfig.getEmbedding();

        IOException lastIo = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                return callOnce(text, config);
            } catch (BusinessException e) {
                // HTTP/业务语义错误（如 401、参数错误、空向量）重试无意义，直接抛出
                throw e;
            } catch (IOException e) {
                // 网络/TLS 抖动：SSLHandshakeException、连接重置、读写超时等，退避后重试
                lastIo = e;
                log.warn("Embedding 调用失败(第 {}/{} 次): {}", attempt, MAX_ATTEMPTS, e.getMessage());
                if (attempt < MAX_ATTEMPTS) {
                    try {
                        Thread.sleep(300L * attempt);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        }
        log.error("Embedding API {} 次调用均失败", MAX_ATTEMPTS, lastIo);
        throw new BusinessException("Embedding 生成失败: "
                + (lastIo != null ? lastIo.getMessage() : "网络不可用"));
    }

    /** 单次调用；网络/IO 异常向上抛出交由 {@link #getEmbedding} 重试，语义错误抛 BusinessException 不重试。 */
    private List<Float> callOnce(String text, AiModelConfig.ModelProperties config) throws IOException {
        Map<String, Object> requestMap = new HashMap<>();
        requestMap.put("model", config.getModel());
        requestMap.put("input", text);

        Request request = new Request.Builder()
                .url(config.getBaseUrl() + "/embeddings")
                .addHeader("Authorization", "Bearer " + config.getApiKey())
                .addHeader("Content-Type", "application/json")
                .post(RequestBody.create(objectMapper.writeValueAsString(requestMap),
                        MediaType.parse("application/json")))
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                throw new BusinessException("Embedding API 调用失败: " + response.code());
            }

            JsonNode root = objectMapper.readTree(response.body().string());
            JsonNode data = root.path("data");
            // HTTP 200 + body 级错误时没有 data 数组，get(0) 返回 null 会 NPE
            if (!data.isArray() || data.isEmpty()) {
                String apiErr = root.path("error").path("message").asText("");
                throw new BusinessException("Embedding API 返回异常"
                        + (apiErr.isEmpty() ? "" : ": " + apiErr));
            }
            JsonNode embeddingArray = data.get(0).path("embedding");

            List<Float> embedding = new ArrayList<>();
            for (JsonNode node : embeddingArray) {
                embedding.add(node.floatValue());
            }
            // 空向量写进 Qdrant 会在后续检索时才暴露问题，这里直接失败以便定位
            if (embedding.isEmpty()) {
                throw new BusinessException("Embedding API 返回空向量");
            }
            return embedding;
        }
    }
}
