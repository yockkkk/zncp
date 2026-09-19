# Project: Smart Restaurant OS: Login Role Separation, Table Traceability, Customer Review Loop, Dynamic Tag Evolution & Multi-End Dashboards

## Architecture
- **Backend (`food-recommend-backend`)**:
  - Spring Boot 3, Spring Security 6, MyBatis-Plus, MySQL 8 / H2, Qdrant Vector Engine.
  - Authentication: `UserServiceImpl.wxLogin` assigns role `CUSTOMER` to WeChat users, generating a `ROLE_CUSTOMER` JWT token. Staff and administrators strictly authenticate via `POST /api/auth/login` (username + BCrypt password) to acquire `ROLE_WAITER` or `ROLE_OWNER` tokens. Spring Security blocks customer tokens from accessing staff endpoints (`/api/waiter/**`, `/api/owner/**`, `/api/admin/**`) with HTTP 403 Forbidden.
  - Table & Session: `dining_session` schema includes `party_size INT NOT NULL DEFAULT 1`. Table binding validates party size (1–10 diners). Order submission in `CustomerDiningServiceImpl` asserts valid table binding and party size.
  - Traceability: Order events in `waiter_notification_event` persist `storeId`, `tableId`, `tableNumber`, `partySize`, `sessionId`, and `openid` within `payload_json`. Exposes `GET /api/customer/orders/history` for customers and `GET /api/admin/traceability/search` for administrators.
  - Review & Dynamic Evolution: `POST /api/customer/session/review` persists multi-dish star ratings and flavor/portion/temp tags to `dish_review` and `dish_review_tag`. Asynchronously triggers `DishEvolutionEngine` (A1 ReviewFilter, A2 TagNormalizer, A3 DynamicEvolution with half-life decay, A4 MerchantAdvisory) to dynamically update `dish_tag_evolution`, MySQL dish tags, and Qdrant vector memory.
  - Dashboards: Exposes `GET /api/admin/users`, `GET /api/admin/users/{openid}/orders`, and `GET /api/owner/dishes/reputation-insight`.
- **Mini-Program (`food-recommend-miniprogram`)**:
  - Native WeChat Mini-Program.
  - Login Routing: `pages/login/login.js` WeChat login classifies user as `CUSTOMER` and uses `wx.reLaunch` directly to `pages/dining/dining`. Dedicated staff login navigates to `/pages/index/index`.
  - Mandatory Table & Diners Guard: `pages/dining/dining.js` & `dining.wxml` present an unclosable "绑定餐桌并确认就餐人数" card/modal upon non-QR entry (tables A01-A06, V01-V04, party size 1-10 diners). Hard intercepts adding to cart, order submission, and Copilot auto-ordering until confirmed.
  - Order History: Independent page `pages/order-history/order-history` registered in `app.json`, accessible via top navigation in dining view. Displays past orders with table, time, diners, amount, status, and items.
  - Review UI: Fine-grained review modal/drawer supporting overall 1-5 stars, per-dish 1-5 stars, flavor/portion/temp tags (+1/-1 chips), and text feedback. Displays 【评价本次就餐】 for completed orders and 【查看我的评价】 for reviewed orders.
- **Frontend Web (`food-recommend-frontend`)**:
  - Vue 3 + Vite, Element Plus, Pinia.
  - Admin User Management & Consumption Traceability: `src/views/UserTraceabilityView.vue` at `/owner/users` (alias `/admin/users`). Displays user list (OpenID, phone/nickname, first visit, visit count, spend stats), historical orders drawer (`UserOrdersDrawer`), and bidirectional search (by table, abnormal order ID, time range).
  - Owner Dish Quality & Reputation Insight: `src/views/DishReputationView.vue` at `/owner/dish-reputation`. Displays store KPIs (positive rate, avg stars, negative alerts), 7-day negative review alerts with chef advisory, and comparative dynamic tag trends.
  - Navigation: `src/layouts/MainLayout.vue` mounts menu entries for `用户与消费溯源` and `菜品质量口碑`.
- **Documentation & Automated Verification**:
  - `docs/copilot-system.md` & `docs/dev-guide.md`: Synchronize login separation, table pre-order guard, customer review loop, dynamic tag evolution, and admin/owner dashboards.
  - Full-stack test execution: `mvn test` (497+ backend tests green), `npm test` & `npm run lint` in miniprogram (0 errors), `npm run lint` & `npm run build` in frontend (0 errors).
  - Git release: Semantic commit pushed to `origin/main`.

