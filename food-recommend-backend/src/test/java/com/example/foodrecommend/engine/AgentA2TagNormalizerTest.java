package com.example.foodrecommend.engine;

import com.example.foodrecommend.mapper.DishTagMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AgentA2TagNormalizerTest {

    private AgentA2TagNormalizer normalizer;

    @BeforeEach
    void setUp() {
        DishTagMapper mapper = Mockito.mock(DishTagMapper.class);
        normalizer = new AgentA2TagNormalizer(mapper);
        normalizer.initOntologyRules();
    }

    @Test
    @DisplayName("A2-T1: 6大维度核心标签精准抽取与极性判定")
    void testMultiDimensionalExtraction() {
        String reviewText = "红烧排骨肉质鲜嫩，分量很足，刚出锅温热适口，食材新鲜，就是调味稍微偏咸了一点，微辣刚刚好。";
        List<AgentA2TagNormalizer.NormalizedTag> tags = normalizer.normalize(101L, reviewText, 4);

        assertNotNull(tags);
        assertTrue(tags.size() >= 5);

        // 验证 FLAVOR
        assertTrue(tags.stream().anyMatch(t -> t.getTagName().equals("偏咸") && t.getPolarity() == -1 && t.getCategory().equals("FLAVOR")));
        // 验证 TEXTURE
        assertTrue(tags.stream().anyMatch(t -> t.getTagName().equals("肉质鲜嫩") && t.getPolarity() == 1 && t.getCategory().equals("TEXTURE")));
        // 验证 PORTION
        assertTrue(tags.stream().anyMatch(t -> t.getTagName().equals("份量充足") && t.getPolarity() == 1 && t.getCategory().equals("PORTION")));
        // 验证 TEMP
        assertTrue(tags.stream().anyMatch(t -> t.getTagName().equals("温热适口") && t.getPolarity() == 1 && t.getCategory().equals("TEMP")));
        // 验证 FRESH
        assertTrue(tags.stream().anyMatch(t -> t.getTagName().equals("食材新鲜") && t.getPolarity() == 1 && t.getCategory().equals("FRESH")));
        // 验证 SPICE
        assertTrue(tags.stream().anyMatch(t -> t.getTagName().equals("辣度适中") && t.getPolarity() == 1 && t.getCategory().equals("SPICE")));
    }

    @Test
    @DisplayName("A2-T2: 否定词前置反转（不新鲜不会误判为新鲜）")
    void testNegationHandling() {
        String reviewText = "鱼肉一点都不新鲜，腥味重，肉老发柴。";
        List<AgentA2TagNormalizer.NormalizedTag> tags = normalizer.normalize(102L, reviewText, 1);

        assertFalse(tags.stream().anyMatch(t -> t.getTagName().equals("食材新鲜")));
        assertTrue(tags.stream().anyMatch(t -> t.getTagName().equals("食材不新鲜") && t.getPolarity() == -1));
        assertTrue(tags.stream().anyMatch(t -> t.getTagName().equals("鱼肉发腥") && t.getPolarity() == -1));
        assertTrue(tags.stream().anyMatch(t -> t.getTagName().equals("口感柴老") && t.getPolarity() == -1));
    }
}
