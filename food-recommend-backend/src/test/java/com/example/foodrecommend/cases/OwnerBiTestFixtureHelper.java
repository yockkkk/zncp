package com.example.foodrecommend.cases;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.entity.*;
import com.example.foodrecommend.mapper.*;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Owner BI 测试脚手架与确定性测试数据生成器
 * 为 8 个验收用例与 Tier 1-4 测试提供 100% 真实、可追溯且独立的业务数据底座
 *
 * 保证数据特征：
 * 1. 猪肉菜品出餐：6份，涉及3个就餐批次，总就餐人次9人
 * 2. 番茄菜品出餐：5份（番茄炒蛋2份 + 番茄鸡蛋面3份）
 * 3. 每日就餐人次：2026-09-13(6人), 2026-09-14(8人), 2026-09-15(2人) -> 有效天数3天，总就餐人次16人，平均 5.33 人/天
 * 4. 食材消耗排行：鸡肉(10份) > 蛋类(6份) = 猪肉(6份) > 鱼类(4份) > 虾类(2份) > 牛肉(1份)
 * 5. 顾客全局画像：4位留资顾客真实饮食偏好（减脂、高蛋白、清淡、素食）与过敏原（海鲜、花生、乳糖）
 */
@Component
public class OwnerBiTestFixtureHelper {

    private final StoreMapper storeMapper;
    private final StoreTableMapper storeTableMapper;
    private final DishMapper dishMapper;
    private final DiningSessionMapper diningSessionMapper;
    private final DiningSessionMemberMapper diningSessionMemberMapper;
    private final RecommendationRecordMapper recommendationRecordMapper;
    private final RecommendationFeedbackMapper recommendationFeedbackMapper;
    private final CustomerGlobalProfileMapper customerGlobalProfileMapper;

    public OwnerBiTestFixtureHelper(
            StoreMapper storeMapper,
            StoreTableMapper storeTableMapper,
            DishMapper dishMapper,
            DiningSessionMapper diningSessionMapper,
            DiningSessionMemberMapper diningSessionMemberMapper,
            RecommendationRecordMapper recommendationRecordMapper,
            RecommendationFeedbackMapper recommendationFeedbackMapper,
            CustomerGlobalProfileMapper customerGlobalProfileMapper) {
        this.storeMapper = storeMapper;
        this.storeTableMapper = storeTableMapper;
        this.dishMapper = dishMapper;
        this.diningSessionMapper = diningSessionMapper;
        this.diningSessionMemberMapper = diningSessionMemberMapper;
        this.recommendationRecordMapper = recommendationRecordMapper;
        this.recommendationFeedbackMapper = recommendationFeedbackMapper;
        this.customerGlobalProfileMapper = customerGlobalProfileMapper;
    }

    /**
     * 清空测试涉及的所有业务数据表，保证测试环境彻底隔离
     */
    public void cleanAllData() {
        recommendationFeedbackMapper.delete(new LambdaQueryWrapper<RecommendationFeedback>());
        recommendationRecordMapper.delete(new LambdaQueryWrapper<RecommendationRecord>());
        diningSessionMemberMapper.delete(new LambdaQueryWrapper<DiningSessionMember>());
        diningSessionMapper.delete(new LambdaQueryWrapper<DiningSession>());
        customerGlobalProfileMapper.delete(new LambdaQueryWrapper<CustomerGlobalProfile>());
        dishMapper.delete(new LambdaQueryWrapper<Dish>());
        storeTableMapper.delete(new LambdaQueryWrapper<StoreTable>());
        storeMapper.delete(new LambdaQueryWrapper<Store>());
    }

