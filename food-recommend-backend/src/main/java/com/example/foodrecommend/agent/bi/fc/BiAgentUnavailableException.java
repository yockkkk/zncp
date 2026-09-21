package com.example.foodrecommend.agent.bi.fc;

/**
 * BI 智能体不可用异常（LLM Key 缺失 / 调用超时 / 服务异常 / 轮次熔断）。
 * 项目红线：降级必须诚实，严禁用模板/规则伪装成智能回答（假成功比报错更危险）。
 */
public class BiAgentUnavailableException extends RuntimeException {
    public BiAgentUnavailableException(String message) {
        super(message);
    }

    public BiAgentUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
