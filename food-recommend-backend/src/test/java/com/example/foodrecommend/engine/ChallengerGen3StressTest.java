package com.example.foodrecommend.engine;

import com.example.foodrecommend.config.AiModelConfig;
import okhttp3.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.SocketTimeoutException;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Empirical Adversarial Challenger Test Suite (Generation 3)
 * Target: Agent A1 (Review Filter), Agent A2 (Tag Normalizer), and Evolution Pipeline
 */
public class ChallengerGen3StressTest {

    private AgentA1ReviewFilter agentA1;
    private AgentA2TagNormalizer agentA2;

    @BeforeEach
    void setUp() {
        agentA1 = new AgentA1ReviewFilter();
        agentA2 = new AgentA2TagNormalizer();
        agentA2.initOntologyRules();
    }

    // =========================================================================
    // TASK 1: Empirical Stress Testing on Negation & Reversals
    // =========================================================================
    @Test
    @DisplayName("TASK 1.1: Core dispatch negation phrases have ZERO negative polarity penalties")
    void testTask1CoreNegationPhrases() {
        String[] corePhrases = {
                "红烧肉其实不太咸，微甜刚好",
                "完全不油腻",
                "并不是很辣",
                "一点都不柴"
        };

        for (String phrase : corePhrases) {
            AgentA1ReviewFilter.FilterResult fRes = agentA1.filter(phrase);
            assertNotNull(fRes);
            assertFalse(fRes.isSpam(), "Must not be spam: " + phrase);

            String culinary = fRes.getCleanedCulinaryText();
            if (culinary.isBlank()) culinary = phrase;

            List<AgentA2TagNormalizer.NormalizedTag> tags = agentA2.normalize(1L, culinary, 4);

            long negativeCount = tags.stream().filter(t -> t.getPolarity() == -1).count();
            assertEquals(0, negativeCount,
                    "Expected 0 negative polarity penalties for negated flaw in [" + phrase + "], but got: " + tags);
        }
    }

    @Test
    @DisplayName("TASK 1.2: Adversarial negation suite across all 6 dimensions")
    void testTask1AdversarialNegationSuite() {
        String[] adversarialPhrases = {
                // FLAVOR negations
                "红烧肉其实不太咸，微甜刚好",
                "汤一点都不咸，清淡适口",
                "排骨并不咸，味道刚好",
                "拔丝地瓜不是很甜，刚刚好",
                "并不酸，酸度适中",
                // TEXTURE negations
                "完全不油腻",
                "东坡肉肥而不腻，完全不油",
                "一点都不柴",
                "牛肉完全不柴，鲜嫩多汁",
                "并不柴，肉质特别嫩",
                "肉质一点都不老",
                "排骨一点也不硬",
                // SPICE negations
                "并不是很辣",
                "并不辣，微辣开胃",
                "不是很辣，刚刚好",
                "不算很辣",
                // TEMP negations
                "刚出锅一点都不凉",
                // FRESH negations
                "鱼肉一点都不腥",
                "一点异味都没有，很新鲜"
        };

        int passed = 0;
        for (String phrase : adversarialPhrases) {
            AgentA1ReviewFilter.FilterResult fRes = agentA1.filter(phrase);
            assertNotNull(fRes);

            String culinary = fRes.getCleanedCulinaryText();
            if (culinary == null || culinary.isBlank()) {
                culinary = phrase;
            }

            List<AgentA2TagNormalizer.NormalizedTag> tags = agentA2.normalize(10L, culinary, 4);

            for (AgentA2TagNormalizer.NormalizedTag tag : tags) {
                assertNotEquals(-1, tag.getPolarity(),
                        "Adversarial negation failure! Negative polarity penalty wrongly assigned: "
                                + tag.getTagName() + " for input: [" + phrase + "]");
            }
            passed++;
        }
        assertEquals(adversarialPhrases.length, passed);
    }

