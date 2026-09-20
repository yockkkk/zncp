# Project: 餐饮AI多智能体控制系统 (Restaurant AI Multi-Agent Control System) - 100% Real Business Data-Driven Multi-Agent BI Pipeline

## Architecture Overview
The system bridges customer self-service, kitchen & staff real-time orchestration, and owner business intelligence:
1. **Backend (`food-recommend-backend`)**:
   - Spring Boot 3 (Java 17), Spring Security 6, MyBatis-Plus, MySQL 8 / H2, WebSocket STOMP broker.
   - Core services: `WaiterNotificationServiceImpl` (batch lifecycle & event store), `CustomerDiningServiceImpl` (cart, orders & dining session), `OwnerCustomerServiceImpl` (customer archive & traceability), `OwnerBiServiceImpl` & `OwnerBiToolRegistry` (BI dashboard & revenue calculation).
   - 5-Agent Copilot BI Engine: `DataQueryAgent` -> `DataAnalysisAgent` -> `UserProfileAgent` / `VisualizationAgent` -> `ReportAgent`.
2. **WeChat Mini-Program (`food-recommend-miniprogram`)**:
   - Native WeChat Mini-Program for diners: `pages/dining/` (ordering, cart, copilot drawer), `pages/index/` (table entry & status), `pages/order-history/` (history orders).
3. **Admin Web Frontend (`food-recommend-frontend`)**:
   - Vue 3 + Vite, Element Plus, Pinia: `KitchenKdsView.vue` (kitchen production display screen), `WaiterOrdersView.vue` (waiter batch service & dish returns), `OwnerRecordsView.vue` (AI recommendations & autonomous ordering logs), `OwnerCustomerView.vue` (customer consumption archive), `OwnerDashboardView.vue` (BI analytics & revenue dashboard).

## 5-Agent BI Engine Architecture

The project refactors the Restaurant Management System (specifically Admin Owner BI Consultant and Data Dashboard) into a 100% real business data-driven multi-agent system.
It establishes a decoupled 5-Agent pipeline:
```
User Natural Language Question
       │
       ▼
1. DataQueryAgent
   - Semantic Intent Recognition (INGREDIENT_QUERY, HEADCOUNT_QUERY, TREND_QUERY, PROFILE_QUERY, REVENUE_QUERY, TURNOVER_QUERY)
   - Dynamic Date Range Extraction (today, yesterday, 7d, 30d, all-time)
   - Canonical Entity Mapping (pork, beef, chicken, egg, seafood, tomato)
   - Real Database Execution via DataAnalyticsMapper / OwnerBiToolRegistry
       │
       ▼
2. DataAnalysisAgent
   - Strict Math Engine (SUM, COUNT, AVG, MIN, MAX, Ratios, Percentages)
   - R6 Metric Semantics Integrity (Dish Servings vs Ingredient Dish Servings vs Estimated BOM)
   - R7 Metric Definition Registry resolution
   - R8 Data Lineage tracking (User Question -> Intent -> Metric -> SQL -> Raw Records -> Calculation -> Report)
   - R4 Anti-Hallucination Guard (if recordCount == 0 -> "当前系统中没有足够的真实数据支持该结论。")
       │
       ├─────────────────────────────────┐
       ▼                                 ▼
3. UserProfileAgent               4. VisualizationAgent
   (for PROFILE_QUERY)               (for Trend & Distribution queries)
   - Real demographic & lifestyle    - Binds 100% real datasets into
     metrics from customer_global_     ECharts options (Bar, Line, Pie)
     profile & customer_profile      - Zero mock factors, zero interpolation
   - Distinct customer counts        - Generates CSV export dataset
       │                                 │
       └────────────────┬────────────────┘
                        ▼
5. ReportAgent
   - Assembles 3-Tier Structured Report:
     1. 【真实数据】(Data sources, filters, record count, time range, data type)
     2. 【计算结果】(Traceable formulas, math breakdowns, exact values)
     3. 【AI研判分析】(Objective business insights, no baseless guesses)
   - Real ThoughtStepVO list with measured execution durations
   - Compiles GenerativeWidgetVO & DeepLinkVO
       │
       ▼
OwnerCopilotChatResponse -> Rendered in OwnerCopilotDrawer.vue
```

