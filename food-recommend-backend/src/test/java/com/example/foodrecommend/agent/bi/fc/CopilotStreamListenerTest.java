package com.example.foodrecommend.agent.bi.fc;

import com.example.foodrecommend.agent.waiter.fc.WaiterAgentOrchestrator;
import com.example.foodrecommend.config.AiModelConfig;
import com.example.foodrecommend.dto.copilot.OwnerCopilotChatRequest;
import com.example.foodrecommend.dto.copilot.OwnerCopilotChatResponse;
import com.example.foodrecommend.dto.copilot.ThoughtStepVO;
import com.example.foodrecommend.dto.copilot.WaiterCopilotCommandRequest;
import com.example.foodrecommend.dto.copilot.WaiterCopilotCommandResponse;
import com.example.foodrecommend.mapper.DataAnalyticsMapper;
import com.example.foodrecommend.mapper.DishMapper;
import com.example.foodrecommend.mapper.StoreTableMapper;
import com.example.foodrecommend.mapper.UserMapper;
import com.example.foodrecommend.mapper.WaiterNotificationEventMapper;
import com.example.foodrecommend.security.UserPrincipal;
import com.example.foodrecommend.service.CopilotMemoryService;
import com.example.foodrecommend.service.OwnerBiToolRegistry;
import com.example.foodrecommend.service.TableService;
import com.example.foodrecommend.service.WaiterCopilotService;
import com.example.foodrecommend.service.WaiterNotificationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * SSE 流式回调序测试：脚本化假 LLM 驱动，断言 StreamListener 帧序
 * N×thought → message → done 与帧载荷完整性（旧 run 签名行为不受影响）。
 */
class CopilotStreamListenerTest {

    static class ScriptedClient extends DeepSeekChatClient {
        final Deque<String> script = new ArrayDeque<>();

        ScriptedClient() {
            super(new OkHttpClient(), new AiModelConfig());
        }

        @Override
        public String chat(List<Map<String, String>> messages) {
            String next = script.poll();
            if (next == null) {
                throw new BiAgentUnavailableException("脚本耗尽");
            }
            return next;
        }
    }

    /** 帧收集器：记录事件顺序（同时实现 BI 与 Waiter 两个 StreamListener） */
    static class RecordingListener implements BiAgentOrchestrator.StreamListener, WaiterAgentOrchestrator.StreamListener {
        final List<String> events = new ArrayList<>();
        final List<ThoughtStepVO> thoughts = new ArrayList<>();
        String message;
        OwnerCopilotChatResponse done;
        WaiterCopilotCommandResponse waiterDone;

        @Override
        public void onThought(ThoughtStepVO step) {
            events.add("thought:" + step.getTitle());
            thoughts.add(step);
        }

        @Override
        public void onMessage(String narrative) {
            events.add("message");
            this.message = narrative;
        }

        @Override
        public void onComplete(OwnerCopilotChatResponse resp) {
            events.add("done");
            this.done = resp;
        }

        @Override
        public void onError(String m) {
            events.add("error");
        }

        @Override
        public void onComplete(WaiterCopilotCommandResponse resp) {
            events.add("done");
            this.waiterDone = resp;
        }
    }

    private ScriptedClient chatClient;
    private BiAgentOrchestrator biOrchestrator;
    private WaiterAgentOrchestrator waiterOrchestrator;

    @BeforeEach
    void setUp() {
        chatClient = new ScriptedClient();
        DishMapper dishMapper = mock(DishMapper.class);
        UserMapper userMapper = mock(UserMapper.class);
        OwnerBiToolRegistry registry = mock(OwnerBiToolRegistry.class);
        DataAnalyticsMapper dataMapper = mock(DataAnalyticsMapper.class);
        BiAgentContext context = new BiAgentContext(dishMapper, userMapper, registry);
        biOrchestrator = new BiAgentOrchestrator(chatClient, context, registry, dataMapper,
                dishMapper, userMapper, new AiModelConfig(), mock(TableService.class), memoryStub(),
                mock(com.example.foodrecommend.service.CopilotActionService.class));

        WaiterCopilotService waiterCopilotService = mock(WaiterCopilotService.class);
        waiterOrchestrator = new WaiterAgentOrchestrator(chatClient, memoryStub(), new AiModelConfig(),
                waiterCopilotService, mock(WaiterNotificationService.class),
                mock(StoreTableMapper.class), mock(WaiterNotificationEventMapper.class));
    }

