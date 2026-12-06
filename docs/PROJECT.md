# Project: 餐饮AI多智能体控制系统 (Restaurant AI Multi-Agent Control System) - Real Business Data-Driven Multi-Agent Architecture

## Architecture Overview
The system bridges customer self-service, kitchen & staff real-time orchestration, and owner business intelligence:
1. **Backend (`food-recommend-backend`)**:
   - Spring Boot 3.2.5 (Java 17), Spring Security 6, MyBatis-Plus, MySQL 8 / H2 in test, WebSocket STOMP broker, Qdrant vector database.
   - Core services: `WaiterNotificationServiceImpl` (batch lifecycle & event store), `CustomerDiningServiceImpl` (cart, orders & dining session), `OwnerCustomerServiceImpl` (customer archive & traceability), `OwnerBiServiceImpl` & `OwnerBiToolRegistry` (BI dashboard & revenue calculation).
   - Owner BI Engine: Single orchestrator `BiAgentOrchestrator` executing a multi-turn Function Calling loop across 32 tools defined in `BiToolCatalog`, backed by `OwnerBiToolRegistry` and `DataAnalyticsMapper`.
2. **WeChat Mini-Program (`food-recommend-miniprogram`)**:
   - Native WeChat Mini-Program for diners: `pages/dining/` (ordering, cart, copilot drawer), `pages/index/` (table entry & status), `pages/order-history/` (history orders).
3. **Admin Web Frontend (`food-recommend-frontend`)**:
   - Vue 3 + Vite, Element Plus, Pinia: `KitchenKdsView.vue` (kitchen production display screen), `WaiterOrdersView.vue` (waiter batch service & dish returns), `OwnerRecordsView.vue` (AI recommendations & autonomous ordering logs), `OwnerCustomerView.vue` (customer consumption archive), `OwnerDashboardView.vue` (BI analytics & revenue dashboard), `OwnerCopilotDrawer.vue` (Owner Copilot interactive drawer).

## Real 13-Agent Architecture Categorization

The system's 13 agents are categorized strictly according to their real backend implementation:
1. **Multi-turn Function Calling Orchestrators (2 Agents)**:
   - `Agent B3` (Owner BI Copilot): `BiAgentOrchestrator.java` (single orchestrator executing multi-turn Function Calling loops with 32 tools in `BiToolCatalog`, backed by `OwnerBiToolRegistry` and `DataAnalyticsMapper`).
   - `Agent B2` (Waiter Copilot): `WaiterAgentOrchestrator.java` + `WaiterToolCatalog` (9 tools for table status, rush, return approval, and waiter performance).
2. **Single-turn LLM Enhanced Services (4 Agents)**:
   - `Agent 0` (Voice Understanding): `VoiceUnderstandingServiceImpl.java` (DashScope ASR / LLM structured extraction with keyword rule fallback).
   - `Agent 1` (Multimodal Scene Perception): `ScenePerceptionServiceImpl.java` (DashScope Qwen-VL multimodal scene analysis with graceful null fallback).
   - `Agent 4` (Benefit Reranking): `AiRerankServiceImpl.java` (LLM-driven margin and preference reranking with rule-based fallback).
   - `Agent 5` (Scenario Script Generation): `ScriptGenerationServiceImpl.java` (waiter recommendation script synthesis; skipped if Agent 4 outputs script).
3. **Deterministic Algorithm & Hybrid Rule Engines (7 Agents)**:
   - `Agent B1` (Customer Dining Copilot): `AgentB1CustomerCopilotEngine.java` (1,962-line 5-tier fallback intent chain + 12-section deterministic rule engine + Submitted Order Guard + optional single-turn LLM slot helper).
   - `Agent 2` (Customer Profile Dynamic Synthesis): `UserProfileServiceImpl.java` (100% deterministic Java set merging, allergy/dietary intersection, and vector query synthesis).
   - `Agent 3` (Dish Matching & 4-Layer Safety Filters): `DishMatchingServiceImpl.java` (Qdrant vector recall + 4-layer hard safety filters: Halal, Allergens, Chronic diseases, Vegetarian + feedback boost).
   - `Agent A1` (Review Filtering & Noise Reduction): `AgentA1ReviewFilter.java` (dual-track architecture: lightweight LLM semantic extraction + deterministic rule pre-filter).
   - `Agent A2` (Tag Normalization & Ontology Alignment): `AgentA2TagNormalizer.java` (dual-track architecture: lightweight LLM alignment + real MySQL `dish_tag` 30 canonical tags and synonyms index fallback).
   - `Agent A3` (14-Day Exponential Half-Life Dynamic Evolution): `AgentA3DynamicEvolution.java` (100% mathematical decay model $w(t) = 0.5^{\Delta t / 14}$ + 3-level cold-start gate).
   - `Agent A4` (Merchant Advisory & Chef SOP): `AgentA4MerchantAdvisory.java` (100% deterministic 7-day sliding window anomaly detection + standard culinary SOP decision matrix).

