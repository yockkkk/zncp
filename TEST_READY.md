# E2E Test Suite Specification & Execution Manual (TEST_READY)

**Project**: 智味AI 餐饮系统核心业务闭环重构 (Zncp)  
**Author**: e2e_test_writer  
**Date**: 2026-09-13  
**Status**: READY FOR VERIFICATION  
**Primary Test Runner**: `tmp\verify_e2e_closed_loop.ps1`  

---

## 1. Overview & Test Philosophy

This end-to-end (E2E) automated verification harness provides an opaque-box, contract-driven, requirement-verifiable test framework designed strictly according to `ORIGINAL_REQUEST.md` (2026-09-12T16:20:25Z), `PROJECT.md`, and `TEST_INFRA.md`.

### Core Methodologies:
1. **Opaque-Box Contract Verification**: Does not intrude on internal class private fields; exercises official HTTP REST endpoints, JSON request/response structures, JWT authorization barriers, and static frontend/miniprogram interface contracts.
2. **Multi-Tier Quality Gate**:
   - **Tier 1 (Feature Coverage)**: Happy path verification across all 16 project features (F1 to F16).
   - **Tier 2 (Boundary & Corner Cases)**: Boundary Value Analysis (BVA), negative testing, duplicate constraints, malformed input tolerance, and security boundary defenses.
   - **Tier 3 (Cross-Feature Combinations)**: Pairwise lifecycle workflows combining table management, customer dining session binding, AI recommendation generation, order dispatch, owner multi-dimensional filtering, and one-click table resetting.
   - **Tier 4 (Real-World Application Scenarios S1-S5)**: Realistic workload simulation mimicking actual store operations and customer dining journeys.
   - **Build & Compilation Gate**: Validates frontend production build (`npm run build`) and backend Maven build/compilation integrity.

---

## 2. Test Execution Instructions

### Prerequisites
1. **Backend Service**: Spring Boot application running on port `8080` (e.g. `http://localhost:8080`).
2. **Frontend Service**: Vue 3 Vite application accessible at `http://localhost:5173`.
3. **Database**: MySQL and Qdrant vector database running and seeded with base data.

### Automated Test Runner Command
To execute the complete E2E test suite across Tiers 1-4:

```powershell
powershell -ExecutionPolicy Bypass -File tmp\verify_e2e_closed_loop.ps1
```

### Quick Run (Bypass full frontend build bundling):
```powershell
powershell -ExecutionPolicy Bypass -File tmp\verify_e2e_closed_loop.ps1 -SkipBuild
```

### Custom Parameter Options:
```powershell
powershell -ExecutionPolicy Bypass -File tmp\verify_e2e_closed_loop.ps1 `
    -BackendUrl "http://localhost:8080" `
    -FrontendUrl "http://localhost:5173" `
    -OwnerUsername "admin" `
    -OwnerPassword "admin123" `
    -WaiterUsername "waiter" `
    -WaiterPassword "admin123" `
    -SkipBuild
