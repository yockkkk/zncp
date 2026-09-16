# Project: Restaurant System "Table - Session - Order" Strong Consistency Refactoring

## Architecture
- **Backend**: Spring Boot (`food-recommend-backend`), MyBatis-Plus, MySQL / H2, WebSocket (STOMP). Outbox notification table `waiter_notification_event` acts as the persistent order event store; `store_table` tracks table state (0 IDLE, 1 OCCUPIED, 2 DIRTY); `dining_session` tracks dining sessions (`ACTIVE`, `PAID`, `COMPLETED`).
- **Frontend Web**: Vue 3 + Vite (`food-recommend-frontend`), Element Plus, Pinia. Owner analytics dashboard, waiter orders view, table management view.
- **Miniprogram**: WeChat Mini-program Native (`food-recommend-miniprogram`). Waiter workbench (`pages/index`), history (`pages/history`), customer dining (`pages/dining`), WebSocket listener (`utils/waiterSocket.js`).
- **Data Flow**:
  1. Customer scans QR code -> binds table, creates session -> table becomes `1 (OCCUPIED)`.
  2. Customer orders dishes (`/api/customer/session/order/submit`) -> table is guaranteed `1 (OCCUPIED)`.
  3. Waiter receives order -> `CONFIRMED` -> dishes served -> `SERVED` (UI: `就餐中 · 菜品已上齐`).
  4. Customer checkouts -> table becomes `2 (DIRTY)`, session becomes `PAID` (session ID retained for cleanup), WebSocket broadcasts `TABLE_DIRTY` to waiter.
  5. Waiter sees highlighted "完成清台" on workbench -> clicks clear -> table becomes `0 (IDLE)`, session unbinds (`null`), all associated `SERVED` orders advance to `COMPLETED` (UI: `已完成 · 结账离店`).
  6. Financial calculations: Gross sales = ¥4,800.00 (阿强 ¥2,797.00 + 小李 ¥2,003.00), Abnormal loss = ¥177.00, Net revenue = ¥4,623.00. Filter uses `NOT IN ('CANCELLED', 'PENDING')`, fully compatible with `COMPLETED`.

## Feature Inventory
| # | Feature | Description | Milestone | Source |
|---|---------|-------------|-----------|--------|
| 1 | Order submission occupies table | Ensure `submitOrder` guarantees `store_table.status = 1` | M1 | ORIGINAL_REQUEST R1 |
| 2 | Table panorama active order consistency | `TableServiceImpl.listTables` dynamically checks active orders (PENDING/CONFIRMED/unpaid SERVED) and enforces status 1 OCCUPIED | M1 | ORIGINAL_REQUEST R1 |
| 3 | A02 table inverted state resolution | Eliminate conflict where A02 is status 0 but has active order 65 | M1, M2 | ORIGINAL_REQUEST R1 |
| 4 | Clean table & session retention lifecycle | Checkout keeps session in DIRTY(2); `cleanTable` sets table to 0, clears session, advances orders to COMPLETED | M1 | ORIGINAL_REQUEST R3 |
| 5 | Reset & abnormal clear table order handling | `resetTable` & `abnormalClearTable` clean or cancel orphan orders | M1 | ORIGINAL_REQUEST R1, R3 |
| 6 | Unit test lifecycle assertion fixes | Fix `CustomerDiningLifecycleTest` and `CustomerDiningServiceImplTest` assertions to align with production lifecycle | M1 | Explorer 1 & 3 reports |
| 7 | 64 historical orders calibration | Calibrate 64 historical orders & 174 feedbacks from `SERVED` to `COMPLETED` in database & `data-mysql.sql` | M2 | ORIGINAL_REQUEST R2 |
| 8 | Financial invariants verification | Verify Gross Sales ¥4800.00 (阿强 ¥2797 + 小李 ¥2003), Loss ¥177, Net Revenue ¥4623 | M2 | ORIGINAL_REQUEST R4 |
| 9 | Miniprogram status labels & filter update | `SERVED` -> `就餐中 · 菜品已上齐`, `COMPLETED` -> `已完成 · 结账离店` across index, history, dining | M3 | ORIGINAL_REQUEST R2 |
| 10 | Frontend Web status labels & filter update | `WaiterOrdersView.vue` status text, `COMPLETED` filter radio, card footer tag logic | M3 | ORIGINAL_REQUEST R2 |
| 11 | Waiter workbench highlighted clear table | Miniprogram & Web clear table action visible and prominent on status 2 DIRTY | M3 | ORIGINAL_REQUEST R3 |
| 12 | Frontend & Miniprogram lint 0 errors | `npm run lint` passes with 0 errors and 0 warnings on both frontend projects | M3 | ORIGINAL_REQUEST AC |
| 13 | Comprehensive automated E2E test suite | Automated script verifying table consistency, order lifecycle, checkout-clean loop, and financial math | M4 | ORIGINAL_REQUEST AC |
| 14 | 100% test pass rate | `mvn test`, `npm test`, and E2E tests all passing | M4 | ORIGINAL_REQUEST AC |
| 15 | Adversarial coverage hardening | Challenge boundary cases, concurrent actions, dirty table states | M5 | Swarm Protocol |
| 16 | Git commit and push to remote main | Clean commit and successful push to remote repository | M5 | ORIGINAL_REQUEST AC |