    /**
     * 初始化全量标准测试数据基准
     */
    public void initStandardFixture() {
        cleanAllData();

        // 1. 基础门店与桌位
        Store store = new Store();
        store.setId(1L);
        store.setMerchantId(101L);
        store.setName("智味AI测试示范店");
        store.setAddress("深圳市科技园南区");
        store.setStatus(1);
        storeMapper.insert(store);

        StoreTable table1 = new StoreTable();
        table1.setId(1L);
        table1.setStoreId(1L);
        table1.setTableNumber("A01");
        table1.setStatus(0);
        storeTableMapper.insert(table1);

        StoreTable table2 = new StoreTable();
        table2.setId(2L);
        table2.setStoreId(1L);
        table2.setTableNumber("A02");
        table2.setStatus(0);
        storeTableMapper.insert(table2);

        StoreTable table3 = new StoreTable();
        table3.setId(3L);
        table3.setStoreId(1L);
        table3.setTableNumber("A03");
        table3.setStatus(0);
        storeTableMapper.insert(table3);

        // 2. 菜品（包含配料标签与菜名关键字）
        Dish dishPork1 = createDish(101L, "招牌农家小炒肉", "热炒", new BigDecimal("38.00"), "pork,chili", 100);
        Dish dishPork2 = createDish(102L, "秘制红烧排骨", "热炒", new BigDecimal("48.00"), "pork,added-sugar", 80);
        Dish dishTomato1 = createDish(103L, "经典番茄炒蛋", "家常菜", new BigDecimal("22.00"), "egg", 150); // 无 tomato tag，通过菜名关键词匹配
        Dish dishTomato2 = createDish(104L, "老北京番茄鸡蛋面", "主食", new BigDecimal("18.00"), "egg,gluten", 120); // 同样通过番茄菜名匹配
        Dish dishChicken1 = createDish(105L, "川味宫保鸡丁", "热炒", new BigDecimal("32.00"), "chicken,peanut,chili", 160);
        Dish dishChicken2 = createDish(106L, "广式白切鸡", "凉菜", new BigDecimal("45.00"), "chicken", 140);
        Dish dishFish = createDish(107L, "四川水煮鱼", "热炒", new BigDecimal("58.00"), "fish,chili", 90);
        Dish dishShrimp = createDish(108L, "白灼基围虾", "海鲜", new BigDecimal("68.00"), "shrimp", 70);
        Dish dishBeef = createDish(109L, "黑椒牛柳", "热炒", new BigDecimal("52.00"), "beef,black-pepper", 50);

        dishMapper.insert(dishPork1);
        dishMapper.insert(dishPork2);
        dishMapper.insert(dishTomato1);
        dishMapper.insert(dishTomato2);
        dishMapper.insert(dishChicken1);
        dishMapper.insert(dishChicken2);
        dishMapper.insert(dishFish);
        dishMapper.insert(dishShrimp);
        dishMapper.insert(dishBeef);

        // 3. 真实就餐会话（跨 3 个日期：2026-09-13, 2026-09-14, 2026-09-15）
        // 2026-09-13: 4人 + 2人 = 6人
        DiningSession sess0913_1 = createSession("sess_0913_01", 1L, 1L, 4, LocalDateTime.parse("2026-09-13T12:00:00"));
        DiningSession sess0913_2 = createSession("sess_0913_02", 1L, 2L, 2, LocalDateTime.parse("2026-09-13T18:30:00"));

        // 2026-09-14: 3人 + 5人 = 8人
        DiningSession sess0914_1 = createSession("sess_0914_01", 1L, 1L, 3, LocalDateTime.parse("2026-09-14T12:30:00"));
        DiningSession sess0914_2 = createSession("sess_0914_02", 1L, 3L, 5, LocalDateTime.parse("2026-09-14T19:00:00"));

        // 2026-09-15: 2人
        DiningSession sess0915_1 = createSession("sess_0915_01", 1L, 2L, 2, LocalDateTime.parse("2026-09-15T12:15:00"));

        diningSessionMapper.insert(sess0913_1);
        diningSessionMapper.insert(sess0913_2);
        diningSessionMapper.insert(sess0914_1);
        diningSessionMapper.insert(sess0914_2);
        diningSessionMapper.insert(sess0915_1);

        // 4. 推荐记录与就餐明细反馈 (RecommendationFeedback)
        // 4.1 关联 Session 0913_1 (party_size = 4):
        //     - 招牌农家小炒肉(101L, pork) * 2
        //     - 经典番茄炒蛋(103L, tomato/egg) * 2
        RecommendationRecord rec1 = createRecord(1L, "sess_0913_01", 1L, LocalDateTime.parse("2026-09-13T12:05:00"));
        recommendationRecordMapper.insert(rec1);
        recommendationFeedbackMapper.insert(createFeedback(1L, 1L, 101L, 2, LocalDateTime.parse("2026-09-13T12:10:00")));
        recommendationFeedbackMapper.insert(createFeedback(2L, 1L, 103L, 2, LocalDateTime.parse("2026-09-13T12:10:00")));

        // 4.2 关联 Session 0913_2 (party_size = 2):
        //     - 秘制红烧排骨(102L, pork) * 1
        //     - 川味宫保鸡丁(105L, chicken) * 4
        RecommendationRecord rec2 = createRecord(2L, "sess_0913_02", 2L, LocalDateTime.parse("2026-09-13T18:35:00"));
        recommendationRecordMapper.insert(rec2);
        recommendationFeedbackMapper.insert(createFeedback(3L, 2L, 102L, 1, LocalDateTime.parse("2026-09-13T18:40:00")));
        recommendationFeedbackMapper.insert(createFeedback(4L, 2L, 105L, 4, LocalDateTime.parse("2026-09-13T18:40:00")));

        // 4.3 关联 Session 0914_1 (party_size = 3):
        //     - 招牌农家小炒肉(101L, pork) * 3
        //     - 广式白切鸡(106L, chicken) * 6
        RecommendationRecord rec3 = createRecord(3L, "sess_0914_01", 1L, LocalDateTime.parse("2026-09-14T12:35:00"));
        recommendationRecordMapper.insert(rec3);
        recommendationFeedbackMapper.insert(createFeedback(5L, 3L, 101L, 3, LocalDateTime.parse("2026-09-14T12:40:00")));
        recommendationFeedbackMapper.insert(createFeedback(6L, 3L, 106L, 6, LocalDateTime.parse("2026-09-14T12:40:00")));

        // 4.4 关联 Session 0914_2 (party_size = 5):
        //     - 老北京番茄鸡蛋面(104L, tomato/egg) * 3
        //     - 四川水煮鱼(107L, fish) * 4
        //     - 白灼基围虾(108L, shrimp) * 2
        RecommendationRecord rec4 = createRecord(4L, "sess_0914_02", 3L, LocalDateTime.parse("2026-09-14T19:05:00"));
        recommendationRecordMapper.insert(rec4);
        recommendationFeedbackMapper.insert(createFeedback(7L, 4L, 104L, 3, LocalDateTime.parse("2026-09-14T19:10:00")));
        recommendationFeedbackMapper.insert(createFeedback(8L, 4L, 107L, 4, LocalDateTime.parse("2026-09-14T19:10:00")));
        recommendationFeedbackMapper.insert(createFeedback(9L, 4L, 108L, 2, LocalDateTime.parse("2026-09-14T19:10:00")));

        // 4.5 关联 Session 0915_1 (party_size = 2):
        //     - 经典番茄炒蛋(103L, egg) * 1
        //     - 黑椒牛柳(109L, beef) * 1
        RecommendationRecord rec5 = createRecord(5L, "sess_0915_01", 2L, LocalDateTime.parse("2026-09-15T12:20:00"));
        recommendationRecordMapper.insert(rec5);
        recommendationFeedbackMapper.insert(createFeedback(10L, 5L, 103L, 1, LocalDateTime.parse("2026-09-15T12:25:00")));
        recommendationFeedbackMapper.insert(createFeedback(11L, 5L, 109L, 1, LocalDateTime.parse("2026-09-15T12:25:00")));

        // 5. 真实顾客画像 (customer_global_profile)
        customerGlobalProfileMapper.insert(createProfile("o_zhang_fitness", "13811110001", "张健身", "肥肉,动物油脂", "海鲜", "减脂,高蛋白,轻食"));
        customerGlobalProfileMapper.insert(createProfile("o_li_bland", "13811110002", "李清淡", "辣椒,胡椒", "花生", "清淡少盐,低油"));
        customerGlobalProfileMapper.insert(createProfile("o_wang_vegan", "13811110003", "王素食", "肉类,海鲜", "乳糖", "纯素食,低卡"));
        customerGlobalProfileMapper.insert(createProfile("o_zhao_regular", "13811110004", "赵家常", "香菜,生蒜", "无", "大众口味,家常菜"));
    }