    @Test
    @DisplayName("TASK 1.3: EMPIRICAL DEFECT PROBE: Substring negation boundary leaks on '不会太油' and '没有一点柴'")
    void testTask1DeeperNegationEdgeCases() {
        // Probe phrase 1: "这盘红烧肉不会太油"
        // Expected: Customer says the dish won't be too oily -> 0 negative penalty
        // Actual in fallback: regex matches "太油", prefix is "不会", endsWith("不") is false -> wrongly triggers tag 7 (油腻发闷, -1)
        List<AgentA2TagNormalizer.NormalizedTag> tags1 = agentA2.normalize(1L, "这盘红烧肉不会太油", 4);
        boolean defect1 = tags1.stream().anyMatch(t -> t.getPolarity() == -1 && t.getTagId() == 7L);
        System.out.println("[TASK 1 DEFECT PROBE 1] '这盘红烧肉不会太油' wrongly penalized dish with tagId=7 -1? " + defect1);
        assertFalse(defect1, "'这盘红烧肉不会太油' must not trigger tag 7 (油腻发闷, -1)");
        long negCount1 = tags1.stream().filter(t -> t.getPolarity() == -1).count();
        assertEquals(0, negCount1, "Expected 0 negative polarity penalties for '这盘红烧肉不会太油'");

        // Probe phrase 2: "牛肉处理得很好没有一点柴"
        // Expected: Customer praises beef not tough at all -> 0 negative penalty
        // Actual in fallback: regex matches "柴", prefix is "没有一点", endsWith("点") -> wrongly triggers tag 14 (肉质发柴, -1)
        List<AgentA2TagNormalizer.NormalizedTag> tags2 = agentA2.normalize(1L, "牛肉处理得很好没有一点柴", 4);
        boolean defect2 = tags2.stream().anyMatch(t -> t.getPolarity() == -1 && t.getTagId() == 14L);
        System.out.println("[TASK 1 DEFECT PROBE 2] '牛肉处理得很好没有一点柴' wrongly penalized dish with tagId=14 -1? " + defect2);
        assertFalse(defect2, "'牛肉处理得很好没有一点柴' must not trigger tag 14 (口感柴老, -1)");
        long negCount2 = tags2.stream().filter(t -> t.getPolarity() == -1).count();
        assertEquals(0, negCount2, "Expected 0 negative polarity penalties for '牛肉处理得很好没有一点柴'");
    }

    // =========================================================================
    // TASK 2: Breaking Whitelist Limits & Whitelist Vulnerability Exposure
    // =========================================================================
    @Test
    @DisplayName("TASK 2.1: Breaking whitelist limits - dishes outside old 38-word list")
    void testTask2DishesOutsideOldWhitelist() {
        // Dishes: "生蚝", "毛血旺", "豆腐", "青菜", "烤脑花"
        String[] nonWhitelistDishes = {
                "炭烤生蚝非常鲜美多汁，现做很新鲜",
                "毛血旺麻辣鲜香特别下饭，分量充足",
                "麻婆豆腐软嫩入味，下饭一绝",
                "清炒青菜爽脆可口，锅气十足",
                "烤脑花入口即化，太香了"
        };

        for (String dishReview : nonWhitelistDishes) {
            AgentA1ReviewFilter.FilterResult fRes = agentA1.filter(dishReview);
            assertNotNull(fRes);
            assertFalse(fRes.isSpam());
            assertTrue(fRes.isHasCulinaryFeedback(),
                    "Dish review outside old 38 words must retain culinary feedback: " + dishReview);
            assertTrue(fRes.getCleanedCulinaryText().length() > 0,
                    "Cleaned culinary text must not be empty for: " + dishReview);

            List<AgentA2TagNormalizer.NormalizedTag> tags = agentA2.normalize(1L, fRes.getCleanedCulinaryText(), 5);
            assertFalse(tags.isEmpty(), "Must extract tags for non-whitelist dish: " + dishReview);
        }
    }