## Feature Inventory
<<<<<<< HEAD
| # | Feature | Description | Milestone | Source | Status |
|---|---------|-------------|-----------|--------|--------|
| 1 | Single-dish Stateless & Batch Flow | Remove individual dish progress states; card only provides [开始备菜/烹饪] and [一键完成上菜]; tabs strictly split into ACTIVE and COMPLETED | M1 | R1, survey | PLANNED |
| 2 | Dish Return Recalculation | Dish return with secondary confirm; dynamically recalculate batch totalQuantity & totalAmount excluding RETURNED items | M1 | R1, survey | PLANNED |
| 3 | Rush Mechanism Abolition | Completely remove rush buttons, chips, chimes, and DISH_RUSH / ORDER_RUSH events across miniprogram, frontend, and backend | M1 | R1, survey | PLANNED |
| 4 | Zombie Order & Timer Fix | Stop unbounded Date.now() ticking for completed orders; display static completion timestamp; clean database test rush/zombie records | M1 | R1, survey | PLANNED |
| 5 | Instant Admin Order Penetration | Expose admin order penetration query (/owner/orders or direct batch access); ensure A01 and newly submitted batches are instantly visible | M2 | R2, survey | PLANNED |
| 6 | OpenID & Table Search Fix | Preserve session openid during submitOrder; enable case-insensitive tableNumber search in customer list & traceability without LIMIT truncation | M2 | R2, survey | PLANNED |
| 7 | Unified Timestamp Formatting | Normalize all ISO nanosecond strings to uniform `YYYY-MM-DD HH:mm:ss` across backend Jackson, DTOs, and frontend formatters | M2 | R2, survey | PLANNED |
| 8 | Customer vs Dashboard Revenue Alignment | Restrict customer totalSpend calculation strictly to SERVED/COMPLETED/PAID; align 100% with dashboard total sales (¥1,109.00) | M3 | R3, survey | PLANNED |
| 9 | Precise AI vs Autonomous Separation | DTO attribution metadata; recommendation card strictly counts real AI hits; autonomous dishes separated into '顾客自主加菜' | M4 | R4, survey | PLANNED |
| 10 | Full-Stack E2E Quality & Build Gate | 100% backend JUnit test pass, miniprogram tests pass, frontend build/lint pass, and forensic audit clean | M5 | R5, survey | PLANNED |
=======
>>>>>>> 86890d1 (feat(owner-bi): implement 100% real business data-driven 5-agent copilot pipeline (Cases 1-8, R1-R8))