## Milestones
| # | Name | Scope | Dependencies | Status |
|---|------|-------|-------------|--------|
| M1 | Backend Lifecycle & Consistency Engine | Table status consistency in `listTables`, `submitOrder`, `cleanTable`, `resetTable`, test fixes | none | COMPLETED |
| M2 | Data Calibration & Financial Invariants | Calibrate 64 orders & feedbacks to `COMPLETED`, clean A02 orphan order in SQL & DB, verify invariants | M1 | COMPLETED |
| M3 | Multi-End UI & Label Refactoring | Miniprogram and Web UI status labels, filters, clear table button, lint 0 errors 0 warnings | M1 | COMPLETED |
| M4 | E2E Testing Suite & Full Verification | Automated E2E verification script, 100% backend/frontend/miniprogram tests passing | M1, M2, M3 | COMPLETED |
| M5 | Adversarial Hardening & Git Delivery | Adversarial validation, final lint check, git commit and push to remote main | M4 | COMPLETED |

## Interface Contracts
### Customer Dining ↔ Waiter Workbench
- Checkout: `POST /api/customer/session/checkout` -> updates session to `PAID`, table to `2 (DIRTY)`, broadcasts `TABLE_DIRTY` via WebSocket to `/topic/store/{storeId}/waiters`.
- Clean Table: `POST /api/waiter/tables/{id}/clean` -> updates table to `0 (IDLE)`, clears `current_session_id`, transitions associated orders in `waiter_notification_event` to `COMPLETED`.
- Table Panorama: `GET /api/waiter/tables` (and `/api/owner/tables`) -> returns tables where status dynamically reflects active orders (if any active order exists, status is at least 1 OCCUPIED).

### Financial Invariants Contract
- Gross Sales: Sum of items in `recommendation_feedback` WHERE `status NOT IN ('CANCELLED', 'PENDING')` == `4800.00`.
- 阿强 (waiterId=2) == `2797.00`.
- 小李 (waiterId=3) == `2003.00`.
- Net Revenue: Gross Sales (`4800.00`) - Abnormal Loss (`177.00`) == `4623.00`.

## Code Layout
- Backend:
  - `food-recommend-backend/src/main/java/com/example/foodrecommend/service/impl/TableServiceImpl.java`
  - `food-recommend-backend/src/main/java/com/example/foodrecommend/service/impl/CustomerDiningServiceImpl.java`
  - `food-recommend-backend/src/main/resources/db/data-mysql.sql`
  - `food-recommend-backend/src/test/java/com/example/foodrecommend/service/CustomerDiningLifecycleTest.java`
  - `food-recommend-backend/src/test/java/com/example/foodrecommend/service/impl/CustomerDiningServiceImplTest.java`
- Frontend Web:
  - `food-recommend-frontend/src/views/WaiterOrdersView.vue`
  - `food-recommend-frontend/src/views/TableManageView.vue`
  - `food-recommend-frontend/src/views/OwnerDashboardView.vue`
- Miniprogram:
  - `food-recommend-miniprogram/pages/index/index.js`
  - `food-recommend-miniprogram/pages/index/index.wxml`
  - `food-recommend-miniprogram/pages/history/history.js`
  - `food-recommend-miniprogram/pages/dining/dining.wxml`
- Tests / Scripts:
  - `tmp/order_e2e.ps1`
  - `tmp/verify_lifecycle_consistency.ps1`
