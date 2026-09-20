# Project: 餐饮AI多智能体控制系统 (Restaurant AI Multi-Agent Control System)

## Architecture Overview
The system consists of three integrated tiers, bridging customer self-service, staff orchestration, and business intelligence:
1. **Backend (`food-recommend-backend`)**:
   - Spring Boot 3 (Java 17), Spring Security 6, MyBatis-Plus, MySQL 8 / H2, Qdrant Vector Engine.
   - Multi-agent engines: `AgentB1CustomerCopilotEngine`, `WaiterCopilotServiceImpl`, `OwnerBiServiceImpl`.
   - Tool registries: `OwnerBiToolRegistry` (7 business intelligence semantic query tools).
   - Real-time event bus & STOMP WebSocket broker (`/ws`, `/topic/store/{storeId}/waiters`).
   - Granular dish-level lifecycle state machine (`PENDING` -> `COOKING` -> `READY` -> `SERVED` / `RETURNED`).
   - Authentication & session isolation: `DiningSessionMember` check, role-based security isolation.
2. **WeChat Mini-Program (`food-recommend-miniprogram`)**:
   - Native WeChat Mini-Program for customers.
   - Pre-order table & diners mandatory guard (tables A01-A06, V01-V04, party size 1-10 diners).
   - Independent customer order history (`pages/order-history/order-history`) and fine-grained review modal.
   - Customer Copilot drawer (`pages/dining/`): multi-turn spec clarification, dynamic suggestion chips, auto-scroll highlight, Action Trace stepper, and actionable fallback degradation card.
3. **Admin Web Frontend (`food-recommend-frontend`)**:
   - Vue 3 + Vite, Element Plus, Pinia.
   - Owner Copilot Drawer (`OwnerCopilotDrawer.vue`): natural language BI querying, collapsible thought chain cards, standard ECharts generative widgets (`GenerativeChartWidget.vue`), and CSV data export.
   - Staff operations: Waiter orders view (`WaiterOrdersView.vue`) with secondary confirmation modal, dedicated Kitchen KDS view (`KitchenKdsView.vue`) with real-time push and urgent alerts.
   - Traceability & quality dashboards: User traceability view (`/owner/users`) and dish quality & reputation insight (`/owner/dish-reputation`).

---

## Copilot Multi-Agent Feature Inventory
| # | Feature | Description | Milestone | Source | Status |
|---|---------|-------------|-----------|--------|--------|
| 1 | Multi-turn Spec Clarification | Mini-program renders clarification chips & passes clarificationContext back to backend | M1 | R1, survey | DONE |
| 2 | Specification in Cart & Order | DTO & UI support specifications (spiciness, temp, notes) in cart, orders, and tickets | M1 | R1, survey | DONE |
| 3 | Dynamic Suggestion Chips | Mini-program dining drawer renders dynamic chips from backend response | M1 | R1, survey | DONE |
| 4 | Dish Highlight & Auto-scroll | Add-dish animation switches category tab and scrolls target dish into view | M1 | R1, survey | DONE |
| 5 | Atomic Stock Deduction | Customer order submission atomically reserves/deducts dish stock to prevent overselling | M1 | R1, survey | DONE |
| 6 | Urge WebSocket Broadcasting | Customer dish urge broadcasts real-time notification to waiter and kitchen | M1 | R1, survey | DONE |
| 7 | Actionable Degradation Card | Network/backend failure renders fallback card with retry, menu browse, call staff | M1 | R4, survey | DONE |
| 8 | Customer Session Isolation | Enforce assertSessionMember in copilot chat to block cross-table access | M1 | R4, survey | DONE |
| 9 | Dish-Level Lifecycle State Machine | PENDING -> COOKING -> READY -> SERVED / RETURNED tracking per order item | M2 | R2, survey | DONE |
| 10 | Natural Language Dish Status Updates | WaiterCommandParser parses "3号桌的小炒肉已上桌" and executes batch updates | M2 | R2, survey | DONE |
| 11 | Kitchen KDS View & Controls | Dedicated Kitchen view for cooks to mark dishes COOKING / READY by station | M2 | R2, survey | DONE |
| 12 | Real-time WebSocket Event Bus | Pinia store / composable subscribing to /ws STOMP broker for instant UI sync | M2 | R2, survey | DONE |
| 13 | Secondary Confirmation Protection | requireConfirm: true triggers confirmation modal for sensitive waiter/admin actions | M2 | R4, survey | DONE |
| 14 | ECharts Library Integration | Install echarts in food-recommend-frontend/package.json | M3 | R3, survey | DONE |
| 15 | Generative ECharts Component | GenerativeChartWidget supporting bar, line, and pie charts with responsive resize | M3 | R3, survey | DONE |
| 16 | Owner BI ECharts Options | OwnerBiServiceImpl produces standard ECharts option payloads for sales & trends | M3 | R3, survey | DONE |
| 17 | Table Turnover Rate (翻台率) Tool | Semantic BI tool querying and calculating daily/period table turnover rates | M3 | R3, survey | DONE |
| 18 | BI Data Export | Universal CSV data export button for tabular datasets and chart points | M3 | R3, survey | DONE |
| 19 | Thinking Chain Card Polish | Collapsible CoT thought steps card seamlessly integrated with charts & exports | M3 | R3, survey | DONE |
| 20 | Full-Stack E2E Test Verification | Pass 100% backend JUnit tests, frontend lint/build, and mini-program tests | M4 | R5, survey | DONE |
| 21 | Production Git Commit & Push | Commit and push to origin/main strictly as starflowerH <codel323529@163.com> | M4 | R5, survey | DONE |