    private CopilotMemoryService memoryStub() {
        return new CopilotMemoryService() {
            @Override
            public List<Map<String, String>> loadMessages(String agentType, String conversationId, int limit) {
                return List.of();
            }

            @Override
            public void saveMessages(String agentType, String conversationId, Long storeId,
                                     List<Map<String, String>> messages) {
            }

            @Override
            public String loadLongTermMemory(String agentType, Long storeId) {
                return "";
            }

            @Override
            public void updateLongTermMemory(String agentType, Long storeId, String content) {
            }

            @Override
            public void appendLongTermMemory(String agentType, Long storeId, String extra, int maxLen) {
            }
        };
    }

    @Test
    @DisplayName("BI 流式帧序：工具轮 thought → 最终 thought → message → done，载荷完整")
    void testBiStreamEventOrder() {
        chatClient.script.add("{\"thought\":\"先查菜品\",\"tool\":\"search_dishes\",\"arguments\":{\"keyword\":\"小炒肉\"}}");
        chatClient.script.add("{\"thought\":\"汇总作答\",\"tool\":\"reply_directly\",\"arguments\":{\"narrative\":\"结论：小炒肉在售。\"}}");

        RecordingListener listener = new RecordingListener();
        OwnerCopilotChatRequest req = OwnerCopilotChatRequest.builder()
                .message("小炒肉还有吗").storeId(1L).build();
        OwnerCopilotChatResponse resp = biOrchestrator.run(req, listener);

        assertThat(listener.events).containsExactly(
                "thought:调用工具: search_dishes",
                "thought:综合研判与最终回答",
                "message",
                "done");
        assertThat(listener.message).isEqualTo("结论：小炒肉在售。");
        assertThat(listener.done).isSameAs(resp);
        assertThat(listener.done.getNarrative()).isEqualTo("结论：小炒肉在售。");
        assertThat(listener.done.getThoughtSteps()).hasSize(2);
    }

    @Test
    @DisplayName("BI 旧签名（无 listener）行为不变，不触发任何回调")
    void testBiLegacySignatureNoCallback() {
        chatClient.script.add("{\"thought\":\"直接答\",\"tool\":\"reply_directly\",\"arguments\":{\"narrative\":\"OK\"}}");
        OwnerCopilotChatRequest req = OwnerCopilotChatRequest.builder()
                .message("在吗").storeId(1L).build();
        OwnerCopilotChatResponse resp = biOrchestrator.run(req);
        assertThat(resp.getNarrative()).isEqualTo("OK");
    }

    @Test
    @DisplayName("Waiter 流式帧序：工具 thought → message → done；降级路径走 message+done 而非 error")
    void testWaiterStreamEventOrderAndFallback() {
        // 1) 正常路径：换桌工具 → 最终回答
        chatClient.script.add("{\"thought\":\"执行换桌\",\"tool\":\"transfer_table\",\"arguments\":{\"from_table\":\"A01\",\"to_table\":\"A02\"}}");
        chatClient.script.add("{\"thought\":\"告知\",\"tool\":\"reply_directly\",\"arguments\":{\"narrative\":\"已换桌。\"}}");
        // 2) 降级路径：脚本耗尽 → BiAgentUnavailableException
        RecordingListener l1 = new RecordingListener();
        WaiterCopilotCommandRequest req = WaiterCopilotCommandRequest.builder()
                .storeId(1L).commandText("把A01换到A02").build();
        WaiterCopilotCommandResponse resp = waiterOrchestrator.run(req,
                new UserPrincipal(2L, "阿强", "WAITER"), l1);
        assertThat(l1.events).containsExactly(
                "thought:执行操作: transfer_table",
                "thought:综合研判并组织回答",
                "message",
                "done");
        assertThat(l1.message).isEqualTo("已换桌。");
        assertThat(resp.getReply()).isEqualTo("已换桌。");

        // 降级：脚本耗尽 → 诚实降级 response 经 message+done 帧下发（前端不至于挂死在 loading）
        RecordingListener l2 = new RecordingListener();
        WaiterCopilotCommandResponse fallback = waiterOrchestrator.run(
                WaiterCopilotCommandRequest.builder().storeId(1L).commandText("查询桌台").build(),
                new UserPrincipal(2L, "阿强", "WAITER"), l2);
        assertThat(l2.events).containsExactly("message", "done");
        assertThat(l2.message).contains("暂时不可用");
        assertThat(fallback.getIntent()).isEqualTo("OUT_OF_SCOPE_FALLBACK");
    }

    @Test
    @DisplayName("OM 序列化 narrative 含换行也能安全成帧（JSON 字符串转义）")
    void testNarrativeJsonEscaping() throws Exception {
        String narrative = "第一行\n第二行\"引号\"";
        String frame = new ObjectMapper().writeValueAsString(narrative);
        assertThat(frame).doesNotContain("\n");
        assertThat(new ObjectMapper().readValue(frame, String.class)).isEqualTo(narrative);
    }
}