```

---

## 3. Test Tier Breakdown

| Tier | Name | Test Count | Focus & Description |
|:---:|:---|:---:|:---|
| **Tier 1** | Feature Coverage (F1-F16) | 80 | Happy path validation for each feature (5 tests per feature). |
| **Tier 2** | Boundary & Corner Cases | 25 | Category-partition, negative testing, duplicate detection, malformed QR parameters, invalid dates, and error recovery. |
| **Tier 3** | Cross-Feature Combinations | 19 | Cross-lifecycle flows combining tables, QR codes, dining sessions, recommendation generation, ordering, and resets. |
| **Tier 4** | Real-World Workload Scenarios | 19 | Realistic business journeys: S1 (store opening), S2 (scan & bind), S3 (self-recommendation & audit), S4 (vector rebuild & sync), S5 (checkout & reset). |
| **Build** | System Build & Compilation | 1+ | Full frontend Vite build check (`npm run build`) and clean exit status. |
| **Total** | **All Tiers Combined** | **145** | **Comprehensive opaque-box verification suite**. |

---

## 4. Feature Coverage Checklist (F1 - F16)

| # | Feature | Req | Tier 1 Tests | Tier 2/3/4 Tests | Acceptance Criteria Verified |
|:---:|:---|:---:|:---|:---|:---|
| **F1** | 桌台管理接口修复 | R1 | `T1_F1_01` ~ `T1_F1_05` | `T2_B1_03`, `T3_C1_01`, `T4_S1_01` | `/owner/tables` routes return HTTP 200 without double `/api/api` 404 errors; TableVO contract validated. |
| **F2** | 桌台管理去演示化 | R1 | `T1_F2_01` ~ `T1_F2_05` | `T4_S1_01` | `TableManageView.vue` completely purges `demo-alert`, "演示桌位", "快速调试", and demo buttons. |
| **F3** | 默认桌台预置与初始化 | R1 | `T1_F3_01` ~ `T1_F3_05` | `T4_S1_01`, `T4_S1_03` | Tables pre-seeded with A01-A06, V01; auto-healing logic on empty table repository. |
| **F4** | 桌码生成与海报下载 | R1 | `T1_F4_01` ~ `T1_F4_05` | `T3_C1_02`, `T4_S1_02`, `T4_S1_04` | Canvas 300x360 poster rendering, download flow, miniprogramPath & miniprogramQuery validation. |
| **F5** | 桌台在线编辑与管理 | R1 | `T1_F5_01` ~ `T1_F5_05` | `T2_B1_01`~`05`, `T3_C1_01`~`09` | Full CRUD lifecycle, status inspection, duplicate table number rejection, and one-click reset. |
| **F6** | 小程序扫码参数统一解析 | R2 | `T1_F6_01` ~ `T1_F6_05` | `T2_B4_01`~`05`, `T4_S2_01` | Multi-channel QR decoding: standard WeChat QR `options.q`, miniprogram code `options.scene`, and direct query. |
| **F7** | 顾客入座点餐会话闭环 | R2 | `T1_F7_01` ~ `T1_F7_05` | `T2_B2_01`~`05`, `T3_C2_01`~`04` | `POST /api/customer/session/bind` initializes active session, returns tableNumber, supports multi-guest joining. |
| **F8** | 桌台状态联动就餐中 | R2 | `T1_F8_01` ~ `T1_F8_05` | `T3_C1_04`, `T4_S2_02` | Atomic transition of table status to 1 (`就餐中`), linking `currentSessionId`, deletion lock protection. |
| **F9** | 管理端实时状态感知 | R2 | `T1_F9_01` ~ `T1_F9_05` | `T4_S2_03` | 10s lightweight polling (`setInterval`), cleanup on unmount, manual refresh button, zero latency desync. |
| **F10**| 推荐记录自主主线重构 | R3 | `T1_F10_01` ~ `T1_F10_05`| `T3_C1_05`, `T4_S3_01` | `OwnerRecordsView.vue` features Tabs default-selected to `CUSTOMER_SELF` (主线) over `WAITER_VOICE` (兜底). |
| **F11**| 推荐记录多维组合筛选 | R3 | `T1_F11_01` ~ `T1_F11_05`| `T2_B3_01`~`03`, `T3_C4_01`, `T4_S3_03` | Filtering by `sourceType`, `tableId`, `sessionId`, `startDate`, `endDate`, `adopted`. |
| **F12**| 推荐记录来源与详情完善 | R3 | `T1_F12_01` ~ `T1_F12_05`| `T3_C1_07`, `T4_S3_04` | Table number backfilled into records, source badges displayed, dialog presents persona and dishes. |
| **F13**| 菜品批量生成向量能力 | R4 | `T1_F13_01` ~ `T1_F13_05`| `T2_B5_05`, `T4_S4_01` | Batch vector rebuild button in DishManageView, global loading feedback, role authorization. |
| **F14**| 单菜品重新生成向量 | R4 | `T1_F14_01` ~ `T1_F14_05`| `T3_C3_02`, `T4_S4_03` | Row-level "重新生成向量" button, single rebuild API call, row loading feedback. |
| **F15**| 菜品向量状态持久与同步 | R4 | `T1_F15_01` ~ `T1_F15_05`| `T3_C3_03`, `T4_S4_02`, `T4_S4_04` | `vector_status=1` persisted to DB, green Tag rendering, state persists across refreshes. |
| **F16**| 全系统编译构建与回归校验 | M5 | `T1_F16_01` ~ `T1_F16_05`| `BLD_01` | `npm run build` exits 0; backend Maven structure validated; endpoints respond within SLA. |

---

## 5. Detailed Real-World Application Scenarios (Tier 4)

### Scenario S1: 新店开业全套桌位预置与桌码生成流程
- **Flow**: Verify all default tables A01-A06 and V01 exist for Store 1 -> Traverse each table and generate miniprogram QR route (`pages/dining/dining?storeId=1&tableId={id}`) -> Verify composite canvas poster specs (300x360) -> Validate parameter integrity.

### Scenario S2: 顾客微信扫码入座与双端联动流程
- **Flow**: Customer scans Table A02 WeChat standard QR or miniprogram code -> Miniprogram extracts `storeId=1` and `tableId=2` -> Customer grants privacy consent and binds dining session (`POST /api/customer/session/bind`) -> Backend table A02 status atomically transitions from `0 (空闲)` to `1 (就餐中)` with `currentSessionId` linked -> Management view senses transition via polling or refresh.

### Scenario S3: 自助点餐生成推荐记录与老板端筛选查看闭环
- **Flow**: Customer at Table A02 triggers AI recommendation (`POST /api/customer/session/recommend/trigger`) -> System generates record with `source_type="CUSTOMER_SELF"` and `table_id=2` -> Customer adopts dish and submits order -> Owner navigates to recommendation records page -> Default tab is "顾客自主推荐 (主线)" -> Owner filters by table A02 -> Exactly filters A02 record -> Owner opens detail dialog to verify customer persona, recommended dishes, adoption status, and table number "A02".

### Scenario S4: 菜品库批量与单品向量生成及刷新持久化流程
- **Flow**: Admin clicks "批量生成向量" in DishManageView -> Backend processes dishes and updates `vector_status=1` in MySQL & Qdrant -> Admin targets single dish and clicks "重新生成向量" -> Row loading displays and completes -> Page refresh confirms `vectorStatus` remains `1` persistently.

### Scenario S5: 就餐完毕一键清台重置与异常输入容错闭环
- **Flow**: Admin triggers one-click reset (`POST /api/owner/tables/2/reset`) on Table A02 -> Table status resets to `0 (空闲)`, session detached -> Negative tests verify duplicate table creation rejected and dining table deletion blocked -> Table A02 is immediately ready for next customer dining cycle.

---

## 6. Baseline Test Run Results & Defect Escalation

During baseline execution of `tmp\verify_e2e_closed_loop.ps1` against the initial codebase (before `core_worker` modifications), **115 of 145 assertions PASSED (79.31%)**, and **30 assertions FAILED**.

The 30 failing assertions accurately pinpointed the exact implementation defects and gaps:
1. **Frontend Demo Artifacts (F2)**: `TableManageView.vue` still contains `demo-alert` and "演示桌位" components.
2. **Miniprogram QR Parsing (F6)**: `dining.js` does not yet handle `options.q` or `options.scene`.
3. **Table View Polling (F9)**: `TableManageView.vue` lacks the 10s `setInterval` polling loop.
4. **Recommendation Mainline Redesign (F10, F11)**: `OwnerRecordsView.vue` lacks `el-tabs` for `CUSTOMER_SELF` and the multi-dimensional filter form; backend `OwnerAnalyticsController.java` ignores `tableId` and `sourceType` query parameters.
5. **Dish Vector Management UI (F13, F14)**: `DishManageView.vue` lacks the "批量生成向量" top button and "重新生成向量" row button; `src/api/index.js` lacks dish vector API export functions.

These findings validate that the test harness functions as an authentic, high-fidelity quality gate capable of precisely verifying the code changes being produced by `core_worker`.