---

## Milestones
| # | Name | Scope | Dependencies | Status |
|---|------|-------|-------------|--------|
| M1 | Customer Copilot & Tool Linkage | Features 1-8: Clarification chips, spec in cart, dynamic chips, dish highlight scroll, atomic stock deduction, urge broadcast, fallback card, session isolation | None | DONE |
| M2 | Waiter & Kitchen State Machine & Real-Time Sync | Features 9-13: Dish-level lifecycle state machine, natural language dish updates, Kitchen KDS view, shared STOMP WebSocket store, secondary confirmation | M1 | DONE |
| M3 | Owner Copilot & Generative UI (BI & ECharts) | Features 14-19: echarts install, GenerativeChartWidget, ECharts option payloads, turnover rate tool, CSV export, thinking chain integration | None | DONE |
| M4 | Full-Stack Verification, Build & Git Push | Features 20-21: Full regression tests (backend, frontend build, mini-program test runner), Git commit & push | M1, M2, M3 | DONE |

---

## Interface Contracts

### 1. Customer Copilot Clarification & Specification Contract
- Request: `CustomerCopilotChatRequest`
  - `clarificationContext`: `{ missingField: string, candidateDishId: Long, candidateDishName: string }`
  - `selectedOption`: string
- Response: `CustomerCopilotChatResponse`
  - `clarificationOptions`: `List<String>`
  - `clarificationContext`: `ClarificationContextDTO`
  - `suggestionChips`: `List<String>`
  - `actionCard.specification`: string (e.g. "微辣, 常温")
- Cart & Order Item:
  - `CustomerOrderItemDTO`: `dishId`, `name`, `price`, `quantity`, `specification`, `dishStatus`

### 2. Dish-Level Lifecycle & Waiter Command Contract
- Dish Status Enum: `PENDING`, `COOKING`, `READY`, `SERVED`, `RETURNED`
- Waiter / Kitchen Status Update Endpoint:
  - `PUT /api/waiter/orders/{orderId}/items/{dishId}/status?status=COOKING|READY|SERVED`
  - `PUT /api/waiter/orders/tables/{tableNumber}/items/{dishName}/status?status=COOKING|READY|SERVED`
- WebSocket Broadcast Event (`/topic/store/{storeId}/waiters`):
  - `eventType`: `DISH_STATUS_CHANGED`, `CUSTOMER_ORDER`, `DISH_RUSH`, `WAITER_CALL`
  - Payload: `{ orderId, tableNumber, dishId, dishName, previousStatus, newStatus, timestamp }`

### 3. Generative UI ECharts Contract
- Generative Widget VO:
  - `type`: `BAR_CHART` | `LINE_CHART` | `PIE_CHART` | `METRIC_CARDS` | `TAG_CLOUD`
  - `title`: string
  - `echartsOption`: JSON Object complying with ECharts option specification (`title`, `tooltip`, `legend`, `xAxis`, `yAxis`, `series`)
  - `exportData`: `{ headers: string[], rows: (string|number)[][] }`

### 4. Table & Order History Contracts
- Customer Order History: `GET /api/customer/orders/history?openid={openid}&storeId={storeId}`
- Customer Dining Review: `POST /api/customer/session/review`
- Admin User Traceability: `GET /api/admin/users`, `GET /api/admin/traceability/search`
- Owner Dish Quality & Reputation Insight: `GET /api/owner/dishes/reputation-insight`

---

## Code Layout
- **Backend (`food-recommend-backend`)**:
  - `controller/`: REST endpoints (`CustomerCopilotController`, `WaiterNotificationController`, `OwnerCopilotController`, `AdminUserTraceabilityController`)
  - `service/`: AI copilot engines, tool registries (`OwnerBiToolRegistry`), order & dish state machines (`WaiterNotificationServiceImpl`, `CustomerDiningServiceImpl`)
  - `dto/`: Request/Response transfer objects with specifications, dish status, ECharts payloads
  - `config/`: Security, WebSocket broker config (`WebSocketConfig.java`)
- **Admin Frontend (`food-recommend-frontend`)**:
  - `components/copilot/`: `OwnerCopilotDrawer.vue`, `WaiterCopilotDrawer.vue`, `GenerativeChartWidget.vue`
  - `views/`: `WaiterOrdersView.vue`, `KitchenKdsView.vue`, `UserTraceabilityView.vue`, `DishReputationView.vue`
  - `composables/`: `useRealtimeOrders.js`
- **Mini-Program (`food-recommend-miniprogram`)**:
  - `pages/dining/`: `dining.wxml`, `dining.js`, `dining.wxss` (Copilot drawer, clarification chips, action trace, dynamic chips, degradation fallback)
  - `pages/order-history/`: `order-history.wxml`, `order-history.js`, `order-history.wxss`
