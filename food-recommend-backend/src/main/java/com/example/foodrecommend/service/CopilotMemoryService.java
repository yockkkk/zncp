package com.example.foodrecommend.service;

import java.util.List;
import java.util.Map;

/**
 * Copilot 智能体记忆服务：短期多轮会话（DB 持久化滚动窗口）+ 跨会话长期记忆摘要（DB）。
 * 双端（bi/waiter）共用，用于让智能体"记得"同一会话上下文与跨会话的长期印象。
 */
public interface CopilotMemoryService {

    /** 读取某会话最近 limit 条非 system 历史消息（返回含 role/content，供装配上下文） */
    List<Map<String, String>> loadMessages(String agentType, String conversationId, int limit);

    /**
     * 持久化本轮消息（只写非 system 的 user/assistant/tool），并按滚动窗口裁剪。
     * messages 中 role=user/assistant/tool 的项先删除同会话旧有同名段再整体落库，避免重复。
     */
    void saveMessages(String agentType, String conversationId, Long storeId, List<Map<String, String>> messages);

    /** 读取某门店/智能体的长期记忆摘要；无则返回空串 */
    String loadLongTermMemory(String agentType, Long storeId);

    /** 覆盖写入长期记忆摘要（upsert） */
    void updateLongTermMemory(String agentType, Long storeId, String content);

    /** 追加式更新长期记忆：在既有摘要后追加新内容并封顶截断 */
    void appendLongTermMemory(String agentType, Long storeId, String extra, int maxLen);
}