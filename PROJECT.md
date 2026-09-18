# Project: Smart Restaurant OS: Full-Link End-to-End Overhaul & Systemic Cohesion

## Architecture
- **Backend (`food-recommend-backend`)**:
  - Spring Boot 3, MyBatis-Plus, MySQL 8 / H2.
  - `AgentB1CustomerCopilotEngine`: Multi-turn intent analysis, dish validation against cart and menu, Action Card construction (`CART_UPDATE`, `CART_ADD`, `DISH_RETURN_REQUEST`), two-phase security guard for kitchen orders.
  - `TableServiceImpl`: Bidirectional table-session-order invariants and self-healing. Forward check (idle 0 -> dining 1 if active session/orders exist); Reverse check (dining 1 -> idle 0 if session is null/inactive and no active kitchen orders exist).
  - `TableDTO`: Exposes `activeOrdersCount` and `statusText` for front-end synchronization.
  - `data-mysql.sql`: Authoritative database seed reconciling Table A03 to idle (0) and eliminating orphan phantom session IDs.
- **Miniprogram (`food-recommend-miniprogram`)**:
  - WeChat Native Mini-program.
  - Customer Dining (`pages/dining`): Reactive cart state (`this.data.cart`), immediate mutation on dish additions, interactive Action Preview Card on reductions/cancellations with confirmed execution handlers, two-phase security guard dispatching `DISH_RETURN_REQUEST` to waiter workbench.
  - Waiter Workbench (`pages/index`): Panoramic table monitoring (`餐桌就餐全景监控`), displaying "已入座·选菜中 (0单)" for occupied tables without orders, synchronized with database state.
- **Frontend Web (`food-recommend-frontend`)**:
  - Vue 3 + Vite, Element Plus.
  - `TableManageView.vue` and `WaiterOrdersView.vue` displaying consistent table statuses and order counts.

---

## Feature Inventory
| # | Feature | Description | Milestone | Source |
|---|---------|-------------|-----------|--------|
| 1 | Dish Existence Validation & Polite Clarification | In `AgentB1CustomerCopilotEngine`, validate dish existence against `cart` and `availableDishes`. When reducing a non-ordered dish, return `"您当前暂未点选【XX】，请确认菜品名称~"` with alternative chips, disallowing false reduction cards. | M1 | ORIGINAL_REQUEST R1 |
| 2 | LLM Copilot Action Card Construction | In `AgentB1CustomerCopilotEngine.tryLlmAnalyze`, parse `candidateDish` and `delta` into structured `CopilotActionCardDTO` (`CART_UPDATE`, `CART_ADD`, `DISH_RETURN_REQUEST`), eliminating naked text false claims. | M1 | ORIGINAL_REQUEST R1 |
| 3 | Cart Item DTO Deserialization Alias | Add `@JsonAlias({"dishName", "name"})` in `CustomerCartItemDTO` to ensure compatibility with client cart payloads. | M1 | Survey Backend Finding |
| 4 | Bidirectional Table Active Consistency Self-Healing | In `TableServiceImpl.enforceTableActiveConsistency`, implement reverse check: if `status == 1` but active session and active kitchen orders (PENDING, CONFIRMED, SERVED) are both absent, self-heal table to `status = 0, currentSessionId = null` and persist to DB. | M1 | ORIGINAL_REQUEST R2 |
| 5 | Table Active Order Count & Status Text | In `TableDTO` and `TableServiceImpl`, compute `activeOrdersCount` and `statusText` ("已入座·选菜中 (0单)" for occupied tables with 0 orders, "就餐中 (N单)" for tables with active orders). | M1 | ORIGINAL_REQUEST R3 |
| 6 | Database Table A03 Orphan Session Reconciliation | In `data-mysql.sql` line 133, reconcile Table A03 from orphan session `sess_d053e420ef494da293cb9223510b5e56` to `current_session_id = NULL, status = 0`. | M1 | ORIGINAL_REQUEST R2 |
| 7 | Immediate Reactive Cart Mutation for Additions | In `pages/dining/dining.js`, when receiving dish addition (`action: 'CART_ADD'` or `CART_UPDATE` with `delta > 0`), immediately mutate `this.data.cart`, recalculate `cartCount` & `cartTotal`, show success toast, and pulse-highlight target dish without blocking on preview card. | M2 | ORIGINAL_REQUEST R1 |
| 8 | Dynamic Action Preview Card & Execution Handlers | In `pages/dining/dining.wxml` & `dining.js`, render interactive Action Preview Card for reductions/cancellations with dynamic button text (`confirmText`/`cancelText`), prompt, and confirm handlers. Support `CART_CLEAR`. | M2 | ORIGINAL_REQUEST R1 |
| 9 | Two-Phase Security Guard for Kitchen Order Items | In `pages/dining/dining.wxml` & `dining.js`, render `DISH_RETURN_REQUEST` card with `orderStatusDesc`, `orderId`, `refundAmount`, and dispatch approval request to waiter workbench. | M2 | ORIGINAL_REQUEST R1 |
| 10 | Waiter Panorama "已入座·选菜中 (0单)" Display | In `pages/index/index.wxml` & `index.js`, display `"已入座·选菜中 (0单)"` for genuinely occupied tables without active orders. | M3 | ORIGINAL_REQUEST R3 |
| 11 | Web Table Management Alignment | In `food-recommend-frontend/src/views/TableManageView.vue`, align table status tag to display `"已入座·选菜中 (0单)"` when occupied with 0 orders. | M3 | ORIGINAL_REQUEST R3 |
| 12 | Comprehensive Automated Verification & Zero Regression | Verify all new Copilot & table self-healing scenarios via tests; maintain 347+ backend tests green (`mvn test`), 23+ miniprogram tests green (`npm test`), and frontend lint 0 warnings (`npm run lint`). | M4 | ORIGINAL_REQUEST R4 |