---

## Feature Inventory
| # | Feature | Description | Milestone | Source | Status |
|---|---------|-------------|-----------|--------|--------|
| 1 | WeChat Login strictly assigns CUSTOMER role | In `UserServiceImpl.wxLogin`, assign `user.setRole("CUSTOMER")` and issue customer JWT. Disallow customer tokens from accessing waiter/admin APIs via Spring Security. | M1 | ORIGINAL_REQUEST R1 | DONE |
| 2 | Miniprogram Login Routing & Staff Portal Separation | In `pages/login/login.js`, WeChat one-click login redirects via `wx.reLaunch` directly to `pages/dining/dining`. Employee login exclusively uses account/password to access `/pages/index/index`. | M1 | ORIGINAL_REQUEST R1 | DONE |
| 3 | Backend Table & Party Size Persistence in Session | Add `party_size INT NOT NULL DEFAULT 1` to `dining_session` in `schema-mysql.sql`, `schema.sql`, and test schema. Validate partySize (1-10) in `CustomerDiningServiceImpl.bindTable`. | M1 | ORIGINAL_REQUEST R2 | DONE |
| 4 | Miniprogram Pre-order Table & Diners Mandatory Guard | In `pages/dining/dining.js` & `dining.wxml`, present unclosable table binding & diners modal (tables A01-A06, V01-V04, party size 1-10). Intercept `addToCart`, `submitOrder`, and AI Copilot if unconfirmed. | M1 | ORIGINAL_REQUEST R2 | DONE |
| 5 | End-to-End Order Persistence & Traceability Enrichment | In `CustomerDiningServiceImpl.submitOrder`, assert valid tableId and partySize. Persist `storeId`, `tableId`, `tableNumber`, `partySize`, `sessionId`, and `openid` in `waiter_notification_event` payload. | M2 | ORIGINAL_REQUEST R2 | DONE |
| 6 | Customer Order History Backend API | In `CustomerDiningController`, implement `GET /api/customer/orders/history?openid=...` returning all historical orders with batch details, items, amounts, and statuses. | M2 | ORIGINAL_REQUEST R3 | DONE |
| 7 | Miniprogram Customer Order History Page & Navigation Entry | In `app.json`, register `pages/order-history/order-history`. In `dining.wxml`, add top navigation entry 【📜 消费记录 / 我的账单】. Display orders with table, time, diners, total, status, items, and review button. | M2 | ORIGINAL_REQUEST R3 | DONE |
| 8 | Customer Review Submission & History Lookup API | In `CustomerReviewController`, extend `POST /api/customer/session/review` with `orderId` and tags. Add `GET /api/customer/session/reviews?orderId=...&openid=...` to query review status. | M3 | ORIGINAL_REQUEST R4 | PLANNED |
| 9 | Miniprogram Fine-Grained Customer Review Interface | In `pages/order-history/order-history` & `dining.js`, implement bottom sheet review UI with overall 1-5 stars, per-dish 1-5 stars, flavor/portion/temp tag chips (+1/-1), and text feedback. | M3 | ORIGINAL_REQUEST R4 | PLANNED |
| 10 | Dynamic Dish Tag Evolution Algorithm Linkage | Verify and link `CustomerReviewServiceImpl` event publishing to `DishEvolutionEngine` (A1-A4). Update `dish_tag_evolution`, dish tags in MySQL, and Qdrant vectors dynamically with time decay. | M3 | ORIGINAL_REQUEST R4 | PLANNED |
| 11 | Admin User Management & Traceability Page (Web) | In `food-recommend-frontend`, create `src/views/UserTraceabilityView.vue` at `/owner/users` (alias `/admin/users`) with user list (OpenID, phone/nickname, spend stats), order drawer, and bidirectional search. | M4 | ORIGINAL_REQUEST R5 | PLANNED |
| 12 | Owner Dish Quality & Reputation Insight Dashboard (Web) | In `food-recommend-frontend`, create `src/views/DishReputationView.vue` at `/owner/dish-reputation` with 4 KPIs, 7-day negative review alerts, dynamic tag trend visualization, and ranking table. | M4 | ORIGINAL_REQUEST R5 | PLANNED |
| 13 | Backend Admin User & Owner Reputation APIs | Implement `AdminUserTraceabilityController` (`GET /api/admin/users`, `GET /api/admin/users/{openid}/orders`, `GET /api/admin/traceability/search`) and `GET /api/owner/dishes/reputation-insight`. | M4 | ORIGINAL_REQUEST R5 | PLANNED |
| 14 | Full-Stack Automated Verification (Backend, Miniprogram, Frontend) | Execute backend `mvn test` (497+ tests passing), miniprogram `npm test` & `npm run lint` (0 errors), frontend `npm run lint` & `npm run build` (0 errors). | M5 | ORIGINAL_REQUEST R6 | PLANNED |
| 15 | Documentation Synchronization & Git Release | Update `docs/copilot-system.md` & `docs/dev-guide.md`. Commit changes with semantic message and push to GitHub `origin/main`. | M5 | ORIGINAL_REQUEST R6 | PLANNED |

