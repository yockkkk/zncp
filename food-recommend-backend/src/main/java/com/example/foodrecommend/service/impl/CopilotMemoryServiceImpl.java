package com.example.foodrecommend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.example.foodrecommend.entity.AiConversationMessage;
import com.example.foodrecommend.entity.AiLongTermMemory;
import com.example.foodrecommend.mapper.AiConversationMessageMapper;
import com.example.foodrecommend.mapper.AiLongTermMemoryMapper;
import com.example.foodrecommend.service.CopilotMemoryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 记忆持久化实现：短期会话写 ai_conversation_message（滚动窗口 + 7 天 TTL），
 * 长期摘要 upsert 到 ai_long_term_memory。因表级查询受控、量级极小，无需引入缓存。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CopilotMemoryServiceImpl implements CopilotMemoryService {

    private static final String SYSTEM_ROLE = "system";
    /** 每会话保留的最大消息条数（滚动裁剪上限） */
    private static final int WINDOW_SIZE = 40;
    /** 短期消息保存时长（天） */
    private static final int RETENTION_DAYS = 7;

    private final AiConversationMessageMapper messageMapper;
    private final AiLongTermMemoryMapper longTermMapper;

    @Override
    public List<Map<String, String>> loadMessages(String agentType, String conversationId, int limit) {
        if (conversationId == null || conversationId.trim().isEmpty()) {
            return List.of();
        }
        List<AiConversationMessage> rows = messageMapper.selectList(new LambdaQueryWrapper<AiConversationMessage>()
                .eq(AiConversationMessage::getAgentType, agentType)
                .eq(AiConversationMessage::getConversationId, conversationId)
                .ge(AiConversationMessage::getCreateTime, LocalDateTime.now().minusDays(RETENTION_DAYS))
                .orderByAsc(AiConversationMessage::getId));

        List<AiConversationMessage> window = rows;
        if (rows.size() > limit && limit > 0) {
            window = rows.subList(rows.size() - limit, rows.size());
        }
        List<Map<String, String>> result = new ArrayList<>();
        for (AiConversationMessage m : window) {
            Map<String, String> e = new LinkedHashMap<>();
            e.put("role", m.getRole());
            e.put("content", m.getContent());
            e.put("_ts", String.valueOf(m.getId() == null ? 0L : m.getId()));
            result.add(e);
        }
        return result;
    }

    @Override
    @Transactional
    public void saveMessages(String agentType, String conversationId, Long storeId, List<Map<String, String>> messages) {
        if (conversationId == null || conversationId.trim().isEmpty() || messages == null || messages.isEmpty()) {
            return;
        }
        Long sid = storeId != null ? storeId : 1L;
        // 先清空该会话旧有持久化消息，再整体重写，避免重复累积（历史即窗口，无需增量合并）。
        messageMapper.delete(new LambdaQueryWrapper<AiConversationMessage>()
                .eq(AiConversationMessage::getAgentType, agentType)
                .eq(AiConversationMessage::getConversationId, conversationId));

        List<AiConversationMessage> toInsert = new ArrayList<>();
        for (Map<String, String> m : messages) {
            String role = m.get("role");
            if (SYSTEM_ROLE.equals(role)) continue;
            String content = m.get("content");
            if (content == null || content.isBlank()) continue;
            AiConversationMessage row = new AiConversationMessage();
            row.setConversationId(conversationId);
            row.setAgentType(agentType);
            row.setStoreId(sid);
            row.setRole(role);
            row.setContent(content);
            toInsert.add(row);
        }
        if (toInsert.isEmpty()) return;

        // 逐条插入后按窗口裁剪（保留最新 WINDOW_SIZE 条）。
        for (AiConversationMessage row : toInsert) {
            messageMapper.insert(row);
        }
        List<AiConversationMessage> all = messageMapper.selectList(new LambdaQueryWrapper<AiConversationMessage>()
                .eq(AiConversationMessage::getAgentType, agentType)
                .eq(AiConversationMessage::getConversationId, conversationId)
                .orderByDesc(AiConversationMessage::getId));
        if (all.size() > WINDOW_SIZE) {
            List<Long> keep = new ArrayList<>();
            for (int i = 0; i < WINDOW_SIZE; i++) {
                keep.add(all.get(i).getId());
            }
            messageMapper.delete(new LambdaQueryWrapper<AiConversationMessage>()
                    .eq(AiConversationMessage::getAgentType, agentType)
                    .eq(AiConversationMessage::getConversationId, conversationId)
                    .notIn(AiConversationMessage::getId, keep));
        }
    }

    @Override
    public String loadLongTermMemory(String agentType, Long storeId) {
        AiLongTermMemory m = findLongTerm(agentType, storeId);
        return m != null && m.getContent() != null ? m.getContent() : "";
    }

    @Override
    public void updateLongTermMemory(String agentType, Long storeId, String content) {
        AiLongTermMemory record = findLongTerm(agentType, storeId);
        if (record == null) {
            record = new AiLongTermMemory();
            record.setAgentType(agentType);
            record.setStoreId(storeId != null ? storeId : 1L);
            record.setMemoryKey("default");
            record.setContent(content == null ? "" : content);
            longTermMapper.insert(record);
        } else {
            longTermMapper.update(null, new LambdaUpdateWrapper<AiLongTermMemory>()
                    .eq(AiLongTermMemory::getId, record.getId())
                    .set(AiLongTermMemory::getContent, content == null ? "" : content));
        }
    }

    @Override
    public void appendLongTermMemory(String agentType, Long storeId, String extra, int maxLen) {
        if (extra == null || extra.isBlank()) return;
        String existing = loadLongTermMemory(agentType, storeId);
        String combined = existing.isBlank() ? extra : existing + "\n" + extra;
        if (combined.length() > maxLen) {
            combined = combined.substring(combined.length() - maxLen);
        }
        updateLongTermMemory(agentType, storeId, combined);
    }

    private AiLongTermMemory findLongTerm(String agentType, Long storeId) {
        return longTermMapper.selectOne(new LambdaQueryWrapper<AiLongTermMemory>()
                .eq(AiLongTermMemory::getAgentType, agentType)
                .eq(AiLongTermMemory::getStoreId, storeId != null ? storeId : 1L)
                .eq(AiLongTermMemory::getMemoryKey, "default")
                .last("LIMIT 1"));
    }
}