---

## Milestones
| # | Name | Scope | Dependencies | Status |
|---|------|-------|-------------|--------|
| M1 | Backend Copilot Engine & Table Self-Healing | Features 1, 2, 3, 4, 5, 6: `AgentB1CustomerCopilotEngine`, `CustomerCartItemDTO`, `TableDTO`, `TableServiceImpl`, `data-mysql.sql`, backend unit tests. | none | COMPLETED |
| M2 | Mini-Program Reactive Cart Mutation & Action Cards | Features 7, 8, 9: `pages/dining/dining.js`, `dining.wxml`, `dining.wxss`, `dining.test.cjs`. | M1 | COMPLETED |
| M3 | Waiter Workbench & Web Status Synchronization | Features 10, 11: `pages/index/index.js`, `index.wxml`, `TableManageView.vue`. | M1 | COMPLETED |
| M4 | Comprehensive Verification & Zero Regression | Feature 12: Backend 392 tests, miniprogram 26 tests, frontend lint & build, E2E scripts. | M1, M2, M3 | COMPLETED |

---

## Interface Contracts
### Customer Copilot Chat Contract
- Request: `POST /api/customer/copilot/chat`
  - Body: `{ sessionId, openid, storeId, tableId, tableNumber, message, cart: [{ dishId, name, price, quantity }] }`
- Response: `CustomerCopilotChatResponse`
  - `intent`: string (`CART_MUTATION`, `OUT_OF_SCOPE`, etc.)
  - `reply`: string (conversational response)
  - `actionCard`: `CopilotActionCardDTO`
    - `action`: `'CART_UPDATE' | 'CART_ADD' | 'CART_CLEAR' | 'DISH_RETURN_REQUEST'`
    - `dishId`: Long
    - `dishName`: String
    - `delta`: Integer (positive for add, negative for reduce)
    - `currentQty`: Integer
    - `targetQty`: Integer
    - `unitPrice`: BigDecimal
    - `priceDelta`: BigDecimal
    - `orderId`: Long (for `DISH_RETURN_REQUEST`)
    - `orderStatus`: String (`PENDING`, `CONFIRMED`, `SERVED`)
    - `orderStatusDesc`: String ("后厨制作中", etc.)
    - `refundAmount`: BigDecimal
    - `requireConfirm`: Boolean
    - `confirmText`: String
    - `cancelText`: String
    - `confirmPrompt`: String

### Table Status Contract
- Endpoint: `GET /api/waiter/tables?storeId={storeId}` and `GET /api/owner/tables?storeId={storeId}`
  - Response: Array of `TableDTO`:
    - `id`: Long
    - `storeId`: Long
    - `tableNumber`: String
    - `status`: Integer (0: IDLE, 1: OCCUPIED, 2: DIRTY)
    - `currentSessionId`: String
    - `activeOrdersCount`: Integer
    - `statusText`: String ("空闲" / "已入座·选菜中 (0单)" / "就餐中 (N单)" / "待清理")

---

## Code Layout
- Backend:
  - `food-recommend-backend/src/main/java/com/example/foodrecommend/engine/AgentB1CustomerCopilotEngine.java`
  - `food-recommend-backend/src/main/java/com/example/foodrecommend/dto/copilot/CustomerCartItemDTO.java`
  - `food-recommend-backend/src/main/java/com/example/foodrecommend/dto/TableDTO.java`
  - `food-recommend-backend/src/main/java/com/example/foodrecommend/service/impl/TableServiceImpl.java`
  - `food-recommend-backend/src/main/resources/db/data-mysql.sql`
  - `food-recommend-backend/src/test/java/com/example/foodrecommend/engine/AgentB1CustomerCopilotEngineTest.java`
  - `food-recommend-backend/src/test/java/com/example/foodrecommend/service/impl/TableServiceImplTest.java`
- Mini-Program:
  - `food-recommend-miniprogram/pages/dining/dining.js`
  - `food-recommend-miniprogram/pages/dining/dining.wxml`
  - `food-recommend-miniprogram/pages/dining/dining.wxss`
  - `food-recommend-miniprogram/pages/dining/dining.test.cjs`
  - `food-recommend-miniprogram/pages/index/index.js`
  - `food-recommend-miniprogram/pages/index/index.wxml`
- Frontend Web:
  - `food-recommend-frontend/src/views/TableManageView.vue`
