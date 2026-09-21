package com.example.foodrecommend.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Data
@Configuration
@ConfigurationProperties(prefix = "ai")
public class AiModelConfig {

    private ModelProperties vision = new ModelProperties();
    private ModelProperties embedding = new ModelProperties();
    private ModelProperties rerank = new ModelProperties();
    private ModelProperties script = new ModelProperties();
    // 语音偏好解析专用快模型：短文本结构化抽取，必须快且不输出思考过程。
    // 未配置时回落 script/rerank。
    private ModelProperties parse = new ModelProperties();
    // 店主 BI Copilot 智能体（Function Calling 工具循环）。
    // 模型只能用 flash 系列（deepseek-flash），用户明确禁用 pro 系列。
    private Bi bi = new Bi();

    @Data
    public static class Bi {
        private String apiKey;
        private String baseUrl = "https://api.deepseek.com";
        private String model = "deepseek-flash";
        private int maxRounds = 8;
        private long timeoutMs = 20000;
        private boolean enabled = true;
    }

    @Data
    public static class ModelProperties {
        private String apiKey;
        private String baseUrl;
        private String model;
        private int dimensions = 1536;
        private int maxTokens = 1500;
    }
}
