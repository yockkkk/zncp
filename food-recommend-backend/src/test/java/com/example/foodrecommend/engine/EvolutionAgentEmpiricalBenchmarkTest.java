package com.example.foodrecommend.engine;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * M3 & R4: 智能体 A1/A2 语义理解、本体合规与鲁棒性基准评测套件
 * 严格验证：
 * 1. A1 复杂口语化评价中服务/环境抱怨的精准剥离
 * 2. A2 六维规范本体对齐，彻底杜绝哈希虚拟 ID（100% 约束于 1..30 真实主键）
 * 3. A2 双向否定语义识别（"不太咸"不赋负分，"不新鲜"不赋正分）
 * 4. 20+ 组真实就餐评语对抗基准数据集验证
 */
class EvolutionAgentEmpiricalBenchmarkTest {

    private AgentA1ReviewFilter agentA1;
    private AgentA2TagNormalizer agentA2;

    @BeforeEach
    void setUp() {
        agentA1 = new AgentA1ReviewFilter();
        agentA2 = new AgentA2TagNormalizer();
        agentA2.initOntologyRules();
    }

    @Test
    @DisplayName("BENCH-01: A1 混合就餐反馈中精准剥离服务抱怨并保留菜品正文")
    void testA1HybridSeparation() {
        String input = "服务员态度太慢了，催了好几次都不理人，而且包厢空调太冷，但是酸菜鱼非常鲜嫩多汁，分量很足，刚出锅热气腾腾！";
        AgentA1ReviewFilter.FilterResult res = agentA1.filter(input);

        assertNotNull(res);
        assertFalse(res.isSpam());
        assertEquals("HYBRID", res.getFeedbackType());
        assertTrue(res.isHasCulinaryFeedback());
        assertNull(res.getFilterReason());

        // 验证服务与菜品分离
        assertTrue(res.getServiceText().contains("服务员态度太慢了") || res.getServiceText().contains("空调太冷"));
        assertTrue(res.getCleanedCulinaryText().contains("鲜嫩多汁") || res.getCleanedCulinaryText().contains("酸菜鱼"));
    }

    @Test
    @DisplayName("BENCH-02: A1 纯服务/环境抱怨精准标定 SERVICE_ONLY_FEEDBACK")
    void testA1PureServiceSeparation() {
        String input = "前台收银态度极度怠慢，买单等了半小时，桌子地面也脏兮兮的！";
        AgentA1ReviewFilter.FilterResult res = agentA1.filter(input);

        assertNotNull(res);
        assertFalse(res.isSpam());
        assertEquals("SERVICE", res.getFeedbackType());
        assertFalse(res.isHasCulinaryFeedback());
        assertEquals("SERVICE_ONLY_FEEDBACK", res.getFilterReason());
        assertTrue(res.getCleanedCulinaryText().isEmpty());
    }

    @Test
    @DisplayName("BENCH-03: A2 抽取的所有 tagId 必须 100% 属于真实本体(1..30)，彻底消除虚拟哈希ID")
    void testA2CanonicalTagIdIntegrity() {
        String culinaryText = "小炒黄牛肉鲜嫩入味，微辣开胃，锅气十足现炒现出，分量很实惠，食材特别新鲜，外酥里嫩！";
        List<AgentA2TagNormalizer.NormalizedTag> tags = agentA2.normalize(1L, culinaryText, 5);

        assertNotNull(tags);
        assertFalse(tags.isEmpty(), "必须成功抽取标签");
        assertTrue(tags.size() >= 4, "预期抽取至少4个维度的标签");

        for (AgentA2TagNormalizer.NormalizedTag tag : tags) {
            assertNotNull(tag.getTagId(), "tagId 不能为空");
            assertTrue(tag.getTagId() >= 1L && tag.getTagId() <= 30L,
                    "tagId 必须为 1..30 规范主键，严禁出现哈希捏造 ID，当前 tagId=" + tag.getTagId() + ", tagName=" + tag.getTagName());
            assertNotNull(tag.getCategory(), "维度类别不能为空");
            assertTrue(tag.getPolarity() == 1 || tag.getPolarity() == -1, "极性必须为 +1 或 -1");
        }
    }

    @Test
    @DisplayName("BENCH-04: A2 否定词双向语义纠偏（'不太咸'不产生负向偏咸，'不新鲜'不产生正向新鲜）")
    void testA2BidirectionalNegationHandling() {
        // 测试1：正向被否定
        String text1 = "这道清蒸鱼肉一点都不新鲜，闻着有异味。";
        List<AgentA2TagNormalizer.NormalizedTag> tags1 = agentA2.normalize(2L, text1, 1);
        assertFalse(tags1.stream().anyMatch(t -> t.getTagName().equals("食材新鲜")), "否定语境下严禁抽取正向'食材新鲜'");
        assertTrue(tags1.stream().anyMatch(t -> t.getPolarity() == -1 && (t.getTagId() == 30L || t.getTagName().contains("不新鲜"))),
                "必须正确判定为负向食材不新鲜(id=30)");

        // 测试2：负向被否定（'不太咸'、'不油腻'）
        String text2 = "青椒肉丝调味不错，完全不油腻，不太咸，微辣很下饭。";
        List<AgentA2TagNormalizer.NormalizedTag> tags2 = agentA2.normalize(3L, text2, 5);
        assertFalse(tags2.stream().anyMatch(t -> t.getPolarity() == -1 && t.getTagName().contains("咸")),
                "顾客说'不太咸'，绝不能产生负向'太咸(-1)'惩罚！");
        assertFalse(tags2.stream().anyMatch(t -> t.getPolarity() == -1 && t.getTagName().contains("油腻")),
                "顾客说'不油腻'，绝不能产生负向'油腻(-1)'惩罚！");
        assertTrue(tags2.stream().anyMatch(t -> t.getPolarity() == 1 && t.getTagId() == 17L),
                "必须包含微辣开胃(id=17)");
    }