---

## Milestones
| # | Name | Scope | Dependencies | Status |
|---|------|-------|-------------|--------|
| M1 | Login Identity Separation & Pre-Order Table/Diners Guard | Features 1, 2, 3, 4: `UserServiceImpl.java`, `login.js`, `login.wxml`, `schema-mysql.sql`, `dining.js`, `dining.wxml`. | none | DONE |
| M2 | Order Traceability Loop & Customer Consumption History | Features 5, 6, 7: `CustomerDiningServiceImpl.java`, `CustomerDiningController.java`, `order-history` page, `dining.wxml`. | M1 | DONE |
| M3 | Customer Review Closed Loop & Dynamic Tag Evolution | Features 8, 9, 10: `CustomerReviewController.java`, `CustomerReviewServiceImpl.java`, `DishEvolutionEngineImpl.java`, review UI modal. | M2 | PLANNED |
| M4 | Admin User Management & Owner Dish Reputation Dashboards | Features 11, 12, 13: `UserTraceabilityView.vue`, `DishReputationView.vue`, `AdminUserTraceabilityController.java`, `OwnerDishEvolutionController.java`. | M2, M3 | PLANNED |
| M5 | Full-Stack Verification, Documentation Sync & Git Push | Features 14, 15: test suites across all 3 stacks, `docs/copilot-system.md`, `docs/dev-guide.md`, git commit & push. | M1, M2, M3, M4 | PLANNED |

---

## Interface Contracts

### 1. Customer WeChat Auth & Login Contract
- Endpoint: `POST /api/auth/wx-login`
  - Request: `{ code: String, userInfo?: Object }`
  - Response: `LoginResultDTO` (`token: String`, `role: "CUSTOMER"`, `userId: Long`, `openid: String`)
  - Semantics: Always returns `role: "CUSTOMER"`. Staff must use `POST /api/auth/login` with username & password to receive `role: "WAITER"` or `role: "OWNER"`.

### 2. Table Binding & Diners Contract
- Endpoint: `POST /api/customer/session/bind`
  - Request: `CustomerSessionBindRequest` (`storeId: Long`, `tableId: Long`, `tableNumber: String`, `partySize: Integer [1-10]`)
  - Response: `DiningSessionDTO` (`sessionId: String`, `storeId: Long`, `tableId: Long`, `tableNumber: String`, `partySize: Integer`, `status: "ACTIVE"`)

### 3. Customer Order History Contract
- Endpoint: `GET /api/customer/orders/history?openid={openid}&storeId={storeId}`
  - Response: `List<CustomerOrderHistoryDTO>`
    - `orderId`: Long
    - `batchNumber`: Integer
    - `tableNumber`: String
    - `partySize`: Integer
    - `createTime`: String
    - `totalAmount`: BigDecimal
    - `status`: String (`PENDING`, `CONFIRMED`, `SERVED`, `COMPLETED`, `PAID`)
    - `hasReviewed`: Boolean
    - `items`: `List<CustomerOrderItemDTO>` (`dishId`, `dishName`, `quantity`, `price`, `imageUrl`)