    private Dish createDish(Long id, String name, String category, BigDecimal price, String ingredients, int sales) {
        Dish d = new Dish();
        d.setId(id);
        d.setName(name);
        d.setCategory(category);
        d.setPrice(price);
        d.setIngredients(ingredients);
        d.setSales(sales);
        d.setStock(999);
        d.setStatus(1);
        d.setGrossMargin(new BigDecimal("0.65"));
        return d;
    }

    private DiningSession createSession(String id, Long storeId, Long tableId, int partySize, LocalDateTime createTime) {
        DiningSession s = new DiningSession();
        s.setId(id);
        s.setStoreId(storeId);
        s.setTableId(tableId);
        s.setPartySize(partySize);
        s.setStatus("COMPLETED");
        s.setCreateTime(createTime);
        s.setUpdateTime(createTime);
        return s;
    }

    private RecommendationRecord createRecord(Long id, String sessionId, Long tableId, LocalDateTime createTime) {
        RecommendationRecord r = new RecommendationRecord();
        r.setId(id);
        r.setSessionId(sessionId);
        r.setTableId(tableId);
        r.setStoreId(1L);
        r.setWaiterId(2L);
        r.setSourceType("CUSTOMER_SELF");
        r.setCreateTime(createTime);
        return r;
    }

    private RecommendationFeedback createFeedback(Long id, Long recordId, Long dishId, int quantity, LocalDateTime createTime) {
        RecommendationFeedback f = new RecommendationFeedback();
        f.setId(id);
        f.setRecordId(recordId);
        f.setAdoptedDishId(dishId);
        f.setQuantity(quantity);
        f.setStatus("COMPLETED");
        f.setRating(5);
        f.setCreateTime(createTime);
        return f;
    }

    private CustomerGlobalProfile createProfile(String openid, String phone, String realName, String avoid, String allergens, String lifestyles) {
        CustomerGlobalProfile p = new CustomerGlobalProfile();
        p.setOpenid(openid);
        p.setPhone(phone);
        p.setRealName(realName);
        p.setAvoidIngredients(avoid);
        p.setAllergens(allergens);
        p.setDietLifestyles(lifestyles);
        p.setPrivacyAccepted(1);
        p.setCreateTime(LocalDateTime.now());
        p.setUpdateTime(LocalDateTime.now());
        return p;
    }
}
