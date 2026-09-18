# Project: Smart Restaurant OS: Copilot Modern Visuals, Embodied Action Trace & Auto-Order Loop

## Architecture
- **Backend (`food-recommend-backend`)**:
  - Spring Boot 3, MyBatis-Plus, MySQL 8 / H2, Qdrant Vector Engine.
  - `application.yml`: Configures baseline WeChat credentials `wx.appid: ${WX_APPID:wxccfa9c28c40e97e7}` and `wx.secret: ${WX_SECRET:8a2e3bbbefeb418ee39815f3381fb696}`.
  - `CustomerAuthServiceImpl` & `UserServiceImpl`: Maintain dev mode mock fallback (`dev_` / `mock_`) and offline safety.
  - `AgentB1CustomerCopilotEngine`: Multi-turn intent analysis, Action Trace generation (`actionTrace: List<String>`), and auto-submit order intent recognition (`autoSubmit: true`, `CART_ADD_AND_SUBMIT`).
  - DTOs: `CustomerCopilotChatResponse` with `actionTrace`, `CopilotActionCardDTO` with `autoSubmit`.
  - `TableServiceImpl`: Bidirectional table-session-order invariants and self-healing.
- **Mini-Program (`food-recommend-miniprogram`)**:
  - WeChat Native Mini-program.
  - `project.config.json`: Aligned with official AppID `wxccfa9c28c40e97e7`.
  - Customer Dining (`pages/dining`):
    - Modern card drawer visual upgrade based on reference `微信图片_20260918214716_10785_48.jpg`: top pill drag handle (`.copilot-drag-handle`), glowing orb assistant avatar (`.copilot-msg-avatar`), header status dot (`.copilot-status-dot`) & settings gear (`.copilot-gear-btn`), structured inner cards (`.copilot-structured-card`) with category square badges (`.structured-card-badge`).
    - Bottom horizontally scrollable quick chips capsule bar (`.copilot-chips-bar`: `[🔥 招牌推荐]`, `[⏱️ 查后厨进度]`, `[🔔 呼叫服务员]`, `[💧 帮我倒水]`) anchored directly above the input bar.
    - Modern floating capsule pill input bar (`.copilot-input-bar`) with accessory icon and voice toggle.
    - Embodied Action Trace dynamic step visualization (`🔍 定位菜品` -> `🛒 加入购物车` -> `🧾 自动提交点单`).
    - Reactive cart animation linkage: target dish pulse highlight, cart badge bounce (`@keyframes cartBadgeBounce`), quantity & bill recalculation.
    - Auto order loop: seamless invocation of `/api/customer/session/order/submit`, refresh session status, in-chat Order Batch Status Card with rush (`[🔔 催单]`) and refund (`[🛡️ 申请退单]`) action handlers.
- **Frontend Web (`food-recommend-frontend`)**:
  - Vue 3 + Vite, Element Plus.
  - `OwnerCopilotDrawer.vue`: Modern card drawer container, pill drag handle, pill quick capsules above input bar, structured message cards, and floating capsule input bar.
  - `WaiterCopilotDrawer.vue`: Dedicated modern Copilot drawer for Waiters with amber-orange branding, waiter quick action capsules, command integration (`POST /api/waiter/copilot/command`), and deep links.
  - `api/index.js`: Register `sendWaiterCopilotCommand`.
  - `MainLayout.vue`: Mount Waiter Copilot Drawer and floating trigger button.
- **Documentation & Release**:
  - `docs/copilot-system.md` & `docs/dev-guide.md`: Synchronize WeChat credentials, 3-terminal drawer specifications, Action Trace, and Auto Order Loop.
  - 404+ Backend tests, 68+ Mini-program tests, Frontend ESLint & Vite build 100% green.
  - Git semantic release to `origin/main`.

---