---

## Owner BI Copilot Architecture (Single Orchestrator + Function Calling)

The Owner BI Copilot in `food-recommend-backend` uses a modern **Single Orchestrator + Function Calling Tool Routing** architecture located in package `com.example.foodrecommend.agent.bi.fc`.

### 1. Architectural Topology

```
             Owner Natural Language Query (OwnerCopilotChatRequest)
                                   │
                                   ▼
        ┌─────────────────────────────────────────────────────┐
        │        BiAgentOrchestrator (Single Orchestrator)     │
        └──────────────────────────┬──────────────────────────┘
                                   │ (Multi-round loop, maxRounds = 8)
                                   ▼
                          DeepSeekChatClient
                      (JSON Mode, deepseek-flash)
                                   │
             ┌─────────────────────┴─────────────────────┐
             │   Model Output: {"thought", "tool", "args"}│
             └─────────────────────┬─────────────────────┘
                                   │
         ┌─────────────────────────┼─────────────────────────┐
         ▼                         ▼                         ▼
   【Query & Analysis (12)】  【UI & Interaction (3)】  【Two-Phase Write (17)】
    OwnerBiToolRegistry          render_chart              CopilotActionService
    DataAnalyticsMapper            navigate                (Stage 1: preview card,
   (Type-safe bound SQL)        reply_directly             Stage 2: manual confirm)
         │                         │                         │
         └─────────────────────────┼─────────────────────────┘
                                   │ (Tool execution results appended to Messages)
                                   ▼
                          Next Round (round++)
                                   │
                                   ▼ (tool == reply_directly)
                     Assemble OwnerCopilotChatResponse
          (ThoughtStepVO list, GenerativeWidgetVO, DeepLinkVO)
                                   │
                                   ▼
             SSE Stream (/api/owner/copilot/chat/stream)
                                   │
                                   ▼
                       OwnerCopilotDrawer.vue
```

### 2. Core Components & Responsibilities
1. **`BiAgentOrchestrator.java` (1,212 lines)**:
   - Central control loop: maintains session conversation history, builds system prompts (`BiAgentContext`), and drives `DeepSeekChatClient`.
   - Iteration guard: strictly limits execution rounds (`round++ < maxRounds`, default 8 rounds) to prevent infinite tool loops.
   - Anti-hallucination guard: all business metrics and figures must originate from tool execution outputs; chart widgets validate data source linkage.
   - Honest error degradation: catches model timeout, quota depletion, or network failure and throws `BiAgentUnavailableException`, transparently informing the owner instead of generating fabricated numbers or mock fallbacks.
2. **`BiToolCatalog.java` (137 lines, 32 Predefined Tools)**:
   - **12 Query & Analysis Tools**:
     - `query_sales_aggregation`: Sales aggregate by dimension, interval, and dish filter.
     - `compare_ingredients`: Side-by-side consumption comparison across ingredients (pork, beef, chicken, egg, seafood, etc.).
     - `query_ingredient_detail`: Deep-dive consumption and sales breakdown for a single ingredient.
     - `query_all_ingredients_ranking`: Comprehensive consumption ranking of all kitchen ingredients.
     - `search_dishes`: Search dish catalog by name, category, or status.
     - `query_dish_reviews`: Query customer review sentiment and feedback tags for specific dishes.
     - `query_session_stats`: Dining session counts, turnover rates, and average party sizes.
     - `query_revenue_summary`: Realized revenue, gross sales, abnormal loss, and waiter loss breakdown.
     - `query_waiter_performance`: Waiter order counts, serving efficiency, and performance statistics.
     - `query_table_panorama`: Real-time table occupation, dining duration, and status panorama.
     - `query_abnormal_clear_logs`: Unsettled and abnormal clear table audit logs.
     - `query_customer_profiles`: Global customer dining profiles, dietary preferences, and allergen distributions.
   - **3 UI & Interaction Tools**:
     - `render_chart`: Dynamic ECharts binding supporting 9 chart types (`bar`, `line`, `pie`, `area`, `hbar`, `donut`, `rose`, `radar`, `dual_axis`) with strict data lineage binding.
     - `navigate`: Deep-link navigation cards directing the owner to specific admin views (`OwnerDashboardView`, `KitchenKdsView`, `OwnerRecordsView`).
     - `reply_directly`: Concludes the Function Calling loop and delivers the structured 3-tier narrative.
   - **17 Two-Phase Write Approval Tools**:
     - Dish management: `create_dish`, `update_dish`, `delete_dish`, `batch_update_dish_status`.
     - Table management: `create_table`, `update_table`, `delete_table`, `reset_table`, `clean_table`, `init_default_tables`, `abnormal_clear_table`.
     - Staff management: `create_staff`, `update_staff`, `update_staff_status`, `reset_staff_password`, `delete_staff`.
     - Quality anomaly resolution: `resolve_dish_anomaly`.