    @Test
    @DisplayName("TASK 2.2: Breaking whitelist limits - mixed service complaints & culinary text")
    void testTask2MixedServiceAndCulinaryExtraction() {
        String mixed1 = "服务员态度太慢，但烤脑花入口即化，太香了";
        AgentA1ReviewFilter.FilterResult fRes1 = agentA1.filter(mixed1);

        assertNotNull(fRes1);
        assertEquals("HYBRID", fRes1.getFeedbackType(), "Must be classified as HYBRID");
        assertTrue(fRes1.isHasCulinaryFeedback());
        assertTrue(fRes1.getServiceText().contains("服务员态度太慢"),
                "Service complaint must be extracted to serviceText: " + fRes1.getServiceText());
        assertTrue(fRes1.getCleanedCulinaryText().contains("太香了"),
                "Culinary text must be preserved: " + fRes1.getCleanedCulinaryText());

        String mixed2 = "空调太冷了，催菜催了三次，但是炭烤生蚝非常鲜美多汁，一点腥味都没有！";
        AgentA1ReviewFilter.FilterResult fRes2 = agentA1.filter(mixed2);
        assertEquals("HYBRID", fRes2.getFeedbackType());
        assertTrue(fRes2.isHasCulinaryFeedback());
        assertTrue(fRes2.getCleanedCulinaryText().contains("鲜美多汁") || fRes2.getCleanedCulinaryText().contains("生蚝"));

        String mixed3 = "前台收银脸色很臭，买单等太久，但是毛血旺麻辣鲜香，特别下饭！";
        AgentA1ReviewFilter.FilterResult fRes3 = agentA1.filter(mixed3);
        assertEquals("HYBRID", fRes3.getFeedbackType());
        assertTrue(fRes3.isHasCulinaryFeedback());
        assertTrue(fRes3.getCleanedCulinaryText().contains("麻辣鲜香") || fRes3.getCleanedCulinaryText().contains("毛血旺"));

        String mixed4 = "大堂吵闹得像菜市场，但清炒青菜爽脆可口，锅气十足。";
        AgentA1ReviewFilter.FilterResult fRes4 = agentA1.filter(mixed4);
        assertEquals("HYBRID", fRes4.getFeedbackType());
        assertTrue(fRes4.isHasCulinaryFeedback());
        assertTrue(fRes4.getCleanedCulinaryText().contains("爽脆可口") || fRes4.getCleanedCulinaryText().contains("青菜"));
    }

    @Test
    @DisplayName("TASK 2.3: Pure service complaints must be classified as SERVICE_ONLY_FEEDBACK")
    void testTask2PureServiceSeparation() {
        String[] pureService = {
                "服务员态度极差，叫了好几次都不理人，上菜慢死了！",
                "前台收银算错账，态度还很凶，差评！",
                "包厢空调太冷，地面也脏兮兮的，大堂吵闹得要命！"
        };

        for (String service : pureService) {
            AgentA1ReviewFilter.FilterResult fRes = agentA1.filter(service);
            assertNotNull(fRes);
            assertEquals("SERVICE", fRes.getFeedbackType());
            assertFalse(fRes.isHasCulinaryFeedback());
            assertEquals("SERVICE_ONLY_FEEDBACK", fRes.getFilterReason());
            assertTrue(fRes.getCleanedCulinaryText().isEmpty());
        }
    }