## Feature Inventory
| # | Feature | Description | Milestone | Source | Status |
|---|---------|-------------|-----------|--------|--------|
| 1 | WeChat AppID & Secret Global Update | In `food-recommend-backend/src/main/resources/application.yml`, configure `wx.appid: ${WX_APPID:wxccfa9c28c40e97e7}` and `wx.secret: ${WX_SECRET:8a2e3bbbefeb418ee39815f3381fb696}`. Ensure dev fallback in `CustomerAuthServiceImpl` and `UserServiceImpl` remains 100% compatible. | M1 | ORIGINAL_REQUEST R1 | COMPLETED |
| 2 | Copilot Action Trace & Auto Submit DTO Extension | In `CustomerCopilotChatResponse`, add `actionTrace: List<String>`. In `CopilotActionCardDTO`, add `autoSubmit: Boolean`. | M1 | ORIGINAL_REQUEST R3 | COMPLETED |
| 3 | Backend Copilot Action Trace Engine | In `AgentB1CustomerCopilotEngine`, detect auto-order phrases (e.g., "点...并下单", "下单"), generate multi-step Action Trace (`🔍 定位菜品` -> `🛒 加入购物车` -> `🧾 自动提交点单`), and set `autoSubmit: true` with `CART_ADD_AND_SUBMIT`. | M1 | ORIGINAL_REQUEST R3 | COMPLETED |
| 4 | Mini-Program Modern Card Drawer Visual Upgrade | In `pages/dining/dining.wxml` & `wxss`, add top pill drag handle, header with status dot & settings icon, assistant glowing orb avatar, structured inner cards with category badges, and capsule input bar per reference image `微信图片_20260918214716_10785_48.jpg`. | M2 | ORIGINAL_REQUEST R2 | COMPLETED |
| 5 | Mini-Program Bottom Quick Chips Capsule Bar | In `pages/dining/dining.wxml` & `wxss`, render horizontally scrollable quick chips capsule bar (`[🔥 招牌推荐]`, `[⏱️ 查后厨进度]`, `[🔔 呼叫服务员]`, `[💧 帮我倒水]`) anchored directly above the input bar. | M2 | ORIGINAL_REQUEST R2 | COMPLETED |
| 6 | Embodied Action Trace Visualization in Chat | In `pages/dining/dining.js` & `dining.wxml`, render dynamic step-by-step progress cards (`🔍 定位菜品` -> `🛒 加入购物车` -> `🧾 自动提交点单`) with status badges in the chat drawer. | M2 | ORIGINAL_REQUEST R3 | COMPLETED |
| 7 | UI & Cart Reactive Linkage | In `pages/dining/dining.js` & `dining.wxss`, highlight target dish in menu list, trigger cart badge bounce animation (`@keyframes cartBadgeBounce`), and synchronously update cart badge count and total bill. | M2 | ORIGINAL_REQUEST R3 | COMPLETED |
| 8 | Auto Order Execution & Order Batch Status Card | In `pages/dining/dining.js`, when `autoSubmit` is true or user commanded ordering, seamlessly submit cart to `/api/customer/session/order/submit`, refresh session status, and append Order Batch Status Card with rush (`[🔔 催单]`) and refund (`[🛡️ 申请退单]`) action handlers. | M2 | ORIGINAL_REQUEST R3 | COMPLETED |
| 9 | Owner Copilot Modern Visual Upgrade (Web) | In `food-recommend-frontend/src/components/copilot/OwnerCopilotDrawer.vue`, upgrade drawer styling to modern rounded card container, top pill drag handle, pill quick capsules above input bar, structured message cards, and floating capsule input bar. | M3 | ORIGINAL_REQUEST R2 | COMPLETED |
| 10 | Waiter Copilot Drawer & Command Integration (Web) | Create `food-recommend-frontend/src/components/copilot/WaiterCopilotDrawer.vue`, add `sendWaiterCopilotCommand` in `api/index.js`, and mount in `MainLayout.vue` for `auth.isWaiter`. | M3 | ORIGINAL_REQUEST R2 | COMPLETED |
| 11 | Technical Documentation Synchronization | In `docs/copilot-system.md` and `docs/dev-guide.md`, document updated WeChat credentials, 3-terminal UI system, Action Trace mechanism, and Auto Order Loop. | M4 | ORIGINAL_REQUEST R4 | COMPLETED |
| 12 | Automated Verification, Zero Regression & Git Push | Verify backend tests (`mvn test`), mini-program tests (`npm test` + adversarial/stress), and frontend lint/build (`npm run lint`, `npm run build`). Commit with semantic message and push to `origin/main`. | M4 | ORIGINAL_REQUEST R5 | COMPLETED |

---