| # | Feature | Description | Milestone | Source |
|---|---------|-------------|-----------|--------|
| 1 | F1: Ingredient Query API & SQL | Query dish.ingredients (pork, beef, chicken, egg, seafood) linked with orders | M1 | Survey E1/E2 |
| 2 | F2: Tomato Keyword & Dish Matching | Match dishes by name ('番茄' / '西红柿') and join completed orders | M1 | Survey E1 |
| 3 | F3: Dining Headcount & Party Size SQL | Query dining_session.party_size and distinct valid dates | M1 | Survey E1 |
| 4 | F4: Dynamic Date Range & Time-Series | Support dynamic intervals (today, 7d, 30d) with GROUP BY DATE | M1 | Survey E1 |
| 5 | F5: ToolRegistry Cleanup | Eliminate mockFactors and hardcoded waiter losses in OwnerBiToolRegistry | M1 | Survey E2 |
| 6 | F6: DataQueryAgent Service | Semantic intent & entity resolution invoking real ToolRegistry methods | M1 | Survey E2 |
| 7 | F7: Metric Definition Registry | Centralized registry for metric, displayName, definition, sourceTables, unit, dataType (R7) | M2 | Request R7 |
| 8 | F8: Strict Math Engine | Mathematical aggregation (SUM, COUNT, exact AVG = total / validDays) (R2) | M2 | Request R2 |
| 9 | F9: Metric Semantics Enforcement | Distinguish dish servings, ingredient-associated servings, and theoretical BOM (R6) | M2 | Request R6 |
| 10 | F10: Data Lineage Tracking | Attach traceable lineage metadata to every analysis result (R8) | M2 | Request R8 |
| 11 | F11: Anti-Hallucination Safe Guard | Return verbatim "当前系统中没有足够的真实数据支持该结论。" on empty data (R4) | M2 | Request R4 |
| 12 | F12: ReportAgent 3-Tier Narrative | Assemble 【真实数据】+ 【计算结果】+ 【AI研判分析】 and real thought durations | M2 | Survey E2 |
| 13 | F13: UserProfileAgent | Query customer_global_profile for real diet lifestyles, allergens, avoidance | M3 | Survey E1/E2 |
| 14 | F14: VisualizationAgent Real ECharts | Bind real database rows to Bar, Line, Pie ECharts with CSV export data | M3 | Survey E2/E3 |
| 15 | F15: Frontend 3-Tier Card Rendering | Upgrade OwnerCopilotDrawer.vue with 3-tier structured cards and lineage badge | M4 | Survey E3 |
| 16 | F16: Frontend Mock Data Purge | Remove fake score formulas (95 - idx*4) and default strings in OwnerRecordsView.vue | M4 | Survey E3 |
| 17 | F17: E2E Integration Test Suite | Automated test suite validating Cases 1 to 8 and Tiers 1-4 | M5 | Request R5 |
| 18 | F18: Production Cloud Deployment | Hot-update backend jar & frontend dist to hynu.site with health check | M5 | Request R5 |
| 19 | F19: Strict Git Commit & Push | Commit with author/committer starflowerH <codel323529@163.com> and push to origin/main | M5 | Request R5 |

## Milestones

| # | Name | Scope | Dependencies | Status |
|---|------|-------|-------------|--------|
<<<<<<< HEAD
| M1 | Batch-level Order Lifecycle & Rush Abolition | Features 1-4: Single-dish stateless batch flow, dish return recalculation, rush removal, timer & zombie fix | None | IN_PROGRESS |
| M2 | Admin Penetration Query & Timestamp Normalization | Features 5-7: Admin order query, session openid preservation, table search fix, uniform YYYY-MM-DD HH:mm:ss | M1 | PLANNED |
| M3 | Customer Consumption & Dashboard Revenue Reconciliation | Feature 8: Strict SERVED/COMPLETED revenue closing; customer totalSpend exactly equals dashboard revenue | M1 | PLANNED |
| M4 | AI Recommendation Adoption & Self-Ordering Separation | Feature 9: DTO attribution metadata, adoption counting fix, autonomous dishes separate card | M2, M3 | PLANNED |
| M5 | E2E Quality Gate, Build Verification & Forensic Audit | Feature 10: Tiers 1-4 E2E verification, Tier 5 hardening, build & audit verification | M1, M2, M3, M4 | PLANNED |

---

## Interface Contracts

### 1. Batch Order Lifecycle & Return Contract
- Batch Flow Transitions:
  - `PENDING` -> 【开始备菜/烹饪】 -> `CONFIRMED`
  - `CONFIRMED` -> 【一键完成上菜】 -> `SERVED`
  - Order categories: `ACTIVE` (`PENDING`, `CONFIRMED`) vs `COMPLETED` (`SERVED`, `COMPLETED`).
- Single Dish Return:
  - `PUT /api/waiter/orders/{orderId}/items/{dishId}/status?status=RETURNED`
  - Returns updated `WaiterOrderDTO` where `totalQuantity` and `totalAmount` strictly exclude items with `dishStatus == "RETURNED"`.

