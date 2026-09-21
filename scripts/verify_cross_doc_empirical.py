import os
import re
import json
import pptx

def verify():
    results = {
        "metric_invariance": {},
        "codebase_scale": {},
        "cross_doc_parity": {},
        "failures": []
    }

    pptx_path = "智味AI_湖南省程序设计竞赛_答辩演示.pptx"
    md_path = "docs/competition/智味AI_湖南省程序设计竞赛_答辩演讲逐字稿与专家问答预案.md"
    prs = pptx.Presentation(pptx_path)
    with open(md_path, "r", encoding="utf-8") as f:
        md_text = f.read()

    # 1. Metric & Constant Invariance
    # 1.1 14-day exponential half life
    agent_a3_path = "food-recommend-backend/src/main/java/com/example/foodrecommend/engine/AgentA3DynamicEvolution.java"
    with open(agent_a3_path, "r", encoding="utf-8") as f:
        a3_code = f.read()

    has_half_life = "HALF_LIFE_DAYS = 14.0;" in a3_code
    has_min_reviews = "COLD_START_MIN_REVIEWS = 3;" in a3_code
    has_half_life_formula = "Math.pow(0.5, deltaDays / HALF_LIFE_DAYS)" in a3_code
    lambda_val = round(0.69314718056 / 14.0, 5) # 0.04951

    results["metric_invariance"]["14_day_half_life"] = {
        "HALF_LIFE_DAYS_14": has_half_life,
        "COLD_START_MIN_REVIEWS_3": has_min_reviews,
        "half_life_formula_pow": has_half_life_formula,
        "calculated_lambda": lambda_val,
        "lambda_in_md": ("0.04951" in md_text) or ("\\lambda \\approx 0.04951" in md_text)
    }

    # 1.2 降级排序性能（本地确定性双关键码，断网熔断兜底路径）
    #     实测口径由 FoodSafetyEmpiricalBenchmarkTest 产出：154 道在架菜品候选 P99=0.114ms / P50=0.037ms
    #     旧的 1.1s（端到端）/ 48ms（熔断）/ 99.99% 因无代码或测试出处，已从 PPT 与讲稿中移除
    exp_json_path = "scripts/experiments/results/experiments.json"
    mean_ms = None
    if os.path.exists(exp_json_path):
        with open(exp_json_path, "r", encoding="utf-8") as f:
            exp_data = json.load(f)
        det_total = exp_data.get("latency", {}).get("measured_deterministic", {}).get("deterministic_total", {})
        mean_ms = det_total.get("mean_ms")  # 历史确定性算子参考值，不再作为对外口径

    rerank_impl_path = "food-recommend-backend/src/main/java/com/example/foodrecommend/service/impl/AiRerankServiceImpl.java"
    with open(rerank_impl_path, "r", encoding="utf-8") as f:
        rerank_code = f.read()

    has_fallback = "buildRuleBasedFallback" in rerank_code

    results["metric_invariance"]["latency"] = {
        "experiments_json_mean_ms_reference": mean_ms,
        "has_rerank_fallback": has_fallback,
        "p99_0_114ms_in_md": "0.114" in md_text,
        "p50_0_037ms_in_md": "0.037" in md_text,
        "legacy_1_1s_removed_from_md": ("1.1s" not in md_text) and ("1.1秒" not in md_text),
        "legacy_48ms_removed_from_md": ("48ms" not in md_text) and ("48毫秒" not in md_text)
    }

    # 1.3 Food safety: RESTRICTION_TAGS Hash Set O(1) + 310 组对抗探针零漏放（实测）
    matching_impl_path = "food-recommend-backend/src/main/java/com/example/foodrecommend/service/impl/DishMatchingServiceImpl.java"
    with open(matching_impl_path, "r", encoding="utf-8") as f:
        matching_code = f.read()

    has_restriction_tags = "Map<String, Set<String>> RESTRICTION_TAGS" in matching_code
    has_set_contains = "forbidden.contains(t)" in matching_code

    results["metric_invariance"]["food_safety"] = {
        "has_RESTRICTION_TAGS_Map_Set": has_restriction_tags,
        "has_O1_contains": has_set_contains,
        "adversarial_probes_310_in_md": "310" in md_text,
        "zero_leak_claim_in_md": "零漏放" in md_text,
        "naive_baseline_leak_rate_27_4_in_md": "27.4%" in md_text,
        "legacy_100_percent_claim_removed": ("100.0%" not in md_text)
    }

    # 1.4 高毛利择优（降级排序，同销量按 gross_margin 降序决胜）：实测 0.715 -> 0.783
    results["metric_invariance"]["high_margin"] = {
        "baseline_margin_0_715_in_md": "0.715" in md_text,
        "reranked_margin_0_783_in_md": "0.783" in md_text,
        "legacy_24_5_removed_from_md": ("+24.5%" not in md_text) and ("24.5%" not in md_text)
    }

    # 1.5 财务恒等：随库种子数据口径 1,017 = 889 + 128；332 + 385 + 300 = 1,017
    #     恒等式本身由 Challenger2EmpiricalVerificationTest 以确定性夹具断言守卫（夹具值 4800 = 4623 + 177）
    test_suite_path = "food-recommend-backend/src/test/java/com/example/foodrecommend/engine/Challenger2EmpiricalVerificationTest.java"
    with open(test_suite_path, "r", encoding="utf-8") as f:
        test_code = f.read()

    seed_values = ["1,017.00", "889.00", "128.00", "332.00", "385.00", "300.00"]

    results["metric_invariance"]["financial_conservation"] = {
        "identity_guarded_by_unit_test": ("4800.00" in test_code and "4623.00" in test_code and "177.00" in test_code),
        "seed_values_in_md": {v: (v in md_text) for v in seed_values},
        "math_identity_889_plus_128_eq_1017": (889.00 + 128.00 == 1017.00),
        "math_identity_332_plus_385_plus_300_eq_1017": (332.00 + 385.00 + 300.00 == 1017.00),
        "legacy_fixture_4800_removed_from_md": ("4,800" not in md_text) and ("4800" not in md_text)
    }

    # 1.6 Codebase scale: 35,000+ lines
    exts = {'.java', '.vue', '.js', '.ts', '.wxml', '.wxss', '.json', '.sql', '.py', '.css', '.html'}
    dirs_to_check = ['food-recommend-backend', 'food-recommend-frontend', 'food-recommend-miniprogram', 'scripts']
    total_lines = 0
    by_dir = {}
    for d in dirs_to_check:
        d_lines = 0
        for root, _, files in os.walk(d):
            if any(ign in root for ign in ['node_modules', 'target', '.git', 'dist', '.idea']):
                continue
            for fn in files:
                if os.path.splitext(fn)[1].lower() in exts:
                    p = os.path.join(root, fn)
                    try:
                        with open(p, 'r', encoding='utf-8', errors='ignore') as fp:
                            c = sum(1 for _ in fp)
                            d_lines += c
                            total_lines += c
                    except:
                        pass
        by_dir[d] = d_lines

    results["codebase_scale"] = {
        "total_lines": total_lines,
        "by_dir": by_dir,
        "exceeds_35k": total_lines >= 35000
    }

    # 2. Cross-Document Parity: PPTX vs Markdown
    # Slide by slide analysis
    slide_evaluations = []
    for idx, slide in enumerate(prs.slides, 1):
        # Extract text frames
        slide_texts = []
        for s in slide.shapes:
            if s.has_text_frame:
                slide_texts.append(s.text_frame.text)
        combined_slide_text = "\n".join(slide_texts)

        notes = slide.notes_slide.notes_text_frame.text if slide.has_notes_slide and slide.notes_slide.notes_text_frame else ""

        # Search for corresponding section in Markdown
        slide_pattern = rf"Slide {idx}:"
        md_has_slide = bool(re.search(slide_pattern, md_text))

        # Check key themes per slide
        eval_item = {
            "slide_idx": idx,
            "has_notes": len(notes) > 50,
            "notes_len": len(notes),
            "slide_text_len": len(combined_slide_text),
            "md_has_slide_header": md_has_slide
        }

        if idx == 1:
            eval_item["theme"] = "Cover / Team Intro"
            eval_item["checks"] = {
                "has_zhiwei_title": "智味AI" in combined_slide_text,
                "has_competition_label": "湖南省" in combined_slide_text or "程序设计竞赛" in combined_slide_text,
            }
        elif idx == 2:
            eval_item["theme"] = "Agenda / Navigation"
            eval_item["checks"] = {
                "has_5_sections": "背景" in combined_slide_text and "架构" in combined_slide_text and "亮点" in combined_slide_text,
            }
        elif idx == 3:
            eval_item["theme"] = "Background / Pain Points"
            eval_item["checks"] = {
                "has_taboo_conflict": "忌口" in combined_slide_text or "冲突" in combined_slide_text,
                "has_hallucination": "幻觉" in combined_slide_text,
            }
        elif idx == 4:
            eval_item["theme"] = "Requirements / 3 Copilots"
            eval_item["checks"] = {
                "has_B1": "B1" in combined_slide_text or "顾客" in combined_slide_text,
                "has_B2": "B2" in combined_slide_text or "服务员" in combined_slide_text,
                "has_B3": "B3" in combined_slide_text or "店主" in combined_slide_text,
            }
        elif idx == 5:
            eval_item["theme"] = "System Architecture / 4 Layers 13 Agents"
            eval_item["checks"] = {
                "has_4_layers": "4" in combined_slide_text or "四层" in combined_slide_text or "L1" in notes,
                "has_13_agents": "13" in combined_slide_text or "13-Agent" in notes,
            }
        elif idx == 6:
            eval_item["theme"] = "Core Highlights / Algorithms"
            eval_item["checks"] = {
                "has_O1_isolation": "O(1)" in combined_slide_text or "倒排" in combined_slide_text,
                "has_14_day_half_life": "14" in combined_slide_text or "半衰期" in combined_slide_text,
            }
        elif idx == 7:
            eval_item["theme"] = "Results / Metrics (Empirical)"
            eval_item["checks"] = {
                "has_p99_0_114ms": ("0.114" in combined_slide_text) or ("0.11ms" in combined_slide_text),
                "has_310_adversarial_probes": "310" in combined_slide_text,
                "has_reranked_margin_0_783": ("0.783" in combined_slide_text) or ("0.78" in combined_slide_text),
                "has_seed_balance_1017": ("1,017" in combined_slide_text) or ("1017" in combined_slide_text),
            }
        elif idx == 8:
            eval_item["theme"] = "Team Division"
            eval_item["checks"] = {
                "has_4_members": "成员1" in combined_slide_text or "算法" in combined_slide_text,
            }
        elif idx == 9:
            eval_item["theme"] = "Summary & Edge SLM"
            eval_item["checks"] = {
                "has_slm": "SLM" in combined_slide_text or "小模型" in combined_slide_text or "蒸馏" in combined_slide_text,
                "has_thanks": "致谢" in combined_slide_text or "Q&A" in combined_slide_text or "答辩" in combined_slide_text,
            }

        slide_evaluations.append(eval_item)

    results["cross_doc_parity"]["slides"] = slide_evaluations

    # 3. Terminology Parity
    # 13-Agent naming across docs
    terms = [
        "13-Agent", "4 层", "B1", "B2", "B3",
        "Agent 0", "Agent 1", "Agent 2", "Agent 3", "Agent 4", "Agent 5", "Agent 6",
        "Agent A1", "Agent A2", "Agent A3", "Agent A4",
        "SLM", "边缘蒸馏"
    ]
    term_presence = {}
    for t in terms:
        in_pptx = any(t in s.get("notes", "") or t in s.get("text", "") for s in [
            {"notes": sl.notes_slide.notes_text_frame.text if sl.has_notes_slide and sl.notes_slide.notes_text_frame else "",
             "text": " ".join([sh.text_frame.text for sh in sl.shapes if sh.has_text_frame])}
            for sl in prs.slides
        ])
        in_md = t in md_text
        term_presence[t] = {"in_pptx": in_pptx, "in_md": in_md}

    results["cross_doc_parity"]["terminology"] = term_presence

    return results

if __name__ == "__main__":
    res = verify()
    print(json.dumps(res, indent=2, ensure_ascii=False))
