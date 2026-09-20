# E2E Test Infra: 餐饮AI多智能体控制系统 (Restaurant AI Control System)

## Test Philosophy
- Opaque-box, requirement-driven testing derived from `ORIGINAL_REQUEST.md`.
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
   - Admin opens Dashboard overview (¥1,109.00) and Customer Center; total of all customer cumulative spends matches Dashboard revenue to the cent (¥1,109.00). In-flight orders do not leak into completed spend.
5. **Scenario 5: Mixed Order AI Attribution Accuracy**:
   - Diner accepts 1 AI recommended dish and self-adds 3 menu dishes. Order history and admin records show "1道已采纳", with the 3 autonomous dishes clearly grouped under "顾客自主加菜".

## Coverage Thresholds
- Tier 1: ≥5 per feature
- Tier 2: ≥5 per feature (boundary and error inputs)
- Tier 3: Pairwise interaction across batch flow, return, and revenue closing
- Tier 4: ≥5 realistic end-to-end dining scenarios