3. **`OwnerBiToolRegistry.java` (730 lines)**:
   - Tool execution gateway: routes tool calls to underlying domain mappers, parses arguments, and enforces parameter boundaries.
4. **`DataAnalyticsMapper.java` (544 lines)**:
   - High-performance, type-safe SQL query interface compatible with both MySQL 8 and in-memory H2.
   - Implements precise mathematical formulas: exact valid-day headcount averages, BOM recipe theoretical consumption, and dish sales aggregation.
5. **`CopilotStreamController.java` (160 lines)**:
   - Exposes `/api/owner/copilot/chat/stream` SSE endpoint to push intermediate thought frames (`ThoughtStepVO`) and final response payload (`OwnerCopilotChatResponse`) to `OwnerCopilotDrawer.vue`.

### 3. Design Rationale: Single Orchestrator + Tool Routing vs. 5-Agent Pipeline
| Architectural Dimension | Fictitious 5-Agent Pipeline | Real Single Orchestrator + FC Tool Routing |
|---|---|---|
| **Reasoning Flexibility** | Rigid sequential waterfall (Query -> Analysis -> Profile/Vis -> Report); incapable of iterative drill-down | Dynamic multi-round reasoning; LLM autonomously evaluates intermediate outputs and branches tool calls dynamically |
| **Data Integrity & Lineage** | Error and hallucination amplify exponentially across text handoffs between 5 distinct LLM agents | Strict separation of reasoning and calculation: LLM acts solely as planner/router; all arithmetic executed by audited SQL/Java code |
| **Security & Safety** | Risk of arbitrary Text-to-SQL injection; unbounded agent actions | Compile-time bounded type-safe tools; 17 destructive actions strictly gated behind `CopilotActionService` two-phase confirmation |
| **Performance & Latency** | Sequential startup and token overhead of 5 independent LLM calls; high latency | 1~3 targeted tool executions converge within seconds; real-time SSE streaming ensures responsive UI |

---

## Feature Inventory

| # | Feature | Description | Milestone | Source | Status |
|---|---------|-------------|-----------|--------|--------|
| 1 | Single-dish Stateless & Batch Flow | Remove individual dish progress states; card only provides [开始备菜/烹饪] and [一键完成上菜]; tabs strictly split into ACTIVE and COMPLETED | M1 | R1, survey | COMPLETED |
| 2 | Dish Return Recalculation | Dish return with secondary confirm; dynamically recalculate batch totalQuantity & totalAmount excluding RETURNED items | M1 | R1, survey | COMPLETED |
| 3 | Rush Mechanism Abolition | Completely remove rush buttons, chips, chimes, and DISH_RUSH / ORDER_RUSH events across miniprogram, frontend, and backend | M1 | R1, survey | COMPLETED |
| 4 | Zombie Order & Timer Fix | Stop unbounded Date.now() ticking for completed orders; display static completion timestamp; clean database test rush/zombie records | M1 | R1, survey | COMPLETED |
| 5 | Instant Admin Order Penetration | Expose admin order penetration query (/owner/orders or direct batch access); ensure A01 and newly submitted batches are instantly visible | M2 | R2, survey | COMPLETED |
| 6 | OpenID & Table Search Fix | Preserve session openid during submitOrder; enable case-insensitive tableNumber search in customer list & traceability without LIMIT truncation | M2 | R2, survey | COMPLETED |
| 7 | Unified Timestamp Formatting | Normalize all ISO nanosecond strings to uniform `YYYY-MM-DD HH:mm:ss` across backend Jackson, DTOs, and frontend formatters | M2 | R2, survey | COMPLETED |
| 8 | Customer vs Dashboard Revenue Alignment | Restrict customer totalSpend calculation strictly to SERVED/COMPLETED/PAID; align 100% with dashboard total sales (¥1,109.00) | M3 | R3, survey | COMPLETED |
| 9 | Precise AI vs Autonomous Separation | DTO attribution metadata; recommendation card strictly counts real AI hits; autonomous dishes separated into '顾客自主加菜' | M4 | R4, survey | COMPLETED |
| 10 | Full-Stack E2E Quality & Build Gate | 100% backend JUnit test pass, miniprogram tests pass, frontend build/lint pass, and forensic audit clean | M5 | R5, survey | COMPLETED |
| 11 | Docs Conflict Marker & Ghost Class Elimination | Eliminate Git conflict markers and all references to deprecated 5-Agent BI classes in `docs/` | Current Sprint | R1 | IN_PROGRESS |
| 12 | Architecture Calibration & Categorization | Accurately categorize 13 agents into 2 FC orchestrators, 4 single-turn LLM services, and 7 deterministic algorithm/rule engines | Current Sprint | R1 | IN_PROGRESS |
| 13 | Agent A1 Hybrid LLM + Rule Pre-filter | Upgrade `AgentA1ReviewFilter` to dual-track architecture: fast rule pre-filter + lightweight LLM semantic stripping | Current Sprint | R2 | PLANNED |
| 14 | Agent A2 Real Ontology Alignment | Upgrade `AgentA2TagNormalizer` to dual-track architecture: real MySQL `dish_tag` 30 canonical tags + synonyms index fallback | Current Sprint | R2 | PLANNED |
| 15 | Empirical Benchmark Test Suite | Construct `EvolutionAgentEmpiricalBenchmarkTest.java` with 20+ real complex customer reviews | Current Sprint | R4 | PLANNED |

