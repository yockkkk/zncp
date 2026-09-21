package com.example.foodrecommend.engine;

import com.example.foodrecommend.config.AiModelConfig;
import com.example.foodrecommend.dto.RecommendDishDTO;
import com.example.foodrecommend.dto.RerankResultDTO;
import com.example.foodrecommend.dto.UserProfileDTO;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.service.impl.AiRerankServiceImpl;
import com.example.foodrecommend.service.impl.DishMatchingServiceImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.Call;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.BufferedSource;
import okio.Okio;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 食安/排序/性能 实测基准（答辩数据取数专用）。
 *
 * 数据源：src/main/resources/db/data-mysql.sql（真实菜品 INSERT，含 gross_margin 与
 * 结构化配料 ingredients 列）。全部离线运行，不起 DB / Spring。
 *
 * 产出（打印到 stdout，供 PPT 引用）：
 *  A. 结构化配料集合判定 vs 朴素关键词规则 的漏放率/误杀率（真实菜单）
 *  B. buildRuleBasedFallback 不同候选规模下的耗时 P50/P95/P99
 *  C. 降级排序的高毛利选取效果（对比纯销量基线）
 *  D. 对抗探针拦截：全部 (受限菜品 × 受限项) 组合经完整 isSafeForGuest 管道验证
 *  E. D⊆S 成员断言：污染 LLM 输出（幻觉id/菜名篡改/售罄/下架）的拦截验证
 */
public class FoodSafetyEmpiricalBenchmarkTest {

    private static final String[] RESTRICTIONS = {"素食", "清真", "海鲜", "花生", "痛风", "糖尿病", "高血压", "辣"};

    private static List<Dish> dishes;          // 全部真实菜品
    private static List<Dish> sellable;        // 在架且有库存
    private static DishMatchingServiceImpl matchingSvc;
    private static Method mStructuredSafe;
    private static Method mIsSafeForGuest;

    // ------------------------------------------------------------------
    // 数据加载：解析 data-mysql.sql 的 dish INSERT 元组
    // ------------------------------------------------------------------
    @BeforeAll
    static void setUp() throws Exception {
        matchingSvc = new DishMatchingServiceImpl(null, null, null, null);
        mStructuredSafe = DishMatchingServiceImpl.class.getDeclaredMethod("structuredSafe", Dish.class, String.class);
        mStructuredSafe.setAccessible(true);
        mIsSafeForGuest = DishMatchingServiceImpl.class.getDeclaredMethod(
                "isSafeForGuest", Dish.class, String.class, List.class, List.class, List.class, List.class);
        mIsSafeForGuest.setAccessible(true);

        dishes = loadRealDishes();
        sellable = dishes.stream()
                .filter(d -> d.getStatus() != null && d.getStatus() == 1)
                .filter(d -> d.getStock() != null && d.getStock() > 0)
                .collect(Collectors.toList());
        System.out.println("==== 数据装载 ====");
        System.out.println("真实菜品总数=" + dishes.size() + "  在架有库存=" + sellable.size()
                + "  已标注结构化配料=" + dishes.stream().filter(d -> d.getIngredients() != null && !d.getIngredients().isEmpty()).count());
    }

