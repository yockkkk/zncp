# E2E Test Infra: Restaurant Lifecycle & Consistency Refactoring

## Test Philosophy
- Opaque-box, requirement-driven. Derives from ORIGINAL_REQUEST.md (2026-09-16T08:12:58Z).
- Verifies system behavior via HTTP REST APIs, database queries, and WebSocket notifications.
- Pass/Fail semantics: All assertions must pass (exit code 0). Zero failures allowed.

## Feature Inventory & Test Coverage
| # | Feature | Requirement | Tier 1 (Feature) | Tier 2 (Boundary) | Tier 3 (Cross-Feature) |
|---|---------|-------------|:----------------:|:-----------------:|:----------------------:|
| 1 | Ordering occupies table | R1 | 5 tests | 5 tests | ✓ |
| 2 | Table panorama consistency (no A02 inversion) | R1 | 5 tests | 5 tests | ✓ |
| 3 | Order lifecycle (PENDING->CONFIRMED->SERVED->COMPLETED) | R2 | 5 tests | 5 tests | ✓ |
| 4 | Historical 64 orders calibrated to COMPLETED | R2 | 5 tests | 5 tests | ✓ |
| 5 | Checkout sets table to 2 DIRTY + broadcasts alert | R3 | 5 tests | 5 tests | ✓ |
| 6 | Clear table sets table to 0 IDLE + unbinds session + orders COMPLETED | R3 | 5 tests | 5 tests | ✓ |
| 7 | Financial Invariants (4800 = 2797 + 2003 = 4623 + 177) | R4 | 5 tests | 5 tests | ✓ |
| 8 | Multi-end label mappings ('就餐中 · 菜品已上齐', '已完成 · 结账离店') | R2 | 5 tests | 5 tests | ✓ |

## Test Architecture
- **E2E Test Runner**: `tmp/verify_lifecycle_consistency.ps1` (PowerShell E2E suite) and Maven test `OrderLifecycleE2ETest.java`
- **Invocation**:
  - `powershell.exe -ExecutionPolicy Bypass -File tmp/verify_lifecycle_consistency.ps1`
  - `mvn test -Dtest=OrderLifecycleE2ETest`
- **Output**: JSON/Text reporting pass/fail for each invariant and scenario.

## Real-World Application Scenarios (Tier 4)
| # | Scenario | Features Exercised | Complexity |
|---|----------|--------------------|------------|
| 1 | Full Guest Dining Cycle: QR Scan -> Point Dishes -> Kitchen Confirm -> Waiter Serve -> Customer Checkout -> Waiter Clean Table -> Next Guest QR Scan | F1, F3, F5, F6 | High |
| 2 | Panorama Anti-Inversion: Orphan order detection and dynamic table status correction | F2, F3 | Medium |
| 3 | End-of-Day Financial Reconciliation: 64 Historical Orders + Live Orders -> Verify ¥4800, ¥2797, ¥2003, ¥4623, ¥177 | F4, F7 | High |
| 4 | Abnormal Clear Table: Guest leaves without paying -> Abnormal clear -> Loss recorded, table freed, order marked | F5, F7 | Medium |
| 5 | Multi-Batch Dining: Guest orders batch 1, then orders batch 2 -> Total status aggregate -> Checkout -> Clean table | F1, F3, F5, F6 | High |

## Coverage Thresholds
- Tier 1: >=5 tests per feature
- Tier 2: >=5 tests per feature
- Tier 3: Pairwise coverage of major feature interactions
- Tier 4: >=5 realistic end-to-end application scenarios