### Current Sprint Milestones
| # | Name | Scope | Dependencies | Status |
|---|------|-------|-------------|--------|
| M1 | Documentation & Architecture Calibration | Features 11, 12 (`docs/PROJECT.md`, `docs/multi-agent-system.md`, `docs/whitepaper.md`) | none | IN_PROGRESS |
| M2 | Hybrid Real-Agent A1/A2 & Resilient Pipeline | Features 13, 14 (`AgentA1ReviewFilter`, `AgentA2TagNormalizer`, `DishEvolutionEngineImpl`, `schema.sql`) | none | PLANNED |
| M3 | Empirical Benchmark Test Suite & Regression | Feature 15 (`EvolutionAgentEmpiricalBenchmarkTest`, Maven test suite) | M2 | PLANNED |
| M4 | Final Quality Gate & Forensic Integrity Audit | Full test suite execution + Forensic Audit | M1, M2, M3 | PLANNED |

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

### 2. Admin Order Penetration & Revenue Reconciliation Contract
- Benchmark status: `status IN ('SERVED', 'COMPLETED', 'PAID')`
- Discrepancy invariant:
  $$\sum_{\text{customers}} \text{totalSpend} \equiv \text{Dashboard Total Realized Revenue} = ¥1,109.00$$
- In-flight orders (`PENDING`, `CONFIRMED`) are strictly excluded from realized customer spend.

### 3. Owner BI Function Calling Contract
- Endpoint: `POST /api/owner/copilot/chat/stream`
- Request payload:
  ```json
  {
    "conversationId": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
    "message": "分析最近7天牛肉和猪肉的消耗对比，并给出图表"
  }
  ```
- SSE Streaming events:
  - `thought`: intermediate execution frame (`ThoughtStepVO` with `stepName`, `description`, `durationMs`).
  - `message`: final complete `OwnerCopilotChatResponse` containing 3-tier narrative, data lineage, generative widgets (`render_chart`), and navigation links (`navigate`).

### 4. Agent A1: `ReviewFilterResult filter(String reviewContent)`
- **Input**: Raw review string (may contain colloquial terms, service/environment complaints).
- **Output**: `ReviewFilterResult` containing:
  - `boolean valid`: true if review contains genuine culinary commentary.
  - `String cleanedReview`: culinary-only review text stripped of service/ambiance complaints.
  - `String rejectReason`: reason if rejected (e.g. pure spam, purely service complaint).
- **Failure Mode**: Any network, timeout, or parsing error gracefully falls back to local fast filter and regex splitting.

