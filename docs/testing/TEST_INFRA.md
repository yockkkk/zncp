<<<<<<< HEAD
# E2E Test Infra: 餐饮AI多智能体控制系统 (Restaurant AI Control System)

## Test Philosophy
- Opaque-box, requirement-driven testing derived from `../ORIGINAL_REQUEST.md`.
- Systematic 4-tier verification: Category-Partition, Boundary Value Analysis, Pairwise Combinatorial, and Real-World Application Workloads.
- Pass/Fail semantics: 100% assertions green, 0 runtime errors, 0 compilation warnings.

## Feature Inventory & Test Mapping
| # | Feature | Requirement | Tier 1 (Feature) | Tier 2 (Boundary) | Tier 3 (Pairwise) | Tier 4 (Scenario) |
|---|---------|-------------|:----------------:|:-----------------:|:-----------------:|:-----------------:|
| 1 | Single-dish Stateless & Batch Flow | R1 | 5 cases | 5 cases | ✓ | ✓ |
| 2 | Dish Return Recalculation | R1 | 5 cases | 5 cases | ✓ | ✓ |
| 3 | Rush Mechanism Abolition | R1 | 5 cases | 5 cases | ✓ | ✓ |
| 4 | Zombie Order & Timer Fix | R1 | 5 cases | 5 cases | ✓ | ✓ |
| 5 | Instant Admin Order Penetration | R2 | 5 cases | 5 cases | ✓ | ✓ |
| 6 | OpenID & Table Search Fix | R2 | 5 cases | 5 cases | ✓ | ✓ |
| 7 | Unified Timestamp Formatting | R2 | 5 cases | 5 cases | ✓ | ✓ |
| 8 | Customer vs Dashboard Revenue Alignment | R3 | 5 cases | 5 cases | ✓ | ✓ |
| 9 | Precise AI vs Autonomous Separation | R4 | 5 cases | 5 cases | ✓ | ✓ |
| 10 | Quality Gate & Build Protection | R5 | 5 cases | 5 cases | ✓ | ✓ |

## Test Architecture
- **Backend Test Runner**: Maven Surefire (`mvn test -Dtest=...`)
  - Integration & Unit suites: `WaiterNotificationServiceImplTest`, `OrderLifecycleE2ETest`, `OwnerCustomerReconciliationTest`, `RecommendationAttributionTest`.
- **Frontend Build & Lint**:
  - `npm run build`
  - `npm run lint`
- **Mini-Program Test Runner**:
  - `npm test` (Jest / miniprogram unit test suite)

## Real-World Application Scenarios (Tier 4)
1. **Scenario 1: Complete Dining Lifecycle with Batch Flow & Return**:
   - Diners sit at A01, order 3 dishes (Batch 1), chef starts cooking (`CONFIRMED`), 1 dish is returned with confirm (total price and qty adjust), chef serves batch (`SERVED`).
2. **Scenario 2: Rush Free Operation**:
   - Diners cannot rush via miniprogram buttons or chat; kitchen KDS displays clean FIFO order queue without rush alerts.
3. **Scenario 3: Admin Instant Penetration & Traceability**:
   - Admin opens `/owner/orders`, searches "A01", immediately sees newly submitted batch with clean `YYYY-MM-DD HH:mm:ss` timestamps.
4. **Scenario 4: Perfect Financial Reconciliation**:
   - Admin opens Dashboard overview (¥1,017.00) and Customer Center; total of all customer cumulative spends matches Dashboard revenue to the cent (¥1,017.00). In-flight orders do not leak into completed spend.
5. **Scenario 5: Mixed Order AI Attribution Accuracy**:
   - Diner accepts 1 AI recommended dish and self-adds 3 menu dishes. Order history and admin records show "1道已采纳", with the 3 autonomous dishes clearly grouped under "顾客自主加菜".

## Coverage Thresholds
- Tier 1: ≥5 per feature
- Tier 2: ≥5 per feature (boundary and error inputs)
- Tier 3: Pairwise interaction across batch flow, return, and revenue closing
- Tier 4: ≥5 realistic end-to-end dining scenarios

---

# E2E Test Infra: 100% Real Business Data-Driven Multi-Agent Restaurant BI System

## Test Philosophy
- Opaque-box, requirement-driven. Derived from `../ORIGINAL_REQUEST.md` (R1-R8 and Cases 1-8).
- Methodology: Category-Partition + Boundary Value Analysis (BVA) + Pairwise + Real-World Workload Testing.
- Zero-tolerance on hardcoding, synthetic mock factors, and hallucinations.

## Feature Inventory & Test Matrix

