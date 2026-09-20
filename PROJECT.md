# Project: 餐饮AI多智能体控制系统 (Restaurant AI Multi-Agent Control System) - 批次流转与数据对账重构

## Architecture Overview
The system bridges customer self-service, kitchen & staff real-time orchestration, and owner business intelligence:
1. **Backend (`food-recommend-backend`)**:
   - Spring Boot 3 (Java 17), Spring Security 6, MyBatis-Plus, MySQL 8 / H2, WebSocket STOMP broker.
   - Core services: `WaiterNotificationServiceImpl` (batch lifecycle & event store), `CustomerDiningServiceImpl` (cart, orders & dining session), `OwnerCustomerServiceImpl` (customer archive & traceability), `OwnerBiServiceImpl` & `OwnerBiToolRegistry` (BI dashboard & revenue calculation).
2. **WeChat Mini-Program (`food-recommend-miniprogram`)**:
   - Native WeChat Mini-Program for diners: `pages/dining/` (ordering, cart, copilot drawer), `pages/index/` (table entry & status), `pages/order-history/` (history orders).
3. **Admin Web Frontend (`food-recommend-frontend`)**:
   - Vue 3 + Vite, Element Plus, Pinia: `KitchenKdsView.vue` (kitchen production display screen), `WaiterOrdersView.vue` (waiter batch service & dish returns), `OwnerRecordsView.vue` (AI recommendations & autonomous ordering logs), `OwnerCustomerView.vue` (customer consumption archive), `OwnerDashboardView.vue` (BI analytics & revenue dashboard).

---

## Feature Inventory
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

---

## Milestones
| # | Name | Scope | Dependencies | Status |
|---|------|-------|-------------|--------|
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
