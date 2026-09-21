package com.example.foodrecommend.service;

import com.example.foodrecommend.mapper.AiConversationMessageMapper;
import com.example.foodrecommend.mapper.AiLongTermMemoryMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.jdbc.Sql;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CopilotMemoryService H2 集成测试：短期会话持久化（滚动窗口）+ 长期记忆 upsert/追加。
 */
@SpringBootTest
@Sql("classpath:db/schema.sql")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:copilot_mem_test;MODE=MySQL;DATABASE_TO_UPPER=false;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.sql.init.mode=never",
        "privacy.crypto.secret=it-privacy-secret-at-least-32-bytes",
        "customer.rate-limit.daily-ai-limit=50",
        "jwt.secret=test-secret-for-jwt-provider-at-least-32-bytes",
        "jwt.expiration=86400000"
})
class CopilotMemoryServiceTest {

    @Autowired
    private CopilotMemoryService memoryService;
    @Autowired
    private AiConversationMessageMapper messageMapper;
    @Autowired
    private AiLongTermMemoryMapper longTermMapper;

    @Test
    @DisplayName("会话消息持久化与回读：写 user/assistant，忽略 system，按时间回读")
    void testSaveAndLoadMessages() {
        String convId = "mem_conv_001";

        List<Map<String, String>> msgs = new ArrayList<>();
        msgs.add(Map.of("role", "system", "content", "系统提示不落库"));
        msgs.add(Map.of("role", "user", "content", "第一问"));
        msgs.add(Map.of("role", "assistant", "content", "第一答"));
        memoryService.saveMessages("bi", convId, 1L, msgs);

        List<Map<String, String>> loaded = memoryService.loadMessages("bi", convId, 10);
        assertThat(loaded).hasSize(2);
        assertThat(loaded.get(0)).containsEntry("role", "user").containsValue("第一问");
        assertThat(loaded.get(1)).containsEntry("role", "assistant").containsValue("第一答");
    }

    @Test
    @DisplayName("加载 limit 生效：只回读最近 N 条")
    void testLimitWindow() {
        String convId = "mem_conv_002";
        List<Map<String, String>> msgs = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            msgs.add(Map.of("role", "user", "content", "Q" + i));
            msgs.add(Map.of("role", "assistant", "content", "A" + i));
        }
        memoryService.saveMessages("bi", convId, 1L, msgs);

        List<Map<String, String>> limited = memoryService.loadMessages("bi", convId, 4);
        assertThat(limited).hasSize(4);
        assertThat(limited.get(3).get("content")).isEqualTo("A5");
    }

    @Test
    @DisplayName("长期记忆 upsert 与追加：重复 key 不产生双记录，内容累计并被截断")
    void testLongTermMemoryAppendAndUpsert() {
        memoryService.updateLongTermMemory("bi", 1L, "店主关注日营业额。");
        assertThat(memoryService.loadLongTermMemory("bi", 1L)).contains("日营业额");
        assertThat(longTermMapper.selectCount(null)).isEqualTo(1L);

        memoryService.appendLongTermMemory("bi", 1L, "店主偏好柱状图。", 200);
        String content = memoryService.loadLongTermMemory("bi", 1L);
        assertThat(content).contains("日营业额").contains("柱状图");
        assertThat(longTermMapper.selectCount(null)).isEqualTo(1L);

        // 截断生效
        memoryService.appendLongTermMemory("waiter", 1L, "x".repeat(500), 100);
        assertThat(memoryService.loadLongTermMemory("waiter", 1L).length()).isEqualTo(100);
    }

    @Test
    @DisplayName("agent_type 隔离：waiter 与 bi 记忆互不串扰")
    void testAgentTypeIsolation() {
        memoryService.updateLongTermMemory("bi", 1L, "BI记忆");
        memoryService.updateLongTermMemory("waiter", 1L, "服务员记忆");
        assertThat(memoryService.loadLongTermMemory("bi", 1L)).isEqualTo("BI记忆");
        assertThat(memoryService.loadLongTermMemory("waiter", 1L)).isEqualTo("服务员记忆");

        // 会话消息同样隔离
        List<Map<String, String>> bi = List.of(Map.of("role", "user", "content", "bi问题"));
        memoryService.saveMessages("bi", "shared_conv", 1L, bi);
        assertThat(memoryService.loadMessages("waiter", "shared_conv", 10)).isEmpty();
        assertThat(memoryService.loadMessages("bi", "shared_conv", 10)).hasSize(1);
    }
}