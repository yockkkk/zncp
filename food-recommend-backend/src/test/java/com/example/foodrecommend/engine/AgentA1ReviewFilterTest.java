package com.example.foodrecommend.engine;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AgentA1ReviewFilterTest {

    private AgentA1ReviewFilter filter;

    @BeforeEach
    void setUp() {
        filter = new AgentA1ReviewFilter();
    }

    @Test
    @DisplayName("A1-T1: 极短文本与空文本拦截")
    void testShortAndEmptyContent() {
        AgentA1ReviewFilter.FilterResult res1 = filter.filter("");
        assertTrue(res1.isSpam());
        assertEquals("CONTENT_TOO_SHORT", res1.getFilterReason());

        AgentA1ReviewFilter.FilterResult res2 = filter.filter("好");
        assertTrue(res2.isSpam());
        assertEquals("CONTENT_TOO_SHORT", res2.getFilterReason());
    }

    @Test
    @DisplayName("A1-T2: 重复刷屏与纯符号字符拦截")
    void testRepetitionAndSymbols() {
        AgentA1ReviewFilter.FilterResult res1 = filter.filter("哈哈哈哈哈哈哈哈哈哈哈哈哈哈哈哈");
        assertTrue(res1.isSpam());
        assertEquals("REPETITION_SPAM", res1.getFilterReason());

        AgentA1ReviewFilter.FilterResult res2 = filter.filter("？？？！！！！~~~");
        assertTrue(res2.isSpam());
        assertEquals("SYMBOL_GIBBERISH", res2.getFilterReason());
    }

    @Test
    @DisplayName("A1-T3: 广告与非法微商关键词过滤")
    void testSpamKeywords() {
        AgentA1ReviewFilter.FilterResult res = filter.filter("非常推荐，加微信 13800000000 免费领礼品！");
        assertTrue(res.isSpam());
        assertEquals("AD_SPAM_KEYWORD", res.getFilterReason());
    }

    @Test
    @DisplayName("A1-T4: 纯服务/环境抱怨分离过滤（无菜品烹饪反馈）")
    void testServiceOnlySeparation() {
        AgentA1ReviewFilter.FilterResult res = filter.filter("服务员态度太慢了，而且空调太冷，冻得直打哆嗦！");
        assertFalse(res.isSpam());
        assertEquals("SERVICE", res.getFeedbackType());
        assertFalse(res.isHasCulinaryFeedback());
        assertEquals("SERVICE_ONLY_FEEDBACK", res.getFilterReason());
        assertTrue(res.getServiceText().contains("服务员态度太慢了"));
        assertTrue(res.getCleanedCulinaryText().isEmpty());
    }

    @Test
    @DisplayName("A1-T5: 服务与菜品混合反馈精准剥离（HYBRID）")
    void testHybridFeedbackSeparation() {
        AgentA1ReviewFilter.FilterResult res = filter.filter("服务员半天不理人，但是牛肉非常嫩，分量很足，稍微有点偏咸。");
        assertFalse(res.isSpam());
        assertEquals("HYBRID", res.getFeedbackType());
        assertTrue(res.isHasCulinaryFeedback());
        assertNull(res.getFilterReason());

        assertTrue(res.getServiceText().contains("服务员半天不理人"));
        assertTrue(res.getCleanedCulinaryText().contains("牛肉非常嫩"));
        assertTrue(res.getCleanedCulinaryText().contains("稍微有点偏咸"));
    }
}