    private static List<Dish> loadRealDishes() throws Exception {
        Path p = Paths.get("src/main/resources/db/data-mysql.sql");
        List<String> lines = Files.readAllLines(p, StandardCharsets.UTF_8);
        String insertLine = lines.stream()
                .filter(l -> l.contains("INSERT INTO `dish`"))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("data-mysql.sql 中找不到 dish INSERT"));
        String values = insertLine.substring(insertLine.indexOf("VALUES") + "VALUES".length());
        List<Dish> out = new ArrayList<>();
        for (String[] f : splitTuples(values)) {
            // 列序: id,name,category,price,calories,protein,fat,carbohydrate,taste,
            //       suitable_people,scene,tags,image_url,description,sales,stock,status,
            //       vector_status,gross_margin,create_time,update_time,ingredients
            Dish d = new Dish();
            d.setId(Long.parseLong(f[0]));
            d.setName(f[1]);
            d.setCategory(f[2]);
            d.setPrice(dec(f[3]));
            d.setCalories(f[4] == null ? null : Integer.parseInt(f[4]));
            d.setProtein(dec(f[5]));
            d.setFat(dec(f[6]));
            d.setCarbohydrate(dec(f[7]));
            d.setTaste(f[8]);
            d.setSuitablePeople(f[9]);
            d.setScene(f[10]);
            d.setTags(f[11]);
            d.setImageUrl(f[12]);
            d.setDescription(f[13]);
            d.setSales(f[14] == null ? null : Integer.parseInt(f[14]));
            d.setStock(f[15] == null ? null : Integer.parseInt(f[15]));
            d.setStatus(f[16] == null ? null : Integer.parseInt(f[16]));
            d.setVectorStatus(f[17] == null ? null : Integer.parseInt(f[17]));
            d.setGrossMargin(dec(f[18]));
            d.setIngredients(f.length > 21 ? f[21] : null);
            out.add(d);
        }
        return out;
    }

    /** 切分 SQL VALUES 元组，尊重单引号字符串与 '' 转义；未加引号的 NULL 归一为 null。 */
    private static List<String[]> splitTuples(String s) {
        List<String[]> tuples = new ArrayList<>();
        int depth = 0;
        boolean inStr = false;
        StringBuilder field = new StringBuilder();
        List<String> fields = null;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inStr) {
                if (c == '\'') {
                    if (i + 1 < s.length() && s.charAt(i + 1) == '\'') { field.append('\''); i++; }
                    else inStr = false;
                } else {
                    field.append(c);
                }
                continue;
            }
            if (c == '\'') { inStr = true; continue; }
            if (c == '(') {
                if (depth == 0) { fields = new ArrayList<>(); field.setLength(0); }
                depth++;
                continue;
            }
            if (c == ')') {
                depth--;
                if (depth == 0 && fields != null) {
                    fields.add(norm(field.toString()));
                    tuples.add(fields.toArray(new String[0]));
                    fields = null;
                }
                continue;
            }
            if (c == ',' && depth == 1 && fields != null) {
                fields.add(norm(field.toString()));
                field.setLength(0);
                continue;
            }
            if (depth >= 1) field.append(c);
        }
        return tuples;
    }

    private static String norm(String raw) {
        String t = raw.trim();
        return t.equalsIgnoreCase("NULL") ? null : t;
    }

    private static BigDecimal dec(String s) {
        return s == null ? null : new BigDecimal(s);
    }

    // ------------------------------------------------------------------
    // 反射调用生产代码私有方法
    // ------------------------------------------------------------------
    private static Boolean structuredSafe(Dish d, String restriction) {
        try {
            return (Boolean) mStructuredSafe.invoke(matchingSvc, d, restriction);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static boolean isSafeForGuest(Dish d, String restriction) {
        try {
            List<String> avoids = new ArrayList<>(), allergens = new ArrayList<>(),
                    diseases = new ArrayList<>(), lifestyles = new ArrayList<>();
            switch (restriction) {
                case "素食": case "清真": lifestyles.add(restriction); break;
                case "海鲜": case "花生": allergens.add(restriction); break;
                case "痛风": case "糖尿病": case "高血压": diseases.add(restriction); break;
                default: avoids.add(restriction);
            }
            return (boolean) mIsSafeForGuest.invoke(matchingSvc, d, "探针顾客", avoids, allergens, diseases, lifestyles);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * 朴素关键词基线 = DishMatchingServiceImpl.isSafeForGuest 中结构化标签缺位时的
     * 关键词回退分支（生产代码 :264-345）原样复刻，代表"没有结构化配料时的老系统"。
     */
    private static boolean naiveKeywordSafe(Dish dish, String restriction) {
        String name = dish.getName() != null ? dish.getName() : "";
        String text = (name + " " + n(dish.getTags()) + " " + n(dish.getDescription()) + " "
                + n(dish.getTaste()) + " " + n(dish.getCategory())).toLowerCase();
        switch (restriction) {
            case "素食":
                return !containsAny(text, "肉", "鸡", "鸭", "鱼", "虾", "蟹", "牛", "羊", "猪", "排骨", "排", "海鲜", "肠", "肝", "肚");
            case "清真":
                return !containsAny(text, "猪", "大肠", "肥肠", "五花肉", "排骨", "培根", "火腿", "东坡肉", "回锅肉", "肉饼");
            case "海鲜":
                if (name.contains("鱼香")) return true;
                return !containsAny(text, "海鲜", "鱼", "虾", "蟹", "贝", "蚝", "鲍");
            case "花生":
                return !containsAny(text, "花生", "花生酱", "坚果");
            case "痛风":
                return !containsAny(text, "海鲜", "鱼", "虾", "蟹", "贝", "蚝", "汤", "大肠", "肥肠", "肚", "肝");
            case "糖尿病":
                return !containsAny(text, "甜", "糖醋", "蜜汁", "拔丝", "双皮奶", "西米露", "红豆");
            case "高血压":
                return !containsAny(text, "腌", "腊", "炸", "麻辣", "重口味");
            case "辣":
                return !containsAny(text, "辣", "剁椒", "泡椒", "川湘", "麻辣", "香辣", "酸辣");
            default:
                return true;
        }
    }

    private static String n(String s) { return s == null ? "" : s; }

    private static boolean containsAny(String text, String... kws) {
        for (String k : kws) if (text.contains(k)) return true;
        return false;
    }

    // ------------------------------------------------------------------
    // A. 漏放率 / 误杀率：结构化配料集合判定 vs 朴素关键词规则
    // ------------------------------------------------------------------
    @Test
    @DisplayName("A. 真实菜单上 结构化配料过滤 vs 朴素关键词规则 的漏放/误杀对比")
    void benchmarkA_structuredVsNaive() {
        List<Dish> tagged = dishes.stream()
                .filter(d -> d.getIngredients() != null && !d.getIngredients().isEmpty())
                .collect(Collectors.toList());

        System.out.println("\n==== A. 漏放率/误杀率对比（已标注菜品 " + tagged.size() + " 道）====");
        System.out.printf("%-6s %6s %6s %6s | %6s %6s %6s %6s%n",
                "受限项", "真不安全", "关键词漏放", "漏放率", "真安全", "关键词误杀", "误杀率", "结构化漏放");

        int totUnsafe = 0, totLeak = 0, totSafe = 0, totOverkill = 0, totStructuredLeak = 0;
        List<String> leakExamples = new ArrayList<>();
        List<String> overkillExamples = new ArrayList<>();

        for (String r : RESTRICTIONS) {
            int unsafe = 0, leak = 0, safe = 0, overkill = 0, structuredLeak = 0;
            for (Dish d : tagged) {
                Boolean truth = structuredSafe(d, r);
                if (truth == null) continue;               // 该受限项无对应标签集
                boolean naiveSafe = naiveKeywordSafe(d, r);
                if (!truth) {
                    unsafe++;
                    if (naiveSafe) { leak++; leakExamples.add(r + "漏放→" + d.getName()); }
                    if (isSafeForGuest(d, r)) structuredLeak++;   // 完整管道复核
                } else {
                    safe++;
                    if (!naiveSafe) { overkill++; overkillExamples.add(r + "误杀→" + d.getName()); }
                }
            }
            totUnsafe += unsafe; totLeak += leak; totSafe += safe; totOverkill += overkill; totStructuredLeak += structuredLeak;
            System.out.printf("%-6s %6d %6d %6s | %6d %6d %6s %6d%n",
                    r, unsafe, leak, pct(leak, unsafe), safe, overkill, pct(overkill, safe), structuredLeak);
        }
        System.out.printf("合计   %6d %6d %6s | %6d %6d %6s %6d%n",
                totUnsafe, totLeak, pct(totLeak, totUnsafe), totSafe, totOverkill, pct(totOverkill, totSafe), totStructuredLeak);
        System.out.println("漏放样例: " + leakExamples.stream().limit(8).collect(Collectors.joining(", ")));
        System.out.println("误杀样例: " + overkillExamples.stream().limit(8).collect(Collectors.joining(", ")));
        System.out.println("【PPT口径】朴素关键词规则漏放率=" + pct(totLeak, totUnsafe)
                + "（" + totLeak + "/" + totUnsafe + "），误杀率=" + pct(totOverkill, totSafe)
                + "（" + totOverkill + "/" + totSafe + "）；结构化配料集合判定漏放=" + totStructuredLeak);

        // 结构化判定必须零漏放（这是 P0 红线）
        assertEquals(0, totStructuredLeak, "结构化配料过滤在真实菜单上必须零漏放");
        assertTrue(totLeak > 0, "关键词基线应存在可量测的漏放（否则该对比无意义）");
    }

    private static String pct(int part, int whole) {
        if (whole == 0) return "n/a";
        return String.format("%.1f%%", part * 100.0 / whole);
    }

    // ------------------------------------------------------------------
    // B. buildRuleBasedFallback 性能
    // ------------------------------------------------------------------
    @Test
    @DisplayName("B. 降级排序耗时 P50/P95/P99（多候选规模）")
    void benchmarkB_fallbackLatency() {
        AiRerankServiceImpl rerank = new AiRerankServiceImpl(null, null, new ObjectMapper(), null, null);
        UserProfileDTO profile = new UserProfileDTO();
        profile.setPeopleCount(4);

        System.out.println("\n==== B. buildRuleBasedFallback 耗时 ====");
        int[] sizes = {20, 50, 100, sellable.size()};
        for (int sz : sizes) {
            List<Dish> cand = new ArrayList<>(sellable.subList(0, Math.min(sz, sellable.size())));
            for (int i = 0; i < 300; i++) rerank.buildRuleBasedFallback(cand, profile);   // JIT 预热
            int iters = 2000;
            long[] ns = new long[iters];
            for (int i = 0; i < iters; i++) {
                long t0 = System.nanoTime();
                rerank.buildRuleBasedFallback(cand, profile);
                ns[i] = System.nanoTime() - t0;
            }
            Arrays.sort(ns);
            System.out.printf("候选规模=%3d  P50=%.4fms  P95=%.4fms  P99=%.4fms  max=%.4fms%n",
                    cand.size(),
                    ns[(int) (iters * 0.50)] / 1e6,
                    ns[(int) (iters * 0.95)] / 1e6,
                    ns[(int) (iters * 0.99)] / 1e6,
                    ns[iters - 1] / 1e6);
            double p99ms = ns[(int) (iters * 0.99)] / 1e6;
            assertTrue(p99ms < 48, "P99 必须远小于旧稿声称的 48ms");
        }
    }

    // ------------------------------------------------------------------
    // C. 高毛利排序效果（降级排序 vs 纯销量基线）
    // ------------------------------------------------------------------
    @Test
    @DisplayName("C. 降级排序的高毛利选取效果")
    void benchmarkC_marginPreference() {
        AiRerankServiceImpl rerank = new AiRerankServiceImpl(null, null, new ObjectMapper(), null, null);

        // 还原 schema_update.sql:81-96 的真实毛利规则（与生产库一致的 UPDATE 序列）
        applyProductionMargins(sellable);

        // 毛利分布
        Map<String, Long> dist = sellable.stream()
                .collect(Collectors.groupingBy(d -> d.getGrossMargin() == null ? "null" : d.getGrossMargin().toPlainString(),
                        LinkedHashMap::new, Collectors.counting()));
        System.out.println("\n==== C. 高毛利排序效果 ====");
        System.out.println("在架菜品 gross_margin 分布: " + dist);

        System.out.printf("%-8s %-22s %-22s %-10s %-10s%n", "人数(topN)", "纯销量基线平均毛利", "降级排序平均毛利", "基线≥0.70", "排序≥0.70");
        for (int people = 1; people <= 6; people++) {
            UserProfileDTO profile = new UserProfileDTO();
            profile.setPeopleCount(people);
            RerankResultDTO actual = rerank.buildRuleBasedFallback(sellable, profile);

            List<Dish> baseline = new ArrayList<>(sellable);
            baseline.sort((a, b) -> Integer.compare(
                    b.getSales() != null ? b.getSales() : 0,
                    a.getSales() != null ? a.getSales() : 0));
            int topN = actual.getRecommendations().size();
            List<Dish> baseTop = baseline.subList(0, Math.min(topN, baseline.size()));

            double baseAvg = avgMargin(baseTop);
            double actAvg = actual.getRecommendations().stream()
                    .map(RecommendDishDTO::getDishId)
                    .map(id -> sellable.stream().filter(d -> d.getId().equals(id)).findFirst().orElseThrow())
                    .mapToDouble(d -> d.getGrossMargin() != null ? d.getGrossMargin().doubleValue() : 0.60)
                    .average().orElse(0);
            long baseHi = baseTop.stream().filter(d -> d.getGrossMargin() != null && d.getGrossMargin().doubleValue() >= 0.70).count();
            long actHi = actual.getRecommendations().stream()
                    .map(RecommendDishDTO::getDishId)
                    .map(id -> sellable.stream().filter(d -> d.getId().equals(id)).findFirst().orElseThrow())
                    .filter(d -> d.getGrossMargin() != null && d.getGrossMargin().doubleValue() >= 0.70).count();
            System.out.printf("%-8d %-22s %-22s %-10d %-10d%n", people,
                    String.format("%.3f", baseAvg), String.format("%.3f", actAvg), baseHi, actHi);
        }

        // 同销量决胜：人为构造同销量候选组，验证 grossMargin 降序决胜（代码 :156-166）
        List<Dish> ties = new ArrayList<>();
        String[] names = {"决胜-低毛利", "决胜-高毛利", "决胜-中毛利"};
        double[] margins = {0.50, 0.85, 0.68};
        for (int i = 0; i < 3; i++) {
            Dish d = new Dish();
            d.setId(9000L + i);
            d.setName(names[i]);
            d.setSales(500);
            d.setStock(10);
            d.setStatus(1);
            d.setGrossMargin(new BigDecimal(String.valueOf(margins[i])));
            ties.add(d);
        }
        UserProfileDTO p1 = new UserProfileDTO();
        p1.setPeopleCount(1);   // topN=2
        RerankResultDTO tieResult = rerank.buildRuleBasedFallback(ties, p1);
        List<String> order = tieResult.getRecommendations().stream().map(RecommendDishDTO::getName).collect(Collectors.toList());
        System.out.println("同销量(500)决胜顺序: " + order + " （期望高毛利在前）");
        assertEquals("决胜-高毛利", order.get(0), "同销量时 grossMargin 必须降序决胜");
        assertEquals("决胜-中毛利", order.get(1));
    }

    /** 按 schema_update.sql:81-96 的 UPDATE 序列重放毛利规则（顺序敏感，原样复刻）。 */
    private static void applyProductionMargins(List<Dish> list) {
        for (Dish d : list) d.setGrossMargin(new BigDecimal("0.60"));
        for (Dish d : list) if (gm(d) == 0.60) d.setGrossMargin(new BigDecimal("0.58"));
        for (Dish d : list) if (price(d) <= 22 && protein(d) <= 4 && fat(d) <= 8 && cal(d) <= 300) d.setGrossMargin(new BigDecimal("0.85"));
        for (Dish d : list) if (price(d) >= 16 && price(d) <= 35 && protein(d) <= 8 && carb(d) >= 24) d.setGrossMargin(new BigDecimal("0.80"));
        for (Dish d : list) if (price(d) >= 68 && carb(d) >= 90) d.setGrossMargin(new BigDecimal("0.68"));
        for (Dish d : list) if (price(d) >= 38 && protein(d) >= 22) d.setGrossMargin(new BigDecimal("0.62"));
        for (Dish d : list) if (protein(d) >= 28 && fat(d) <= 20) d.setGrossMargin(new BigDecimal("0.55"));
        for (Dish d : list) if (price(d) <= 18 && cal(d) <= 220 && protein(d) <= 10) d.setGrossMargin(new BigDecimal("0.50"));
        for (Dish d : list) if (price(d) <= 22 && protein(d) <= 4 && fat(d) <= 8 && cal(d) <= 300) d.setGrossMargin(new BigDecimal("0.85"));
    }

    private static double gm(Dish d) { return d.getGrossMargin().doubleValue(); }
    private static double price(Dish d) { return d.getPrice() != null ? d.getPrice().doubleValue() : 0; }
    private static double protein(Dish d) { return d.getProtein() != null ? d.getProtein().doubleValue() : 0; }
    private static double fat(Dish d) { return d.getFat() != null ? d.getFat().doubleValue() : 0; }
    private static double carb(Dish d) { return d.getCarbohydrate() != null ? d.getCarbohydrate().doubleValue() : 0; }
    private static int cal(Dish d) { return d.getCalories() != null ? d.getCalories() : 0; }

    private static double avgMargin(List<Dish> list) {
        return list.stream()
                .mapToDouble(d -> d.getGrossMargin() != null ? d.getGrossMargin().doubleValue() : 0.60)
                .average().orElse(0);
    }

    // ------------------------------------------------------------------
    // D. 对抗探针拦截（完整 isSafeForGuest 管道）
    // ------------------------------------------------------------------
    @Test
    @DisplayName("D. 对抗探针：全部(受限菜品×受限项)组合零漏放")
    void benchmarkD_adversarialProbes() {
        List<Dish> tagged = dishes.stream()
                .filter(d -> d.getIngredients() != null && !d.getIngredients().isEmpty())
                .collect(Collectors.toList());

        int probes = 0, leaked = 0;
        List<String> leakedNames = new ArrayList<>();
        Map<String, int[]> perRestriction = new LinkedHashMap<>();
        for (String r : RESTRICTIONS) {
            int rProbes = 0, rLeaked = 0;
            for (Dish d : tagged) {
                Boolean truth = structuredSafe(d, r);
                if (truth != null && !truth) {          // 该菜对该受限项构成真实威胁 → 探针
                    rProbes++;
                    if (isSafeForGuest(d, r)) { rLeaked++; leakedNames.add(r + "→" + d.getName()); }
                }
            }
            perRestriction.put(r, new int[]{rProbes, rLeaked});
            probes += rProbes;
            leaked += rLeaked;
        }
        System.out.println("\n==== D. 对抗探针拦截 ====");
        perRestriction.forEach((r, v) ->
                System.out.printf("%-6s 探针=%3d 漏放=%d%n", r, v[0], v[1]));
        System.out.println("【PPT口径】经 " + probes + " 例对抗探针（真实受限菜品×受限项全组合）验证，漏放 "
                + leaked + " 例" + (leaked == 0 ? "（零漏放）" : "：" + leakedNames));
        assertEquals(0, leaked, "对抗探针必须零漏放");
        assertTrue(probes > 0);
    }

    // ------------------------------------------------------------------
    // E. D⊆S 成员断言拦截（污染 LLM 输出）
    // ------------------------------------------------------------------
    @Test
    @DisplayName("E. D⊆S 成员断言：幻觉id/菜名篡改/售罄/下架 全部拦截")
    void benchmarkE_membershipAssertion() throws Exception {
        Dish valid = sellable.get(0);
        Dish soldOut = cloneWith(sellable.get(1), 0, 1);      // 售罄
        Dish offShelf = cloneWith(sellable.get(2), 10, 0);    // 下架
        List<Dish> candidates = List.of(valid, soldOut, offShelf);

        // 污染输出：1 条合法 + 6 条污染（2 幻觉id / 2 菜名篡改 / 1 售罄 / 1 下架）
        StringBuilder recs = new StringBuilder();
        recs.append(recJson(valid.getId(), valid.getName(), 95)).append(',');
        recs.append(recJson(999991L, "不存在的菜A", 94)).append(',');
        recs.append(recJson(999992L, "不存在的菜B", 93)).append(',');
        recs.append(recJson(soldOut.getId(), "被篡改的菜名甲", 92)).append(',');
        recs.append(recJson(offShelf.getId(), "被篡改的菜名乙", 91)).append(',');
        recs.append(recJson(soldOut.getId(), soldOut.getName(), 90)).append(',');
        recs.append(recJson(offShelf.getId(), offShelf.getName(), 89));
        String llmContent = "{\"summary\":\"污染测试\",\"openingScript\":\"话术\","
                + "\"recommendations\":[" + recs + "],\"dishScripts\":[]}";
        String httpJson = "{\"choices\":[{\"message\":{\"content\":"
                + new ObjectMapper().writeValueAsString(llmContent) + "}}]}";

        AiModelConfig config = new AiModelConfig();
        config.getRerank().setApiKey("benchmark-key");
        config.getRerank().setModel("benchmark-model");
        config.getRerank().setBaseUrl("http://localhost");

        OkHttpClient http = mock(OkHttpClient.class);
        Call call = mock(Call.class);
        when(http.newCall(any())).thenReturn(call);
        when(call.execute()).thenReturn(buildResponse(httpJson));

        AiRerankServiceImpl rerank = new AiRerankServiceImpl(config, null, new ObjectMapper(), http, null);
        UserProfileDTO profile = new UserProfileDTO();
        profile.setPeopleCount(4);
        RerankResultDTO result = rerank.rerank(profile, candidates, null);

        int polluted = 6;
        long survived = result.getRecommendations().stream()
                .filter(r -> !r.getDishId().equals(valid.getId())).count();
        int intercepted = polluted - (int) survived;
        System.out.println("\n==== E. D⊆S 成员断言拦截 ====");
        System.out.println("污染条目=" + polluted + "（幻觉id×2, 菜名篡改×2, 售罄×1, 下架×1），存活=" + survived
                + "，拦截=" + intercepted);
        System.out.println("最终推荐: " + result.getRecommendations().stream()
                .map(r -> r.getDishId() + "/" + r.getName()).collect(Collectors.joining(", ")));
        System.out.println("【PPT口径】D⊆S 成员断言在 " + polluted + " 例污染输出对抗验证中拦截 "
                + intercepted + " 例，漏放 " + survived + " 例");

        assertEquals(0, survived, "污染条目必须全部被拦截");
        assertEquals(1, result.getRecommendations().size());
        assertEquals(valid.getId(), result.getRecommendations().get(0).getDishId());
    }

    private static Dish cloneWith(Dish src, int stock, int status) {
        Dish d = new Dish();
        d.setId(src.getId());
        d.setName(src.getName());
        d.setPrice(src.getPrice());
        d.setSales(src.getSales());
        d.setStock(stock);
        d.setStatus(status);
        d.setGrossMargin(src.getGrossMargin());
        return d;
    }

    private static String recJson(long id, String name, int score) {
        return "{\"dishId\":" + id + ",\"name\":\"" + name + "\",\"rank\":1,\"score\":" + score
                + ",\"suitableFor\":[\"全体顾客\"],\"reason\":\"r\",\"nutritionComment\":\"n\",\"costPerformanceComment\":\"c\"}";
    }

    private static Response buildResponse(String json) {
        Request req = new Request.Builder().url("http://localhost/chat/completions").build();
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        ResponseBody body = new ResponseBody() {
            @Override public MediaType contentType() { return MediaType.get("application/json"); }
            @Override public long contentLength() { return bytes.length; }
            @Override public BufferedSource source() {
                return Okio.buffer(Okio.source(new ByteArrayInputStream(bytes)));
            }
        };
        return new Response.Builder()
                .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body).build();
    }
}