### 4. Customer Dining Review Contract
- Endpoint: `POST /api/customer/session/review`
  - Request: `CustomerReviewSubmitRequest`
    - `sessionId`: String
    - `storeId`: Long
    - `tableNumber`: String
    - `openid`: String
    - `orderId`: Long
    - `overallRating`: Integer (1-5)
    - `serviceRating`: Integer (1-5)
    - `reviews`: `List<DishReviewItemDTO>`
      - `dishId`: Long
      - `rating`: Integer (1-5)
      - `comment`: String
      - `tags`: `List<String>` (e.g. `["份量足", "香浓可口", "偏咸"]`)
  - Response: `ReviewSubmitResponseDTO` (`reviewIds: List<Long>`, `evolutionTriggered: Boolean`)
- Endpoint: `GET /api/customer/session/reviews?orderId={orderId}&openid={openid}`
  - Response: `CustomerOrderReviewDetailDTO` (`overallRating`, `serviceRating`, `dishReviews: List<...>`)

### 5. Admin User Management & Traceability Contracts
- Endpoint: `GET /api/admin/users?keyword={keyword}&page={page}&size={size}`
  - Response: `PageResult<AdminUserSummaryDTO>` (`openid`, `phone`, `nickname`, `firstVisitTime`, `totalVisits`, `totalSpend`)
- Endpoint: `GET /api/admin/users/{openid}/orders`
  - Response: `List<AdminUserOrderDTO>` (`orderId`, `tableNumber`, `partySize`, `createTime`, `totalAmount`, `status`, `items`)
- Endpoint: `GET /api/admin/traceability/search?tableNumber={tableNumber}&orderId={orderId}&startTime={startTime}&endTime={endTime}`
  - Response: `List<AdminUserOrderDTO>`

### 6. Owner Dish Reputation Insight Contract
- Endpoint: `GET /api/owner/dishes/reputation-insight?storeId={storeId}`
  - Response: `OwnerDishReputationInsightDTO`
    - `overallPositiveRate`: Double
    - `averageStarRating`: Double
    - `sevenDayReviewCount`: Integer
    - `negativeAlertCount`: Integer
    - `anomalyAlerts`: `List<DishAnomalyAlertDTO>` (`dishId`, `dishName`, `negativeReviewCount`, `primaryComplaint`, `chefAdvisory`)
    - `tagTrends`: `List<DishTagTrendDTO>` (`tagName`, `trendType: "STRENGTHENED" | "PENALIZED"`, `changeDelta`: Double)
    - `dishRankings`: `List<DishQualityRankDTO>` (`dishId`, `dishName`, `positiveRate`, `avgStars`, `totalReviews`)

---

## Code Layout
- Backend (`food-recommend-backend`):
  - `src/main/resources/db/schema-mysql.sql`, `src/main/resources/db/schema.sql`, `src/test/resources/db/schema.sql`
  - `src/main/java/com/example/foodrecommend/service/impl/UserServiceImpl.java`
  - `src/main/java/com/example/foodrecommend/service/impl/CustomerDiningServiceImpl.java`
  - `src/main/java/com/example/foodrecommend/controller/CustomerDiningController.java`
  - `src/main/java/com/example/foodrecommend/controller/CustomerReviewController.java`
  - `src/main/java/com/example/foodrecommend/controller/AdminUserTraceabilityController.java`
  - `src/main/java/com/example/foodrecommend/controller/OwnerDishEvolutionController.java`
  - `src/main/java/com/example/foodrecommend/service/impl/CustomerReviewServiceImpl.java`
  - `src/main/java/com/example/foodrecommend/engine/impl/DishEvolutionEngineImpl.java`
  - `src/main/java/com/example/foodrecommend/dto/` (request & response DTOs)
- Mini-Program (`food-recommend-miniprogram`):
  - `app.json`
  - `pages/login/login.js`, `pages/login/login.wxml`, `pages/login/login.wxss`
  - `pages/dining/dining.js`, `pages/dining/dining.wxml`, `pages/dining/dining.wxss`
  - `pages/order-history/order-history.js`, `pages/order-history/order-history.wxml`, `pages/order-history/order-history.wxss`
- Web Frontend (`food-recommend-frontend`):
  - `src/router/index.js`
  - `src/layouts/MainLayout.vue`
  - `src/views/UserTraceabilityView.vue`
  - `src/views/DishReputationView.vue`
  - `src/api/index.js`
- Documentation:
  - `docs/copilot-system.md`
  - `docs/dev-guide.md`
  - `PROJECT.md`