    @Test
    @DisplayName("TASK 2.4: EMPIRICAL DEFECT PROBE: Subclause routing bug on '服务员态度太慢，但烤脑花入口即化'")
    void testTask2DefectProbeKaoNaoHuaWithoutTrailingCulinaryWord() {
        String input = "服务员态度太慢，但烤脑花入口即化";
        AgentA1ReviewFilter.FilterResult fRes = agentA1.filter(input);

        System.out.println("[TASK 2 DEFECT PROBE 1] Input: " + input);
        System.out.println("  feedbackType: " + fRes.getFeedbackType());
        System.out.println("  filterReason: " + fRes.getFilterReason());
        System.out.println("  cleanedCulinaryText: [" + fRes.getCleanedCulinaryText() + "]");
        System.out.println("  serviceText: [" + fRes.getServiceText() + "]");
        System.out.println("  hasCulinaryFeedback: " + fRes.isHasCulinaryFeedback());

        boolean culinaryDropped = !fRes.isHasCulinaryFeedback() || fRes.getCleanedCulinaryText().isEmpty();
        System.out.println("  => Did defect occur (culinary dropped to service)? " + culinaryDropped);
        assertFalse(culinaryDropped, "Culinary feedback must NOT be dropped for: " + input);
        assertEquals("HYBRID", fRes.getFeedbackType());
        assertTrue(fRes.isHasCulinaryFeedback());
        assertTrue(fRes.getCleanedCulinaryText().contains("烤脑花入口即化"));
        assertTrue(fRes.getServiceText().contains("服务员态度太慢"));
    }

    @Test
    @DisplayName("TASK 2.5: EMPIRICAL DEFECT PROBE: Environmental greasy table false positive on '桌子没擦干净全是油污'")
    void testTask2DefectProbeDirtyTableGreaseStain() {
        String input = "包厢空调太冷，桌子没擦干净全是油污，大堂吵闹得要命！";
        AgentA1ReviewFilter.FilterResult fRes = agentA1.filter(input);

        System.out.println("[TASK 2 DEFECT PROBE 2] Input: " + input);
        System.out.println("  feedbackType: " + fRes.getFeedbackType());
        System.out.println("  cleanedCulinaryText: [" + fRes.getCleanedCulinaryText() + "]");

        assertEquals("SERVICE", fRes.getFeedbackType());
        assertFalse(fRes.isHasCulinaryFeedback());
        assertEquals("SERVICE_ONLY_FEEDBACK", fRes.getFilterReason());
        assertTrue(fRes.getCleanedCulinaryText().isEmpty());

        List<AgentA2TagNormalizer.NormalizedTag> tags = agentA2.normalize(1L, fRes.getCleanedCulinaryText(), 1);
        System.out.println("  tags extracted from dirty table complaint: " + tags);

        boolean falseDishPenalty = tags.stream().anyMatch(t -> t.getTagId() == 7L && t.getPolarity() == -1);
        System.out.println("  => Did defect occur (table oil stain penalized dish with tagId=7 -1)? " + falseDishPenalty);
        assertFalse(falseDishPenalty, "Table grease complaint must NOT penalize dish with tag 7 (-1)");
        assertTrue(tags.isEmpty(), "Zero dish tags should be extracted from pure service/environment complaint");
    }