### 2. Admin Order Penetration & Traceability Contract
- Admin Order Query:
  - `GET /api/waiter/orders` (authorized for `OWNER`, `ADMIN`, `WAITER`) or `/api/owner/orders`
  - Query parameters: `storeId`, `status`, `tableNumber`, `keyword`
- Customer Search:
  - `GET /api/owner/customers?keyword=A01` matches `lastTableNumber` case-insensitively.
- Timestamp Format:
  - All datetime fields serialized as `YYYY-MM-DD HH:mm:ss`.

### 3. Revenue Reconciliation Contract
- Benchmark status: `status IN ('SERVED', 'COMPLETED', 'PAID')`
- Discrepancy invariant:
  $$\sum_{\text{customers}} \text{totalSpend} \equiv \text{Dashboard Total Realized Revenue} = ¥1,109.00$$
- In-flight orders (`PENDING`, `CONFIRMED`) are strictly excluded from realized customer spend.

### 4. Recommendation Attribution Contract
- `CustomerOrderItemDTO`:
  - `Boolean isAiRecommended`
  - `String source` (`"AI_RECOMMENDATION"` | `"CUSTOMER_SELF"` | `"MENU_SELF"`)
  - `Long recommendationId`
- Adoption Counting Invariant:
  - AI adopted count = number of items in recommendation that match AI suggested dishes.
  - Autonomous dishes listed under "顾客自主加菜" with count 0 in AI recommendation adoption.

---

## Code Layout
- Backend:
  - `food-recommend-backend/src/main/java/com/example/foodrecommend/controller/`
  - `food-recommend-backend/src/main/java/com/example/foodrecommend/service/impl/`
  - `food-recommend-backend/src/main/java/com/example/foodrecommend/dto/`
  - `food-recommend-backend/src/main/resources/db/`
  - `food-recommend-backend/src/test/java/com/example/foodrecommend/`
- Frontend:
  - `food-recommend-frontend/src/views/` (`KitchenKdsView.vue`, `WaiterOrdersView.vue`, `OwnerCustomerView.vue`, `OwnerRecordsView.vue`)
  - `food-recommend-frontend/src/composables/` (`useRealtimeOrders.js`)
  - `food-recommend-frontend/src/router/`
- Miniprogram:
  - `food-recommend-miniprogram/pages/dining/`
  - `food-recommend-miniprogram/pages/index/`
  - `food-recommend-miniprogram/test/`
=======
| 1 | M1: Engineering Data APIs & Tool Registry | DataAnalyticsMapper, SQL methods, ToolRegistry mock cleanup, DataQueryAgent | none | IN_PROGRESS |
| 2 | M2: Strict Math Engine, Metric Registry & 3-Layer Report | MetricDefinitionRegistry, DataAnalysisAgent, DataLineageVO, ReportAgent, OwnerBiServiceImpl refactor | M1 | PLANNED |
| 3 | M3: Real Customer Profile & Generative Visualization | UserProfileAgent, VisualizationAgent, real dynamic ECharts binding | M2 | PLANNED |
| 4 | M4: Admin Frontend BI Dashboard & Zero-Hardcoding Cleanup | OwnerCopilotDrawer 3-tier cards, OwnerRecordsView mock cleanup, build check | M3 | PLANNED |
| 5 | M5: E2E Verification, Production Cloud Deployment & Git Push | E2E test pass (Cases 1-8), cloud deployment to hynu.site, git commit & push | M4 | PLANNED |

## Interface Contracts

### 1. DataQueryAgent ↔ ToolRegistry & DataAnalyticsMapper
```java
public interface DataAnalyticsMapper {
    IngredientConsumptionVO queryIngredientConsumption(String tag, String keyword, LocalDateTime start, LocalDateTime end);
    List<DailyDiningTrendVO> queryDailyDiningTrend(LocalDateTime start, LocalDateTime end);
    List<IngredientServingsVO> queryAllIngredientServings(LocalDateTime start, LocalDateTime end);
    DiningHeadcountStatsVO queryHeadcountStats(LocalDateTime start, LocalDateTime end);
    CustomerProfilesSummaryVO queryCustomerProfiles();
}
```

