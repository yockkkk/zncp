package com.example.foodrecommend.engine;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Challenger Iteration 2 (Generation 3) Empirical Verification Test Suite
 * Strictly verifies remediations for Vulnerabilities A, B, and C.
 */
public class ChallengerIter2Gen3VerificationTest {

    private AgentA1ReviewFilter agentA1;
    private AgentA2TagNormalizer agentA2;

    @BeforeEach
    void setUp() {
        agentA1 = new AgentA1ReviewFilter();
        agentA2 = new AgentA2TagNormalizer();
        agentA2.initOntologyRules();
    }

    @Test
    @DisplayName("Task 1: Vulnerability A - Dining table grease must be SERVICE, empty culinary text, zero dish tags")
    void verifyVulnerabilityA() {
        String input = "包厢空调太冷，桌子没擦干净全是油污，大堂吵闹得要命！";
        AgentA1ReviewFilter.FilterResult fRes = agentA1.filter(input);

        assertNotNull(fRes, "FilterResult should not be null");
        assertEquals("SERVICE", fRes.getFeedbackType(), "feedbackType must be SERVICE");
        assertFalse(fRes.isHasCulinaryFeedback(), "hasCulinaryFeedback must be false");
        assertEquals("SERVICE_ONLY_FEEDBACK", fRes.getFilterReason(), "filterReason must be SERVICE_ONLY_FEEDBACK");
        assertTrue(fRes.getCleanedCulinaryText().isEmpty(), "cleanedCulinaryText must be empty");

        // Verify zero dish tags extracted
        List<AgentA2TagNormalizer.NormalizedTag> tags = agentA2.normalize(1L, fRes.getCleanedCulinaryText(), 1);
        assertTrue(tags.isEmpty(), "Zero dish tags must be extracted, but got: " + tags);

        // Even if raw input was somehow passed, confirm Tag 7 (油腻发闷, -1) is not triggered as table grease
        boolean tag7FalselyTriggered = tags.stream().anyMatch(t -> t.getTagId() == 7L && t.getPolarity() == -1);
        assertFalse(tag7FalselyTriggered, "Tag 7 (-1) must NOT be triggered");

        // Additional variants of environmental oil/grease
        String[] greaseVariants = {
                "地面全是油污，洗手间也很脏",
                "包厢有油污，空调还吹冷风",
                "桌子上一层油污都没擦干净"
        };
        for (String g : greaseVariants) {
            AgentA1ReviewFilter.FilterResult res = agentA1.filter(g);
            assertEquals("SERVICE", res.getFeedbackType(), "Grease variant must be SERVICE: " + g);
            assertTrue(res.getCleanedCulinaryText().isEmpty(), "Culinary text must be empty for: " + g);
        }
    }

    @Test
    @DisplayName("Task 2: Vulnerability B - '服务员态度太慢，但烤脑花入口即化' -> HYBRID, retains culinary, Tag 10 (+1)")
    void verifyVulnerabilityB() {
        String input = "服务员态度太慢，但烤脑花入口即化";
        AgentA1ReviewFilter.FilterResult fRes = agentA1.filter(input);

        assertNotNull(fRes, "FilterResult should not be null");
        assertEquals("HYBRID", fRes.getFeedbackType(), "feedbackType must be HYBRID");
        assertTrue(fRes.isHasCulinaryFeedback(), "hasCulinaryFeedback must be true");
        assertTrue(fRes.getCleanedCulinaryText().contains("烤脑花入口即化"),
                "cleanedCulinaryText must preserve '烤脑花入口即化', actual: " + fRes.getCleanedCulinaryText());
        assertTrue(fRes.getServiceText().contains("服务员态度太慢"),
                "serviceText must capture '服务员态度太慢', actual: " + fRes.getServiceText());

        // Verify Tag 10 (肉质鲜嫩 / 鲜嫩多汁, polarity +1) is extracted
        List<AgentA2TagNormalizer.NormalizedTag> tags = agentA2.normalize(1L, fRes.getCleanedCulinaryText(), 5);
        assertFalse(tags.isEmpty(), "Extracted tags must not be empty");

        AgentA2TagNormalizer.NormalizedTag tag10 = tags.stream()
                .filter(t -> t.getTagId() == 10L)
                .findFirst()
                .orElse(null);

        assertNotNull(tag10, "Tag 10 (肉质鲜嫩/鲜嫩多汁) must be extracted, found tags: " + tags);
        assertEquals(1, tag10.getPolarity(), "Tag 10 polarity must be +1 (positive)");
        assertEquals("TEXTURE", tag10.getCategory(), "Tag 10 category must be TEXTURE");

        // Additional variants of non-whitelist dishes after adversative conjunction
        String[] hybridVariants = {
                "上菜太慢，但生蚝鲜美多汁",
                "叫号叫了半小时，不过毛血旺麻辣鲜香",
                "老板态度很差，可是豆腐软嫩入味"
        };
        for (String hv : hybridVariants) {
            AgentA1ReviewFilter.FilterResult res = agentA1.filter(hv);
            assertEquals("HYBRID", res.getFeedbackType(), "Must be HYBRID: " + hv);
            assertTrue(res.isHasCulinaryFeedback(), "Must have culinary feedback: " + hv);
            assertFalse(res.getCleanedCulinaryText().isEmpty(), "Culinary text not empty: " + hv);
        }
    }

    @Test
    @DisplayName("Task 3: Vulnerability C - '这盘红烧肉不会太油' and '牛肉处理得很好没有一点柴' -> ZERO negative penalties")
    void verifyVulnerabilityC() {
        String input1 = "这盘红烧肉不会太油";
        List<AgentA2TagNormalizer.NormalizedTag> tags1 = agentA2.normalize(1L, input1, 4);
        long negCount1 = tags1.stream().filter(t -> t.getPolarity() == -1).count();
        assertEquals(0, negCount1, "Input 1 ['" + input1 + "'] must have 0 negative penalties, but got: " + tags1);
        boolean hasTag7Neg = tags1.stream().anyMatch(t -> t.getTagId() == 7L && t.getPolarity() == -1);
        assertFalse(hasTag7Neg, "'不会太油' must not trigger Tag 7 (-1)");

        String input2 = "牛肉处理得很好没有一点柴";
        List<AgentA2TagNormalizer.NormalizedTag> tags2 = agentA2.normalize(1L, input2, 4);
        long negCount2 = tags2.stream().filter(t -> t.getPolarity() == -1).count();
        assertEquals(0, negCount2, "Input 2 ['" + input2 + "'] must have 0 negative penalties, but got: " + tags2);
        boolean hasTag14Neg = tags2.stream().anyMatch(t -> t.getTagId() == 14L && t.getPolarity() == -1);
        assertFalse(hasTag14Neg, "'没有一点柴' must not trigger Tag 14 (-1)");

        // Additional compound negation stress cases
        String[] negatedPhrases = {
                "完全没有一点油腻",
                "算不上太咸",
                "谈不上辣",
                "绝不柴",
                "没那么老",
                "没有一点腥味",
                "不会太甜"
        };
        for (String phrase : negatedPhrases) {
            List<AgentA2TagNormalizer.NormalizedTag> tags = agentA2.normalize(1L, phrase, 4);
            long negs = tags.stream().filter(t -> t.getPolarity() == -1).count();
            assertEquals(0, negs, "Negated phrase ['" + phrase + "'] must have 0 negative penalties, but got: " + tags);
        }
    }
}
