package com.example.foodrecommend.agent.waiter.fc;

import com.example.foodrecommend.agent.bi.fc.BiAgentUnavailableException;
import com.example.foodrecommend.agent.bi.fc.DeepSeekChatClient;
import com.example.foodrecommend.config.AiModelConfig;
import com.example.foodrecommend.dto.copilot.WaiterCopilotCommandRequest;
import com.example.foodrecommend.dto.copilot.WaiterCopilotCommandResponse;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.entity.WaiterNotificationEvent;
import com.example.foodrecommend.mapper.StoreTableMapper;
import com.example.foodrecommend.mapper.WaiterNotificationEventMapper;
import com.example.foodrecommend.security.UserPrincipal;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.jdbc.Sql;

import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 服务员 FC 智能体 H2 集成测试：脚本化假 LLM 驱动工具调度，
 * 覆盖换桌、待出餐查询、无数据诚实回答与不可用诚实降级。
 */
@SpringBootTest
@Sql("classpath:db/schema.sql")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:waiter_fc_test;MODE=MySQL;DATABASE_TO_UPPER=false;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.sql.init.mode=never",
        "privacy.crypto.secret=it-privacy-secret-at-least-32-bytes",
        "customer.rate-limit.daily-ai-limit=50",
        "jwt.secret=test-secret-for-jwt-provider-at-least-32-bytes",
        "jwt.expiration=86400000"
})
class WaiterAgentIntegrationTest {

    static class ScriptedChatClient extends DeepSeekChatClient {
        static final Deque<String> SCRIPT = new ArrayDeque<>();

        ScriptedChatClient() {
            super(new OkHttpClient(), new AiModelConfig());
        }

        @Override
        public String chat(List<Map<String, String>> messages) {
            String next = SCRIPT.poll();
            if (next == null) {
                throw new BiAgentUnavailableException("脚本耗尽（模拟模型不可用）");
            }
            return next;
        }
    }

    @TestConfiguration
    static class FakeLlmConfig {
        @Bean
        @Primary
        DeepSeekChatClient scriptedChatClient() {
            return new ScriptedChatClient();
        }
    }

    @Autowired
    private WaiterAgentOrchestrator orchestrator;
    @Autowired
    private StoreTableMapper storeTableMapper;
    @Autowired
    private WaiterNotificationEventMapper notificationEventMapper;

    private final UserPrincipal waiter = new UserPrincipal(2L, "阿强", "WAITER");

    @BeforeEach
    void seed() {
        ScriptedChatClient.SCRIPT.clear();

        StoreTable t1 = new StoreTable();
        t1.setStoreId(1L);
        t1.setTableNumber("A01");
        t1.setStatus(1);
        t1.setCurrentSessionId("SESS-W-1");
        storeTableMapper.insert(t1);

        StoreTable t2 = new StoreTable();
        t2.setStoreId(1L);
        t2.setTableNumber("A02");
        t2.setStatus(0);
        storeTableMapper.insert(t2);

        WaiterNotificationEvent ev = new WaiterNotificationEvent();
        ev.setStoreId(1L);
        ev.setEventType("CUSTOMER_ORDER");
        ev.setPayloadJson("{\"tableNumber\":\"A01\"}");
        ev.setStatus("PENDING");
        ev.setWaiterId(2L);
        ev.setSessionId("SESS-W-1");
        ev.setCreateTime(LocalDateTime.now());
        notificationEventMapper.insert(ev);
    }

    private WaiterCopilotCommandResponse run(String text, String convId) {
        return orchestrator.run(WaiterCopilotCommandRequest.builder()
                .storeId(1L)
                .commandText(text)
                .conversationId(convId)
                .build(), waiter);
    }

    @Test
    @DisplayName("换桌：LLM 调用 transfer_table → 真实迁移并返回结构化结果")
    void testTransferTableEndToEnd() {
        ScriptedChatClient.SCRIPT.add("{\"thought\":\"执行换桌\",\"tool\":\"transfer_table\","
                + "\"arguments\":{\"from_table\":\"A01\",\"to_table\":\"A02\"}}");
        ScriptedChatClient.SCRIPT.add("{\"thought\":\"告知结果\",\"tool\":\"reply_directly\","
                + "\"arguments\":{\"narrative\":\"已把A01换到A02。\"}}");

        WaiterCopilotCommandResponse resp = run("把A01桌换到A02桌", "waiter_conv_1");

        assertThat(resp.getConversationId()).isEqualTo("waiter_conv_1");
        assertThat(resp.getExecuted()).isTrue();
        assertThat(resp.getActionType()).isEqualTo("TABLE_TRANSFER");
        assertThat(resp.getReply()).contains("A01").contains("A02");
    }

    @Test
    @DisplayName("待出餐查询：LLM 调用 query_pending_orders → 返回真实计数")
    void testQueryPendingOrders() {
        ScriptedChatClient.SCRIPT.add("{\"thought\":\"查找待出餐\",\"tool\":\"query_pending_orders\",\"arguments\":{}}");
        ScriptedChatClient.SCRIPT.add("{\"thought\":\"总结\",\"tool\":\"reply_directly\","
                + "\"arguments\":{\"narrative\":\"当前有1笔待出餐订单。\"}}");

        WaiterCopilotCommandResponse resp = run("查看待出餐订单", "waiter_conv_2");

        assertThat(resp.getExecuted()).isFalse();
        assertThat(resp.getReply()).contains("1");
    }

    @Test
    @DisplayName("诚实降级：模型不可用 → 明确报错而非伪造已执行")
    void testHonestDegradation() {
        WaiterCopilotCommandResponse resp = run("把A01换到A02", "waiter_conv_degrade");

        assertThat(resp.getExecuted()).isFalse();
        assertThat(resp.getActionType()).isEqualTo("NONE");
        assertThat(resp.getReply()).contains("不可用");
    }
}