### 2. DataAnalysisAgent ↔ MetricDefinitionRegistry & DataLineage
```java
public class MetricDefinitionRegistry {
    public static MetricDefinition resolve(String metricCode);
}

public class AnalysisResultVO {
    private String metricCode;
    private Object aggregatedValue;
    private Map<String, Object> mathBreakdown;
    private boolean hasEnoughData;
    private DataLineageVO dataLineage;
}
```

### 3. ReportAgent ↔ Frontend OwnerCopilotDrawer
```json
{
  "conversationId": "uuid",
  "query": "有几个人吃了猪肉",
  "narrative": "【真实数据】...\n\n【计算结果】...\n\n【AI研判分析】...",
  "structuredReport": {
    "realData": { "source": "dish, recommendation_feedback", "recordCount": 31, "timeRange": "全部历史" },
    "calculation": { "formula": "含猪肉菜品出餐共 34 份，涉及就餐批次 28 批", "result": "34 份" },
    "aiAnalysis": { "insight": "猪肉类菜品占总肉类出餐量的 38%，建议保持供应链稳定。" }
  },
  "dataLineage": {
    "metricCode": "INGREDIENT_DISH_SERVINGS",
    "metricName": "食材关联菜品出餐份数",
    "dataType": "ACTUAL",
    "sources": "dish, recommendation_feedback, dining_session"
  },
  "thoughtSteps": [
    { "stepName": "1. 真实数据检索", "description": "执行 SQL 检索包含 pork 标签的菜品销售流水", "executionDurationMs": 28 },
    { "stepName": "2. 严谨统计计算", "description": "聚合出餐份数与关联就餐批次", "executionDurationMs": 14 }
  ],
  "generativeWidgets": [
    { "widgetType": "BAR_CHART", "title": "含猪肉菜品出餐明细", "echartsOption": { ... }, "exportData": { ... } }
  ]
}
```

## Code Layout

- Backend:
  - `food-recommend-backend/src/main/java/com/example/foodrecommend/agent/bi/`:
    - `DataQueryAgent.java`
    - `DataAnalysisAgent.java`
    - `UserProfileAgent.java`
    - `VisualizationAgent.java`
    - `ReportAgent.java`
    - `MetricDefinitionRegistry.java`
  - `food-recommend-backend/src/main/java/com/example/foodrecommend/mapper/`:
    - `DataAnalyticsMapper.java` (or custom XML mappers under `src/main/resources/mapper/`)
  - `food-recommend-backend/src/main/java/com/example/foodrecommend/service/`:
    - `OwnerBiToolRegistry.java`
    - `impl/OwnerBiServiceImpl.java`
  - `food-recommend-backend/src/main/java/com/example/foodrecommend/model/bi/`:
    - VO models (`DataLineageVO`, `StructuredReportVO`, `IngredientConsumptionVO`, etc.)
- Frontend:
  - `food-recommend-frontend/src/components/copilot/`:
    - `OwnerCopilotDrawer.vue` (3-tier cards, data lineage expander)
    - `GenerativeChartWidget.vue` (ECharts dynamic binding & CSV export)
  - `food-recommend-frontend/src/views/`:
    - `OwnerDashboardView.vue`
    - `OwnerRecordsView.vue` (cleanse mock score formulas and default strings)
- Tests:
  - `food-recommend-backend/src/test/java/com/example/foodrecommend/cases/`:
    - `OwnerBiCasesIntegrationTest.java` (Case 1 to Case 8 automated verification)
>>>>>>> 86890d1 (feat(owner-bi): implement 100% real business data-driven 5-agent copilot pipeline (Cases 1-8, R1-R8))