    // =========================================================================
    // TASK 3: ID Invariant Verification (1 <= tagId <= 30 Canonical)
    // =========================================================================
    @Test
    @DisplayName("TASK 3.1: 100% ID Invariant on diverse colloquial and extreme inputs")
    void testTask3IdInvariantAcrossAdversarialCorpus() {
        String[] corpus = {
                "小炒黄牛肉鲜嫩入味，微辣开胃，锅气十足现炒现出，分量很实惠，食材特别新鲜，外酥里嫩！",
                "脆皮烧肉外酥里嫩，金黄焦脆，肉质多汁嫩滑，超赞！",
                "这盘红烧肉太油了，肥腻得很，齁咸齁咸的，盐放多了。",
                "菜品毫无辣味，太淡了，没味道，盐放少了一点。",
                "份量实在太少了，盘子大菜少，几口就没了，完全不够吃！",
                "端上来菜都已经放凉了，温吞吞的，口感大打折扣。",
                "师傅火候太大了，焦糊味很重，炒老了咬不动，肉质太柴。",
                "大盘鸡微辣适口，面条筋道有嚼劲，Q弹爽滑！",
                "酱香浓郁，醇香扑鼻，下饭一绝，咸淡适中刚好合适。",
                "南瓜软糯香甜，软烂入味，口感绝了！",
                "特辣受不了，变态辣辣得嗓子疼，胃都不舒服了。",
                "价格实惠大碗，性价比极高，四个人吃得饱饱的！",
                "糖醋排骨酸甜开胃，酸甜适口，非常正宗！",
                "剁椒鱼头麻辣鲜香，很下饭。",
                "鱼肉有一股腥味，发酸变质了，很不新鲜。",
                "不辣清爽，火候恰当，时令蔬菜很新鲜",
                "软烂无嚼劲，火候过老，过于辛辣，分量偏少",
                "盘大菜少，太甜，太咸，油腻发闷"
        };

        Set<Long> observedTagIds = new HashSet<>();

        for (int i = 0; i < corpus.length; i++) {
            List<AgentA2TagNormalizer.NormalizedTag> tags = agentA2.normalize((long) i, corpus[i], 3);
            for (AgentA2TagNormalizer.NormalizedTag t : tags) {
                assertNotNull(t.getTagId(), "tagId must not be null");
                assertTrue(t.getTagId() >= 1L && t.getTagId() <= 30L,
                        "CRITICAL: tagId must be between 1 and 30, but was: " + t.getTagId() + " (tag=" + t.getTagName() + ")");
                assertTrue(t.getPolarity() == 1 || t.getPolarity() == -1, "Polarity must be +1 or -1");
                assertTrue(t.getConfidence() >= 0.0 && t.getConfidence() <= 1.0, "Confidence must be within [0, 1]");
                assertNotNull(t.getCategory(), "Category must not be null");
                observedTagIds.add(t.getTagId());
            }
        }

        assertTrue(observedTagIds.size() >= 20,
                "Observed unique canonical tags across corpus: " + observedTagIds.size() + ", expected >= 20");
    }

    @Test
    @DisplayName("TASK 3.2: resolveTagId never produces invented or hash IDs on arbitrary inputs")
    void testTask3ResolveTagIdSafety() {
        String[] randomInputs = {
                null, "", "   ", "???", "💡🔥", "SELECT * FROM dish_tag;",
                "不存在的虚拟标签_9999", "random_tag_abc", "超级无敌好吃", "null"
        };

        for (String input : randomInputs) {
            Long tagId = agentA2.resolveTagId(input);
            assertNotNull(tagId);
            assertTrue(tagId >= 1L && tagId <= 30L,
                    "resolveTagId for input [" + input + "] returned out-of-bounds id: " + tagId);
        }
    }

    // =========================================================================
    // TASK 4: Robustness & Timeout Fallback (< 50ms, no uncaught exceptions)
    // =========================================================================
    @Test
    @DisplayName("TASK 4.1: Fallback executes in < 50ms per call with zero exceptions")
    void testTask4FallbackPerformanceAndStability() {
        String testInput = "服务员态度太慢了，催了好几次，但是剁椒鱼头麻辣鲜香，分量充足，刚出锅热气腾腾！";

        // Warm up
        agentA1.filter(testInput);
        agentA2.normalize(1L, testInput, 5);

        int iterations = 100;
        long totalFilterNano = 0;
        long totalNormalizeNano = 0;

        for (int i = 0; i < iterations; i++) {
            long t0 = System.nanoTime();
            AgentA1ReviewFilter.FilterResult fRes = agentA1.filter(testInput);
            long t1 = System.nanoTime();
            totalFilterNano += (t1 - t0);

            assertNotNull(fRes);

            long t2 = System.nanoTime();
            List<AgentA2TagNormalizer.NormalizedTag> tags = agentA2.normalize((long) i, fRes.getCleanedCulinaryText(), 5);
            long t3 = System.nanoTime();
            totalNormalizeNano += (t3 - t2);

            assertNotNull(tags);
            assertFalse(tags.isEmpty());
        }

        double avgFilterMs = (totalFilterNano / 1_000_000.0) / iterations;
        double avgNormalizeMs = (totalNormalizeNano / 1_000_000.0) / iterations;

        System.out.println("Average agentA1.filter latency: " + avgFilterMs + " ms");
        System.out.println("Average agentA2.normalize latency: " + avgNormalizeMs + " ms");

        assertTrue(avgFilterMs < 50.0, "agentA1.filter must complete in < 50ms, actual: " + avgFilterMs + " ms");
        assertTrue(avgNormalizeMs < 50.0, "agentA2.normalize must complete in < 50ms, actual: " + avgNormalizeMs + " ms");
    }