## Milestones
| # | Name | Scope | Dependencies | Status |
|---|------|-------|-------------|--------|
| M1 | WeChat Credentials & Backend Copilot Action Trace Engine | Features 1, 2, 3: `application.yml`, `CustomerCopilotChatResponse`, `CopilotActionCardDTO`, `AgentB1CustomerCopilotEngine`, `AgentB1CustomerCopilotEngineTest`. | none | COMPLETED |
| M2 | Mini-Program Copilot Modern Visuals, Action Trace & Auto Order Loop | Features 4, 5, 6, 7, 8: `dining.wxml`, `dining.wxss`, `dining.js`, `dining.test.cjs`. | M1 | COMPLETED |
| M3 | Web Frontend Copilot Modern Visuals (Owner & Waiter) | Features 9, 10: `OwnerCopilotDrawer.vue`, `WaiterCopilotDrawer.vue`, `api/index.js`, `MainLayout.vue`. | none | COMPLETED |
| M4 | Documentation Sync, Full-Stack Verification & Git Push | Features 11, 12: `docs/copilot-system.md`, `docs/dev-guide.md`, test suites, git commit & push. | M1, M2, M3 | COMPLETED |

---

## Interface Contracts
### Copilot Chat Response Contract (Extended)
- Request: `POST /api/customer/copilot/chat`
  - Body: `{ sessionId, openid, storeId, tableId, tableNumber, message, cart }`
- Response: `CustomerCopilotChatResponse`
  - `intent`: String
  - `reply`: String
  - `actionTrace`: List<String> (e.g. `["🔍 定位菜品: 精品五花肉", "🛒 加入购物车: 数量 x2", "🧾 自动提交点单"]`)
  - `actionCard`: `CopilotActionCardDTO`
    - `action`: `'CART_UPDATE' | 'CART_ADD' | 'CART_CLEAR' | 'DISH_RETURN_REQUEST' | 'CART_ADD_AND_SUBMIT'`
    - `dishId`: Long
    - `dishName`: String
    - `delta`: Integer
    - `currentQty`: Integer
    - `targetQty`: Integer
    - `unitPrice`: BigDecimal
    - `priceDelta`: BigDecimal
    - `autoSubmit`: Boolean
    - `requireConfirm`: Boolean
    - `confirmText`: String
    - `cancelText`: String
    - `confirmPrompt`: String

### Order Submission Contract
- Endpoint: `POST /api/customer/session/order/submit`
  - Request: `CustomerOrderSubmitRequest` (`sessionId`, `openid`, `items: [{ dishId, quantity }]`)
  - Response: `CustomerOrderSubmitResponse` (`orderId`, `status`, `totalAmount`, `batchNumber`)

### Waiter Copilot Command Contract
- Endpoint: `POST /api/waiter/copilot/command`
  - Request: `WaiterCopilotCommandRequest` (`storeId`, `waiterId`, `command`)
  - Response: `WaiterCopilotCommandResponse` (`action`, `message`, `data`)

---

## Code Layout
- Backend:
  - `food-recommend-backend/src/main/resources/application.yml`
  - `food-recommend-backend/src/main/java/com/example/foodrecommend/engine/AgentB1CustomerCopilotEngine.java`
  - `food-recommend-backend/src/main/java/com/example/foodrecommend/dto/copilot/CustomerCopilotChatResponse.java`
  - `food-recommend-backend/src/main/java/com/example/foodrecommend/dto/copilot/CopilotActionCardDTO.java`
  - `food-recommend-backend/src/test/java/com/example/foodrecommend/engine/AgentB1CustomerCopilotEngineTest.java`
  - `food-recommend-backend/src/test/java/com/example/foodrecommend/empirical/WechatAuthChallengerEmpiricalTest.java`
  - `food-recommend-backend/src/test/java/com/example/foodrecommend/engine/M1CopilotActionTraceStressTest.java`
- Mini-Program:
  - `food-recommend-miniprogram/project.config.json`
  - `food-recommend-miniprogram/pages/dining/dining.js`
  - `food-recommend-miniprogram/pages/dining/dining.wxml`
  - `food-recommend-miniprogram/pages/dining/dining.wxss`
  - `food-recommend-miniprogram/pages/dining/dining_action_trace.test.cjs`
  - `food-recommend-miniprogram/pages/dining/dining_m2_adversarial_challenge.test.cjs`
  - `food-recommend-miniprogram/pages/dining/dining_m2_challenger2_stress.test.cjs`
  - `food-recommend-miniprogram/package.json`
- Frontend Web:
  - `food-recommend-frontend/src/api/index.js`
  - `food-recommend-frontend/src/components/copilot/OwnerCopilotDrawer.vue`
  - `food-recommend-frontend/src/components/copilot/WaiterCopilotDrawer.vue`
  - `food-recommend-frontend/src/layouts/MainLayout.vue`
- Documentation:
  - `docs/copilot-system.md`
  - `docs/dev-guide.md`
  - `PROJECT.md`