### 5. Agent A2: `List<NormalizedTag> normalize(String culinaryReview)`
- **Input**: Cleaned culinary review string from A1.
- **Output**: `List<NormalizedTag>`:
  - `Long tagId`: 100% valid primary key matching `dish_tag.id` (1..30).
  - `String tagName`: Canonical tag name (e.g. "太咸", "偏淡", "鲜嫩多汁", "分量充足").
  - `String dimension`: Dimension category ("FLAVOR", "TEXTURE", "SPICE", "PORTION", "TEMP", "FRESH").
  - `Integer polarity`: +1 (positive attribute) or -1 (negative attribute).
  - `Double weight`: Confidence weight [0.0, 1.0].
- **Invariant**: Strict prohibition of `hashCode % 10000 + 1` or any invented IDs. Every `tagId` must exist in `dish_tag`.
- **Negation Rule**: Negative phrases like "不太咸", "不是很辣" must invert or negate the attribution, never misclassifying "不太咸" as negative "太咸(-1)".

---

## Code Layout

- Backend (`food-recommend-backend`):
  - Owner BI Copilot:
    - `src/main/java/com/example/foodrecommend/agent/bi/fc/BiAgentOrchestrator.java`
    - `src/main/java/com/example/foodrecommend/agent/bi/fc/BiToolCatalog.java`
    - `src/main/java/com/example/foodrecommend/service/OwnerBiToolRegistry.java`
    - `src/main/java/com/example/foodrecommend/service/impl/OwnerBiServiceImpl.java`
    - `src/main/java/com/example/foodrecommend/mapper/DataAnalyticsMapper.java`
    - `src/main/java/com/example/foodrecommend/controller/CopilotStreamController.java`
  - Waiter Copilot:
    - `src/main/java/com/example/foodrecommend/agent/waiter/fc/WaiterAgentOrchestrator.java`
    - `src/main/java/com/example/foodrecommend/agent/waiter/fc/WaiterToolCatalog.java`
  - Recommendation & Evolution Agents:
    - `src/main/java/com/example/foodrecommend/engine/AgentB1CustomerCopilotEngine.java`
    - `src/main/java/com/example/foodrecommend/service/impl/VoiceUnderstandingServiceImpl.java`
    - `src/main/java/com/example/foodrecommend/service/impl/ScenePerceptionServiceImpl.java`
    - `src/main/java/com/example/foodrecommend/service/impl/UserProfileServiceImpl.java`
    - `src/main/java/com/example/foodrecommend/service/impl/DishMatchingServiceImpl.java`
    - `src/main/java/com/example/foodrecommend/service/impl/AiRerankServiceImpl.java`
    - `src/main/java/com/example/foodrecommend/service/impl/ScriptGenerationServiceImpl.java`
    - `src/main/java/com/example/foodrecommend/engine/AgentA1ReviewFilter.java`
    - `src/main/java/com/example/foodrecommend/engine/AgentA2TagNormalizer.java`
    - `src/main/java/com/example/foodrecommend/engine/AgentA3DynamicEvolution.java`
    - `src/main/java/com/example/foodrecommend/engine/AgentA4MerchantAdvisory.java`
    - `src/main/java/com/example/foodrecommend/service/impl/DishEvolutionEngineImpl.java`
    - `src/main/java/com/example/foodrecommend/listener/DishEvolutionEventListener.java`
- Frontend (`food-recommend-frontend`):
  - `src/views/OwnerDashboardView.vue`
  - `src/views/KitchenKdsView.vue`
  - `src/views/WaiterOrdersView.vue`
  - `src/views/OwnerRecordsView.vue`
  - `src/views/OwnerCustomerView.vue`
  - `src/components/copilot/OwnerCopilotDrawer.vue`
  - `src/components/copilot/GenerativeChartWidget.vue`
- Miniprogram (`food-recommend-miniprogram`):
  - `pages/dining/`
  - `pages/index/`
  - `pages/order-history/`
- Tests:
  - `food-recommend-backend/src/test/resources/db/schema.sql`
  - `food-recommend-backend/src/test/java/com/example/foodrecommend/agent/bi/fc/BiAgentOrchestratorTest.java`
  - `food-recommend-backend/src/test/java/com/example/foodrecommend/agent/bi/fc/BiAgentIntegrationTest.java`
  - `food-recommend-backend/src/test/java/com/example/foodrecommend/engine/EvolutionAgentEmpiricalBenchmarkTest.java`
  - `food-recommend-backend/src/test/java/com/example/foodrecommend/engine/AgentA1ReviewFilterTest.java`
  - `food-recommend-backend/src/test/java/com/example/foodrecommend/engine/AgentA2TagNormalizerTest.java`
  - `food-recommend-backend/src/test/java/com/example/foodrecommend/engine/DishEvolutionEngineImplTest.java`
