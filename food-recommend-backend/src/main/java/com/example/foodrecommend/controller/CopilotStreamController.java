package com.example.foodrecommend.controller;

import com.example.foodrecommend.agent.bi.fc.BiAgentOrchestrator;
import com.example.foodrecommend.agent.waiter.fc.WaiterAgentOrchestrator;
import com.example.foodrecommend.common.Result;
import com.example.foodrecommend.dto.copilot.OwnerCopilotChatRequest;
import com.example.foodrecommend.dto.copilot.OwnerCopilotChatResponse;
import com.example.foodrecommend.dto.copilot.ThoughtStepVO;
import com.example.foodrecommend.dto.copilot.WaiterCopilotCommandRequest;
import com.example.foodrecommend.dto.copilot.WaiterCopilotCommandResponse;
import com.example.foodrecommend.security.UserPrincipal;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 智能体 SSE 流式对话控制器。
 * 帧协议（借鉴 aichat 模板）：event: thought（每轮工具调用，整帧实时）/ message（最终回答整帧）/ done（完整载荷）/ error。
 * 旧非流式端点保留：小程序、集成测试与前端降级路径仍在使用。
 */
@Slf4j
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class CopilotStreamController {

    private final BiAgentOrchestrator biAgentOrchestrator;
    private final WaiterAgentOrchestrator waiterAgentOrchestrator;
    private final ObjectMapper om = new ObjectMapper();

    /** FC 循环最坏 8 轮 × 20s ≈ 160s，SSE 超时留余量；Nginx read_timeout 300s 兜底 */
    private static final long SSE_TIMEOUT_MS = 180_000L;

    /** 独立线程池：SSE 回调不能占用 Tomcat 请求线程（ emitter 在请求线程返回后才持续推送） */
    private final ExecutorService sseExecutor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "copilot-sse");
        t.setDaemon(true);
        return t;
    });

    @Tag(name = "店主-智能决策Copilot")
    @Operation(summary = "店主智能决策对话（SSE 流式）", description = "帧序：N×thought → message → done；异常推 error 帧")
    @PostMapping(value = "/owner/copilot/chat/stream")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public SseEmitter chatStream(@Valid @RequestBody OwnerCopilotChatRequest request) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        sseExecutor.submit(() -> {
            try {
                biAgentOrchestrator.run(request, new BiAgentOrchestrator.StreamListener() {
                    @Override
                    public void onThought(ThoughtStepVO step) {
                        send(emitter, "thought", step);
                    }

                    @Override
                    public void onMessage(String narrative) {
                        send(emitter, "message", narrative);
                    }

                    @Override
                    public void onComplete(OwnerCopilotChatResponse resp) {
                        complete(emitter, resp);
                    }

                    @Override
                    public void onError(String message) {
                        send(emitter, "error", message);
                        emitter.complete();
                    }
                });
            } catch (Throwable t) {
                log.error("BI Copilot SSE 处理异常", t);
                send(emitter, "error", t.getMessage() != null ? t.getMessage() : "智能决策助手处理异常");
                emitter.complete();
            }
        });
        return emitter;
    }

    @Tag(name = "服务员-智能副驾")
    @Operation(summary = "服务员智能副驾指令（SSE 流式）", description = "帧序：N×thought → message → done；异常推 error 帧")
    @PostMapping(value = "/waiter/copilot/command/stream")
    @PreAuthorize("hasAnyRole('WAITER', 'OWNER', 'ADMIN')")
    public SseEmitter commandStream(@Valid @RequestBody WaiterCopilotCommandRequest request,
                                    @AuthenticationPrincipal UserPrincipal principal) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        sseExecutor.submit(() -> {
            try {
                waiterAgentOrchestrator.run(request, principal, new WaiterAgentOrchestrator.StreamListener() {
                    @Override
                    public void onThought(ThoughtStepVO step) {
                        send(emitter, "thought", step);
                    }

                    @Override
                    public void onMessage(String reply) {
                        send(emitter, "message", reply);
                    }

                    @Override
                    public void onComplete(WaiterCopilotCommandResponse resp) {
                        complete(emitter, resp);
                    }

                    @Override
                    public void onError(String message) {
                        send(emitter, "error", message);
                        emitter.complete();
                    }
                });
            } catch (Throwable t) {
                log.error("Waiter Copilot SSE 处理异常", t);
                send(emitter, "error", t.getMessage() != null ? t.getMessage() : "服务员智能副驾处理异常");
                emitter.complete();
            }
        });
        return emitter;
    }

    private void send(SseEmitter emitter, String event, Object data) {
        try {
            emitter.send(SseEmitter.event().name(event).data(toJson(data), MediaType.APPLICATION_JSON));
        } catch (Exception e) {
            log.warn("SSE 帧发送失败（event={}）: {}", event, e.getMessage());
        }
    }

    private void complete(SseEmitter emitter, Object resp) {
        try {
            send(emitter, "done", resp);
            emitter.complete();
        } catch (Exception e) {
            try { emitter.completeWithError(e); } catch (Exception ignored) {}
        }
    }

    private String toJson(Object data) {
        try {
            // 字符串载荷包一层 JSON 引号，避免裸换行破坏 SSE 帧结构
            return om.writeValueAsString(data);
        } catch (Exception e) {
            return "\"序列化失败\"";
        }
    }
}