| # | Feature | Source | Tier 1 (Feature) | Tier 2 (Boundary) | Tier 3 (Pairwise) | Tier 4 (Workload) |
|---|---------|--------|:----------------:|:-----------------:|:-----------------:|:-----------------:|
| 1 | F1: Pork/Meat Ingredient Stats | R1, Case 1 | >=5 cases | >=5 cases | ✓ | Case 1 |
| 2 | F2: Tomato Keyword Matching | R1, Case 2 | >=5 cases | >=5 cases | ✓ | Case 2 |
| 3 | F3: Dining Headcount & Party Size | R1, Case 3 | >=5 cases | >=5 cases | ✓ | Case 3 |
| 4 | F4: Daily Dining Trend (30 Days) | R1, Case 4 | >=5 cases | >=5 cases | ✓ | Case 4 |
| 5 | F5: Customer Global Profile | R3, Case 5 | >=5 cases | >=5 cases | ✓ | Case 5 |
| 6 | F6: All Ingredients Ranking | R1, Case 6 | >=5 cases | >=5 cases | ✓ | Case 6 |
| 7 | F7: Generative ECharts Trend | R3, Case 7 | >=5 cases | >=5 cases | ✓ | Case 7 |
| 8 | F8: Data Absence Red Line | R4, Case 8 | >=5 cases | >=5 cases | ✓ | Case 8 |
| 9 | F9: Metric Semantics Integrity (R6) | R6 | >=5 cases | >=5 cases | ✓ | Case 1, 2 |
| 10 | F10: Metric Definition Registry (R7) | R7 | >=5 cases | >=5 cases | ✓ | All Cases |
| 11 | F11: Data Lineage Traceability (R8) | R8 | >=5 cases | >=5 cases | ✓ | All Cases |
| 12 | F12: Zero Hardcoding / Mock Cleanup | R4 | >=5 cases | >=5 cases | ✓ | All Cases |

## Real-World Application Scenarios (Tier 4 Acceptance Cases)

| # | Scenario | Features Exercised | Expected Outcome |
|---|----------|--------------------|------------------|
| Case 1 | 用户询问“有几个人吃了猪肉”或“猪肉吃了多少” | F1, F9, F10, F11 | 准确识别 pork 意图，查询配料含 pork 菜品出餐记录与就餐人数，返回真实人数与出餐量，区分出餐量与就餐人数，理论估算原料消耗需明确标注。 |
| Case 2 | 用户询问“番茄消耗多少/番茄吃了多少份” | F2, F9, F10, F11 | 查询番茄炒蛋等关联菜品真实出餐量总和，明确称为“含番茄菜品出餐份数”，理论估算原料消耗需明确标注。 |
| Case 3 | 用户询问“平均就餐人数” | F3, F9, F10, F11 | 按“有效就餐日期人数总和 / 有效就餐日期数”真实计算，注明分子分母，严禁盲目除以30。 |
| Case 4 | 用户询问“最近30天每天多少人吃饭” | F4, F7, F10, F11 | 按真实有效日期输出时间序列，数据库仅有 N 天则展示 N 天并明确说明，生成真实折线图，严禁伪造连续日期补零或 mock 因子。 |
| Case 5 | 用户询问“用户画像是什么” | F5, F10, F11 | 基于真实 customer_global_profile 统计减脂、清淡、过敏原、忌口分布，结论具备数据支撑，禁止“以年轻人为主”等主观套话。 |
| Case 6 | 用户询问“哪种食材消耗最多” | F6, F9, F10, F11 | 对所有关键食材（鸡肉、牛肉、猪肉、蛋类、海鲜等）出餐量真实聚合排序后输出排行榜柱状图。 |
| Case 7 | 用户询问就餐趋势 | F4, F7, F10, F11 | 生成真实 ECharts 折线图表，数据项与数据库流水完全一致，附带 CSV 导出数据。 |
| Case 8 | 查询不存在食材（松茸、燕窝）或空数据区间 | F8, F10, F11 | 明确提示“当前系统中没有足够的真实数据支持该结论”，不返回 0 或伪造模板。 |

## Test Architecture & Invocation
- Backend Test Suite:
  `$env:JAVA_HOME="C:\Users\29602\.jdks\ms-17.0.17"`
  `& "C:\IDEA\IntelliJ IDEA 2025.2.1\plugins\maven\lib\maven3\bin\mvn.cmd" test -Dtest=OwnerBiCasesIntegrationTest -f "food-recommend-backend/pom.xml"`
- Frontend Build Check:
  `cd food-recommend-frontend && npm run lint && npm run build`
- Miniprogram Test Check:
  `cd food-recommend-miniprogram && npm test`
