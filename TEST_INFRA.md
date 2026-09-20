# E2E Test Infra: 餐饮AI多智能体控制系统 (Restaurant AI Multi-Agent Control System)

## Test Philosophy
- Opaque-box, requirement-driven testing covering Customer, Waiter, Kitchen, and Owner personas.
- Methodology: Category-Partition + Boundary Value Analysis + Pairwise Combinatorial + Real-World Workload Testing.
- Zero flaky tests: deterministic assertions against real state machines and UI responses.

## Feature Inventory Coverage Matrix
| # | Feature | Requirement | Tier 1 (Isolation) | Tier 2 (Boundary) | Tier 3 (Pairwise) | Tier 4 (Workload) |
|---|---------|-------------|:------------------:|:-----------------:|:-----------------:|:-----------------:|
| 1 | Multi-turn Spec Clarification | R1 | 5 | 5 | ✓ | ✓ |
| 2 | Specification in Cart & Order | R1 | 5 | 5 | ✓ | ✓ |
| 3 | Dynamic Suggestion Chips | R1 | 5 | 5 | ✓ | ✓ |
| 4 | Dish Highlight & Auto-scroll | R1 | 5 | 5 | ✓ | ✓ |
| 5 | Atomic Stock Deduction | R1 | 5 | 5 | ✓ | ✓ |
| 6 | Urge WebSocket Broadcasting | R1, R2 | 5 | 5 | ✓ | ✓ |
| 7 | Actionable Degradation Card | R4 | 5 | 5 | ✓ | ✓ |
| 8 | Customer Session Isolation | R4 | 5 | 5 | ✓ | ✓ |
| 9 | Dish-Level Lifecycle State Machine | R2 | 5 | 5 | ✓ | ✓ |
| 10 | Natural Language Dish Status Updates | R2 | 5 | 5 | ✓ | ✓ |
| 11 | Kitchen KDS View & Controls | R2 | 5 | 5 | ✓ | ✓ |
| 12 | Real-time WebSocket Event Bus | R2 | 5 | 5 | ✓ | ✓ |
| 13 | Secondary Confirmation Protection | R4 | 5 | 5 | ✓ | ✓ |
| 14 | ECharts Library Integration | R3 | 5 | 5 | ✓ | ✓ |
| 15 | Generative ECharts Component | R3 | 5 | 5 | ✓ | ✓ |
| 16 | Owner BI ECharts Options | R3 | 5 | 5 | ✓ | ✓ |
| 17 | Table Turnover Rate (翻台率) Tool | R3 | 5 | 5 | ✓ | ✓ |
| 18 | BI Data Export | R3 | 5 | 5 | ✓ | ✓ |
| 19 | Thinking Chain Card Polish | R3 | 5 | 5 | ✓ | ✓ |

## Test Architecture
- **Backend Test Runner**:
  - Environment: Java 17 (`$env:JAVA_HOME="C:\Users\29602\.jdks\ms-17.0.17"`)
  - Command: `& "C:\IDEA\IntelliJ IDEA 2025.2.1\plugins\maven\lib\maven3\bin\mvn.cmd" test -f "food-recommend-backend/pom.xml"`
- **Frontend Test & Build Runner**:
  - Environment: Node.js
  - Command: `npm run lint` & `npm run build` in `food-recommend-frontend/`
- **Mini-Program Test Runner**:
  - Environment: Node.js (CommonJS)
  - Command: `npm run lint` & `npm test` in `food-recommend-miniprogram/`

## Real-World Application Scenarios (Tier 4)
| # | Scenario | Features Exercised | Complexity |
|---|----------|--------------------|------------|
| 1 | Rush Hour Order-to-Serve | F1, F2, F4, F5, F9, F11, F12 | High |
| 2 | Urge & Return Dish Flow | F6, F9, F10, F12, F13 | High |
| 3 | Evening Owner BI & Turnover Analysis | F14, F15, F16, F17, F18, F19 | High |
| 4 | Offline / Degradation Fallback | F7, F8, F13 | Medium |
| 5 | Cross-Table Eavesdrop Defense | F8, F13 | Medium |

## Coverage Thresholds
- Tier 1: ≥5 per feature (Total ≥ 95 test assertions)
- Tier 2: ≥5 per feature boundary (Total ≥ 95 test assertions)
- Tier 3: Pairwise coverage across Customer, Waiter, Kitchen, Owner personas
- Tier 4: ≥5 realistic full-cycle end-to-end scenarios