    @Test
    @DisplayName("TASK 4.2: Graceful degradation when LLM throws immediate SocketTimeoutException")
    void testTask4MockLlmTimeoutDegradation() {
        OkHttpClient immediateTimeoutClient = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    throw new SocketTimeoutException("Simulated immediate network timeout");
                })
                .build();

        AiModelConfig config = new AiModelConfig();
        config.getParse().setApiKey("mock-key");
        config.getParse().setModel("mock-model");

        AgentA1ReviewFilter timeoutA1 = new AgentA1ReviewFilter(config, immediateTimeoutClient);
        AgentA2TagNormalizer timeoutA2 = new AgentA2TagNormalizer(null, config, immediateTimeoutClient);
        timeoutA2.initOntologyRules();

        String review = "服务员上菜慢，但是水煮牛肉麻辣鲜香，肉质鲜嫩多汁！";

        // Warm up classloader / Jackson
        timeoutA1.filter("预热文本");
        timeoutA2.normalize(1L, "预热文本", 5);

        assertDoesNotThrow(() -> {
            long start = System.currentTimeMillis();
            AgentA1ReviewFilter.FilterResult fRes = timeoutA1.filter(review);
            long elapsedFilter = System.currentTimeMillis() - start;

            assertNotNull(fRes);
            assertEquals("HYBRID", fRes.getFeedbackType());
            assertTrue(fRes.isHasCulinaryFeedback());
            assertTrue(elapsedFilter < 50, "Warmed instant timeout degradation must complete in < 50ms, actual: " + elapsedFilter + "ms");

            start = System.currentTimeMillis();
            List<AgentA2TagNormalizer.NormalizedTag> tags = timeoutA2.normalize(1L, fRes.getCleanedCulinaryText(), 5);
            long elapsedNormalize = System.currentTimeMillis() - start;

            assertNotNull(tags);
            assertFalse(tags.isEmpty());
            assertTrue(elapsedNormalize < 50, "Warmed instant timeout degradation must complete in < 50ms, actual: " + elapsedNormalize + "ms");

            for (AgentA2TagNormalizer.NormalizedTag tag : tags) {
                assertTrue(tag.getTagId() >= 1L && tag.getTagId() <= 30L);
            }
        });
    }

    @Test
    @DisplayName("TASK 4.3: Extreme adversarial inputs (null, empty, 10000 chars, gibberish)")
    void testTask4ExtremeAdversarialInputs() {
        assertDoesNotThrow(() -> {
            AgentA1ReviewFilter.FilterResult fNull = agentA1.filter(null);
            assertTrue(fNull.isSpam());

            AgentA1ReviewFilter.FilterResult fBlank = agentA1.filter("   ");
            assertTrue(fBlank.isSpam());

            List<AgentA2TagNormalizer.NormalizedTag> tagsNull = agentA2.normalize(1L, null, 1);
            assertTrue(tagsNull.isEmpty());

            List<AgentA2TagNormalizer.NormalizedTag> tagsBlank = agentA2.normalize(1L, "  ", 1);
            assertTrue(tagsBlank.isEmpty());

            String giantSpam = "啊".repeat(10000);
            AgentA1ReviewFilter.FilterResult fGiant = agentA1.filter(giantSpam);
            assertTrue(fGiant.isSpam());
            assertEquals("REPETITION_SPAM", fGiant.getFilterReason());

            AgentA1ReviewFilter.FilterResult fSymbols = agentA1.filter("!@#$%^&*()_+=-~`{}[]:\";'<>?,./");
            assertTrue(fSymbols.isSpam());
            assertEquals("SYMBOL_GIBBERISH", fSymbols.getFilterReason());
        });
    }
}