    @Test
    @DisplayName("BENCH-05: 20+ 组真实就餐复杂评语端到端回归评测矩阵")
    void testTwentyRealBenchmarkCases() {
        String[][] benchmarkCases = {
                // {reviewText, expectedFeedbackType, expectedTagCountMin, expectedCanonicalTagId}
                {"脆皮烧肉外酥里嫩，金黄焦脆，肉质多汁嫩滑，超赞！", "CULINARY", "2", "9"},
                {"服务员小哥态度很好，但这盘红烧肉太油了，肥腻得很。", "HYBRID", "1", "7"},
                {"加微信号领取现金红包，点击 http://example.com 免费领", "SPAM", "0", "0"},
                {"菜品毫无辣味，说好的川菜一点辣都没有，假川菜！", "CULINARY", "1", "20"},
                {"份量实在太少了，盘子大菜少，几口就没了，完全不够吃！", "CULINARY", "1", "23"},
                {"刚出锅热气腾腾，锅气十足，食材非常新鲜，原汁原味！", "CULINARY", "2", "25"},
                {"端上来菜都已经放凉了，温吞吞的，口感大打折扣。", "CULINARY", "1", "27"},
                {"师傅火候太大了，焦糊味很重，炒老了咬不动。", "CULINARY", "2", "28"},
                {"大盘鸡微辣适口，面条筋道有嚼劲，Q弹爽滑！", "CULINARY", "2", "13"},
                {"酱香浓郁，醇香扑鼻，下饭一绝，咸淡适中刚好合适。", "CULINARY", "2", "4"},
                {"排队等位等了一个半小时，大堂吵闹得像菜市场！", "SERVICE", "0", "0"},
                {"牛肉太柴了，干硬咬不动，根本没煮烂。", "CULINARY", "1", "14"},
                {"南瓜软糯香甜，软烂入味，口感绝了！", "CULINARY", "1", "12"},
                {"特辣受不了，变态辣辣得嗓子疼，胃都不舒服了。", "CULINARY", "1", "19"},
                {"价格实惠大碗，性价比极高，四个人吃得饱饱的！", "CULINARY", "1", "22"},
                {"糖醋排骨酸甜开胃，酸甜适口，非常正宗！", "CULINARY", "1", "3"},
                {"服务员上菜慢死了催了三次，但剁椒鱼头麻辣鲜香，很下饭。", "HYBRID", "1", "16"},
                {"鱼肉有一股腥味，发酸变质了，很不新鲜。", "CULINARY", "1", "30"},
                {"稍微有点偏淡，没味道，盐放少了一点。", "CULINARY", "1", "6"},
                {"味道刚好，咸淡适中，清爽不腻！", "CULINARY", "1", "2"},
                {"哈哈哈", "SPAM", "0", "0"}
        };

        int passed = 0;
        for (int i = 0; i < benchmarkCases.length; i++) {
            String text = benchmarkCases[i][0];
            String expectedType = benchmarkCases[i][1];
            int expectedMinTags = Integer.parseInt(benchmarkCases[i][2]);
            long expectedTagId = Long.parseLong(benchmarkCases[i][3]);

            AgentA1ReviewFilter.FilterResult fRes = agentA1.filter(text);
            assertEquals(expectedType, fRes.getFeedbackType(), "Case " + (i + 1) + " feedbackType 判定不符合预期: " + text);

            if ("CULINARY".equals(expectedType) || "HYBRID".equals(expectedType)) {
                String culinaryText = fRes.getCleanedCulinaryText();
                if (culinaryText.isBlank()) culinaryText = text;
                List<AgentA2TagNormalizer.NormalizedTag> tags = agentA2.normalize((long) i, culinaryText, 4);

                assertTrue(tags.size() >= expectedMinTags,
                        "Case " + (i + 1) + " 抽取标签数量不足，实际=" + tags.size() + ", 预期>=" + expectedMinTags);

                if (expectedTagId > 0) {
                    boolean foundExpectedTag = tags.stream().anyMatch(t -> t.getTagId().equals(expectedTagId));
                    assertTrue(foundExpectedTag,
                            "Case " + (i + 1) + " 未抽取到预期的规范本体 ID=" + expectedTagId + ", 实际抽取=" + tags);
                }

                // 强制校验每个标签必须在 1..30 规范本体内
                for (AgentA2TagNormalizer.NormalizedTag t : tags) {
                    assertTrue(t.getTagId() >= 1L && t.getTagId() <= 30L,
                            "Case " + (i + 1) + " 发现非规范 tagId: " + t.getTagId());
                }
            }
            passed++;
        }

        assertEquals(benchmarkCases.length, passed, "所有 21 组对抗测试用例必须 100% 通过！");
    }
}
