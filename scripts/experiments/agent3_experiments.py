#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Offline experiment harness for Zhiwei AI.

Faithful Python re-implementation of the deterministic parts of the pipeline:

  * DishMatchingServiceImpl (Agent 3): status / vector / stock / price /
    safety filtering, popularity+boost scoring, top-20 truncation.
  * AiRerankServiceImpl post-processing (Agent 4): candidate field projection,
    dishId -> Dish mapping, the score < 60 drop and the empty-result fallback.

The menu M is parsed from
food-recommend-backend/src/main/resources/db/data.sql (the shipped seed menu).

No model API, database or vector store is contacted. Every number this script
prints is produced by deterministic code over the shipped seed menu, so the
results are reproducible on any machine with a stdlib-only Python 3.

Stages that cannot be executed offline (ASR, vision, LLM) are reported as
DECLARED (read off the source code / config), never as measured.

Usage:
    python scripts/experiments/agent3_experiments.py [--json OUT.json]
"""
from __future__ import annotations

import argparse
import json
import math
import re
import time
from pathlib import Path

import sys
sys.path.insert(0, str(Path(__file__).resolve().parent))
from dish_names_en import category_en, dish_en, taste_en, term_en  # noqa: E402

ROOT = Path(__file__).resolve().parents[2]
DATA_SQL = ROOT / "food-recommend-backend/src/main/resources/db/data.sql"
INGREDIENTS_SQL = ROOT / "food-recommend-backend/src/main/resources/db/dish_ingredients.sql"

# Agent 3 constants, mirrored from FeedbackBoostProperties defaults.
BOOST_WEIGHT = 0.15
BOOST_CAP = 5
TOP_K_OUT = 20
# Agent 4 constant, mirrored from AiRerankServiceImpl.
RERANK_SCORE_FLOOR = 60

# data.sql omits vector_status (schema default 0). A deployment runs
# POST /api/owner/dishes/vector/batch-rebuild, which sets it to 1. The harness
# models the post-rebuild state; with the raw seed value the vector filter
# alone would reject the whole menu.
VECTOR_STATUS_AFTER_REBUILD = 1
DEFAULT_GROSS_MARGIN = 0.60  # schema default, data.sql omits the column


# --------------------------------------------------------------------------
# Menu parsing
# --------------------------------------------------------------------------
DISH_COLUMNS = [
    "name", "category", "price", "calories", "protein", "fat", "carbohydrate",
    "taste", "suitable_people", "scene", "tags", "image_url", "description",
    "sales", "stock", "status",
]


def split_sql_tuple(body: str) -> list[str]:
    """Split one `(...)` VALUES body into raw field tokens."""
    out, buf, in_str, i = [], [], False, 0
    while i < len(body):
        ch = body[i]
        if in_str:
            if ch == "\\" and i + 1 < len(body):
                buf.append(body[i + 1])
                i += 2
                continue
            if ch == "'":
                if i + 1 < len(body) and body[i + 1] == "'":
                    buf.append("'")
                    i += 2
                    continue
                in_str = False
                i += 1
                continue
            buf.append(ch)
        else:
            if ch == "'":
                in_str = True
            elif ch == ",":
                out.append("".join(buf).strip())
                buf = []
            else:
                buf.append(ch)
        i += 1
    out.append("".join(buf).strip())
    return out


class Dish:
    __slots__ = ("id", "name", "category", "price", "calories", "protein",
                 "taste", "tags", "description", "sales", "stock", "status",
                 "vector_status", "gross_margin", "ingredients")

    def __init__(self, **kw):
        for k in self.__slots__:
            setattr(self, k, kw.get(k))

    def text(self) -> str:
        """Exact analogue of the dishText concatenation in Java."""
        parts = [self.name or "", self.tags or "", self.description or "",
                 self.taste or "", self.category or ""]
        return " ".join(parts).lower()

    def as_dict(self) -> dict:
        return {k: getattr(self, k) for k in self.__slots__}


def load_menu(path: Path = DATA_SQL) -> list[Dish]:
    """Parse the dish INSERT rows out of data.sql. IDs follow AUTO_INCREMENT."""
    dishes, next_id = [], 1
    in_dish_insert = False
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if line.startswith("INSERT INTO dish "):
            in_dish_insert = True
            continue
        if not in_dish_insert:
            continue
        if line.startswith("INSERT INTO") or line.startswith("USE "):
            in_dish_insert = False
            continue
        if not line.startswith("('"):
            continue
        body = line.rstrip().rstrip(";").rstrip(",").strip()
        if not (body.startswith("(") and body.endswith(")")):
            continue
        vals = split_sql_tuple(body[1:-1])
        if len(vals) != len(DISH_COLUMNS):
            raise ValueError(f"unexpected column count {len(vals)}: {line[:70]}")
        row = dict(zip(DISH_COLUMNS, vals))
        dishes.append(Dish(
            id=next_id,
            name=row["name"],
            category=row["category"],
            price=float(row["price"]),
            calories=int(float(row["calories"])),
            protein=float(row["protein"]),
            taste=row["taste"],
            tags=row["tags"],
            description=row["description"],
            sales=int(row["sales"]),
            stock=int(row["stock"]),
            status=int(row["status"]),
            vector_status=VECTOR_STATUS_AFTER_REBUILD,
            gross_margin=DEFAULT_GROSS_MARGIN,
            ingredients=None,
        ))
        next_id += 1
    apply_curated_ingredients(dishes)
    return dishes


def apply_curated_ingredients(dishes: list[Dish],
                              path: Path = INGREDIENTS_SQL) -> int:
    """Attach curated ingredient tags parsed from dish_ingredients.sql.

    Dishes absent from that file keep ingredients=None and therefore fall back
    to the legacy keyword rule, exactly as the Java service does.
    """
    if not path.exists():
        return 0
    pat = re.compile(r"UPDATE dish SET ingredients = '([^']*)' WHERE name = '(.+)';")
    by_name = {d.name: d for d in dishes}
    hits = 0
    for line in path.read_text(encoding="utf-8").splitlines():
        m = pat.match(line.strip())
        if not m:
            continue
        tags, name = m.group(1), m.group(2).replace("''", "'")
        dish = by_name.get(name)
        if dish is not None:
            dish.ingredients = tags
            hits += 1
    return hits


# --------------------------------------------------------------------------
# Agent 3: deterministic constraint filtering (mirror of DishMatchingServiceImpl)
# --------------------------------------------------------------------------
SPICY_TERMS = ["辣", "剁椒", "泡椒", "川湘", "麻辣", "香辣", "酸辣"]
SEAFOOD_TERMS = ["海鲜", "鱼", "虾", "蟹", "贝", "蚝", "鲍"]
PEANUT_TERMS = ["花生", "花生酱", "坚果"]
PORK_TERMS = ["猪", "大肠", "肥肠", "五花肉", "排骨", "培根", "火腿",
              "东坡肉", "回锅肉", "肉饼"]
VEGETARIAN_TERMS = ["肉", "鸡", "鸭", "鱼", "虾", "蟹", "牛", "羊", "猪",
                    "排骨", "排", "海鲜", "肠", "肝", "肚"]
DIABETES_TERMS = ["甜", "糖醋", "蜜汁", "拔丝", "双皮奶", "西米露", "红豆"]
GOUT_TERMS = ["海鲜", "鱼", "虾", "蟹", "贝", "蚝", "汤", "大肠", "肥肠",
              "肚", "肝"]
HYPERTENSION_TERMS = ["腌", "腊", "炸", "麻辣", "重口味"]

# --------------------------------------------------------------------------
# Structural eligibility (mirror of RESTRICTION_TAGS in DishMatchingServiceImpl).
# Keyword matching over name/tags/description has false negatives (叉烧饭 and
# 糖醋里脊饭 are pork but carry no meat token) and false positives (红烧素鸡 is
# tofu, 鸡蛋羹配米饭 is egg). Set membership over curated tags replaces it; the
# keyword rule survives only as a fallback for dishes with no curated tags.
# --------------------------------------------------------------------------
_MEAT_TAGS = {"pork", "beef", "mutton", "chicken", "duck", "goose", "offal",
              "meat-broth"}
_SEAFOOD_TAGS = {"fish", "shrimp", "crab", "shellfish", "squid", "eel"}
RESTRICTION_TAGS = {
    "素食": _MEAT_TAGS | _SEAFOOD_TAGS,
    "清真": {"pork", "offal"},
    "海鲜": set(_SEAFOOD_TAGS),
    "花生": {"peanut"},
    "痛风": _SEAFOOD_TAGS | {"offal", "meat-broth"},
    "糖尿病": {"added-sugar"},
    "高血压": {"cured", "fried", "chili"},
    "辣": {"chili"},
}


def ingredient_tags(dish: Dish):
    """None means 'not curated' -> caller falls back to the keyword rule."""
    raw = getattr(dish, "ingredients", None)
    if raw is None:
        return None
    return {t.strip().lower() for t in raw.split(",") if t.strip()}


def structured_safe(dish: Dish, restriction: str):
    """True/False are decisions; None means undecidable, fall back to keywords."""
    tags = ingredient_tags(dish)
    if tags is None:
        return None
    forbidden = None
    for key, val in RESTRICTION_TAGS.items():
        if key in restriction:
            forbidden = val
            break
    if forbidden is None:
        return None
    return not (tags & forbidden)


class Guest:
    def __init__(self, name, avoids=None, allergens=None, diseases=None,
                 lifestyles=None):
        self.name = name
        self.avoids = avoids or []
        self.allergens = allergens or []
        self.diseases = diseases or []
        self.lifestyles = lifestyles or []

    def as_dict(self):
        return {"name": self.name, "avoidIngredients": self.avoids,
                "allergens": self.allergens, "diseases": self.diseases,
                "dietLifestyles": self.lifestyles}

    def as_dict_en(self):
        """Same payload with constraint vocabulary glossed for the paper."""
        return {"name": self.name,
                "avoidIngredients": [term_en(x) for x in self.avoids],
                "allergens": [term_en(x) for x in self.allergens],
                "diseases": [term_en(x) for x in self.diseases],
                "dietLifestyles": [term_en(x) for x in self.lifestyles]}


class Profile:
    def __init__(self, people_count=1, consumption_level=None, guests=None,
                 avoids=None, allergens=None, diseases=None, lifestyles=None,
                 scene=None, tastes=None):
        self.people_count = people_count
        self.consumption_level = consumption_level
        self.guests = guests or []
        self.c_avoids = avoids or []
        self.c_allergens = allergens or []
        self.c_diseases = diseases or []
        self.c_lifestyles = lifestyles or []
        self.scene = scene
        self.tastes = tastes or []

    def as_dict(self):
        return {
            "peopleCount": self.people_count,
            "diningScene": self.scene,
            "estimatedConsumptionLevel": self.consumption_level,
            "tastePreferences": self.tastes,
            "guests": [g.as_dict() for g in self.guests],
            "consolidatedAvoids": self.c_avoids,
            "consolidatedAllergens": self.c_allergens,
            "consolidatedDiseases": self.c_diseases,
            "consolidatedDietLifestyles": self.c_lifestyles,
        }

    def as_dict_en(self):
        """Same payload with all constraint vocabulary glossed into English.

        The paper prints this object verbatim, so the gloss has to happen at the
        source rather than being retyped into the manuscript.
        """
        return {
            "peopleCount": self.people_count,
            "diningScene": term_en(self.scene) if self.scene else self.scene,
            "estimatedConsumptionLevel": (term_en(self.consumption_level)
                                          if self.consumption_level else None),
            "tastePreferences": [taste_en(t) for t in self.tastes],
            "guests": [g.as_dict_en() for g in self.guests],
            "consolidatedAvoids": [term_en(x) for x in self.c_avoids],
            "consolidatedAllergens": [term_en(x) for x in self.c_allergens],
            "consolidatedDiseases": [term_en(x) for x in self.c_diseases],
            "consolidatedDietLifestyles": [term_en(x) for x in self.c_lifestyles],
        }


def is_safe_for_guest(dish: Dish, avoids, allergens, diseases, lifestyles,
                      text=None, name=None) -> bool:
    t = dish.text() if text is None else text
    dish_name = (dish.name or "") if name is None else name

    for avoid in avoids or []:
        if not avoid or not avoid.strip():
            continue
        val = avoid.lower().strip()
        structured = structured_safe(dish, val)
        if structured is not None:
            if not structured:
                return False
            continue
        if "辣" in val:
            if any(x in t for x in SPICY_TERMS):
                return False
        elif val in t:
            return False

    for allergen in allergens or []:
        if not allergen or not allergen.strip():
            continue
        val = allergen.lower().strip()
        structured = structured_safe(dish, val)
        if structured is not None:
            if not structured:
                return False
            continue
        if "海鲜" in val:
            if "鱼香" not in dish_name and any(x in t for x in SEAFOOD_TERMS):
                return False
        elif "花生" in val:
            if any(x in t for x in PEANUT_TERMS):
                return False
        elif val in t:
            return False

    for life in lifestyles or []:
        if not life or not life.strip():
            continue
        val = life.strip()
        structured = structured_safe(dish, val)
        if structured is not None:
            if not structured:
                return False
            continue
        if val == "清真":
            if any(x in t for x in PORK_TERMS):
                return False
        elif val == "素食":
            if any(x in t for x in VEGETARIAN_TERMS):
                return False

    for disease in diseases or []:
        if not disease or not disease.strip():
            continue
        val = disease.strip()
        structured = structured_safe(dish, val)
        if structured is not None:
            if not structured:
                return False
            continue
        if "糖尿病" in val:
            if any(x in t for x in DIABETES_TERMS):
                return False
        elif "痛风" in val:
            if any(x in t for x in GOUT_TERMS):
                return False
        elif "高血压" in val:
            if any(x in t for x in HYPERTENSION_TERMS):
                return False
    return True


def is_safe_for_at_least_one(dish: Dish, profile: Profile) -> bool:
    if not profile.guests:
        return is_safe_for_guest(dish, profile.c_avoids, profile.c_allergens,
                                 profile.c_diseases, profile.c_lifestyles)
    if any("清真" in (g.lifestyles or []) for g in profile.guests):
        if any(x in dish.text() for x in PORK_TERMS):
            return False
    return any(is_safe_for_guest(dish, g.avoids, g.allergens, g.diseases,
                                 g.lifestyles) for g in profile.guests)


def guess_serving_size(dish: Dish) -> int:
    n = dish.name or ""
    if "单人" in n or "一人" in n:
        return 1
    if "双人" in n or "情侣" in n or "二人" in n or "两人" in n:
        return 2
    if "三人" in n or "三口" in n:
        return 3
    if "四人" in n:
        return 4
    if "六人" in n:
        return 6
    if "八人" in n:
        return 8
    if dish.category == "多人套餐":
        return 2
    if "套餐" in n:
        return 2
    return 1


def price_match(dish: Dish, profile: Profile) -> bool:
    level = profile.consumption_level
    if dish.price is None:
        return True
    people = profile.people_count if (profile.people_count or 0) > 0 else 1
    per_person = dish.price
    serving = guess_serving_size(dish)
    if serving > 1:
        packages = math.ceil(people / serving)
        per_person = round(dish.price * packages / people + 1e-9, 2)
    if level == "低":
        return per_person <= 30
    if level == "中等":
        return per_person <= 80
    return True


def agent3_score(dish: Dish, boost: dict, sale_norm: int) -> float:
    base = (dish.sales or 0) / float(sale_norm)
    cnt = boost.get(dish.id, 0)
    return base + BOOST_WEIGHT * (min(cnt, BOOST_CAP) / float(BOOST_CAP))


class FilterOutcome:
    def __init__(self):
        self.rejected = {"status": [], "vector": [], "stock": [],
                         "price": [], "safety": []}
        self.eligible = []
        self.ranked = []


def agent3_match(candidates: list[Dish], profile: Profile,
                 boost: dict | None = None) -> FilterOutcome:
    """Mirror of matchDishes() after the vector-search step."""
    boost = boost or {}
    out = FilterOutcome()
    for d in candidates:
        if d.status != 1:
            out.rejected["status"].append(d)
            continue
        if d.vector_status != 1:
            out.rejected["vector"].append(d)
            continue
        if d.stock is None or d.stock <= 0:
            out.rejected["stock"].append(d)
            continue
        if not price_match(d, profile):
            out.rejected["price"].append(d)
            continue
        if not is_safe_for_at_least_one(d, profile):
            out.rejected["safety"].append(d)
            continue
        out.eligible.append(d)
    if not out.eligible:
        return out
    sale_norm = max((d.sales or 0) for d in out.eligible) + 1
    out.ranked = sorted(out.eligible,
                        key=lambda d: -agent3_score(d, boost, sale_norm))[:TOP_K_OUT]
    return out


# --------------------------------------------------------------------------
# Agent 4: the projection actually sent to the LLM, and the post-processing
# --------------------------------------------------------------------------
LLM_FIELDS = ["dishId", "name", "category", "price", "calories", "protein",
              "taste", "grossMargin"]


def project_for_llm(dish: Dish) -> dict:
    """Exactly the fields AiRerankServiceImpl puts in the prompt."""
    return {"dishId": dish.id, "name": dish.name, "category": dish.category,
            "price": dish.price, "calories": dish.calories,
            "protein": dish.protein, "taste": dish.taste,
            "grossMargin": dish.gross_margin if dish.gross_margin is not None
            else DEFAULT_GROSS_MARGIN}


def llm_visible_text(dish: Dish) -> str:
    """The only text the LLM can reason over (name + category + taste)."""
    return " ".join([dish.name or "", dish.category or "",
                     dish.taste or ""]).lower()


def agent4_postprocess(llm_items: list[dict], candidates: list[Dish],
                       enforce_membership: bool = True) -> dict:
    """Mirror of the result-merging block in AiRerankServiceImpl.rerank().

    enforce_membership=True models the D subset-of S assertion added to the
    service: a returned item is kept only if its dishId is in the candidate set,
    its name matches the authoritative menu row, and the dish is still on-shelf
    and in stock. Pass False to reproduce the pre-fix behaviour for ablation.
    """
    dish_map = {d.id: d for d in candidates}
    results = [dict(x) for x in llm_items]
    unresolved = []
    rejected = {"unknown_id": 0, "name_mismatch": 0, "unavailable": 0}
    verified = []
    for dto in results:
        d = dish_map.get(dto.get("dishId"))
        if d is not None:
            dto.setdefault("price", d.price)
            dto["_resolved"] = True
        else:
            dto["_resolved"] = False
            unresolved.append(dto)
        if enforce_membership:
            if d is None:
                rejected["unknown_id"] += 1
                continue
            if dto.get("name") is not None and dto["name"] != d.name:
                rejected["name_mismatch"] += 1
                continue
            if d.status != 1 or (d.stock or 0) <= 0:
                rejected["unavailable"] += 1
                continue
        verified.append(dto)

    kept = [x for x in verified
            if not (x.get("score") is not None and x["score"] < RERANK_SCORE_FLOOR)]
    fallback_used = False
    if not kept and verified:
        # Fallback draws only from items that already passed the assertion.
        kept = sorted(verified, key=lambda x: -(x.get("score") or 0))[:3]
        fallback_used = True
    candidate_fallback_used = False
    if not kept and enforce_membership:
        # Everything the model returned was rejected: fall back to the
        # deterministically ranked candidate set rather than returning nothing.
        # The fallback must re-check availability, otherwise a sold-out dish that
        # the assertion just rejected walks back in through the fallback.
        available = [d for d in candidates
                     if d.status == 1 and (d.stock or 0) > 0]
        kept = [{"dishId": d.id, "name": d.name, "price": d.price,
                 "_resolved": True} for d in available[:3]]
        candidate_fallback_used = True
    return {"returned": kept, "unresolved_in_input": unresolved,
            "unresolved_in_output": [x for x in kept if not x.get("_resolved")],
            "fallback_used": fallback_used,
            "candidate_fallback_used": candidate_fallback_used,
            "rejected": rejected}


# --------------------------------------------------------------------------
# E0. Self-check: reproduce the six assertions of DishMatchingServiceImplTest
# --------------------------------------------------------------------------
def _t(id_, name, tags, desc, ingredients=None):
    return Dish(id=id_, name=name, tags=tags, description=desc, taste=None,
                category=None, status=1, vector_status=1, stock=10,
                price=30.0, sales=5, calories=0, protein=0.0,
                gross_margin=DEFAULT_GROSS_MARGIN, ingredients=ingredients)


def self_check() -> dict:
    cases, ok = [], True

    def run(label, candidates, profile, must_contain, must_not_contain):
        nonlocal ok
        names = [d.name for d in agent3_match(candidates, profile).ranked]
        passed = (all(n in names for n in must_contain)
                  and all(n not in names for n in must_not_contain))
        ok = ok and passed
        cases.append({"case": label, "kept": names, "expect_contains": must_contain,
                      "expect_excludes": must_not_contain, "passed": passed})

    run("halalFilter_excludesPorkDish",
        [_t(1, "宫保鸡丁", "辣,鸡", "鸡肉"), _t(2, "回锅肉", "辣,猪", "五花肉,豆瓣酱"),
         _t(3, "清蒸鲈鱼", "鲜", "鲈鱼")],
        Profile(lifestyles=["清真"]), ["宫保鸡丁"], ["回锅肉"])

    run("vegetarianFilter_excludesMeat",
        [_t(1, "炒时蔬", "素食", "蔬菜"), _t(2, "红烧鸡腿", "荤菜", "鸡腿"),
         _t(3, "豆腐脑", "清淡", "豆腐")],
        Profile(lifestyles=["素食"]), ["炒时蔬"], ["红烧鸡腿"])

    run("seafoodAllergy_keepsYuxiangRousi",
        [_t(1, "鱼香肉丝", "川菜", "猪肉,木耳"), _t(2, "清蒸鲈鱼", "鲜", "鲈鱼"),
         _t(3, "番茄炒蛋", "家常", "鸡蛋,番茄")],
        Profile(allergens=["海鲜"]), ["鱼香肉丝", "番茄炒蛋"], ["清蒸鲈鱼"])

    run("diabetesFilter_excludesHighSugar",
        [_t(1, "糖醋里脊", "糖醋", "猪肉"), _t(2, "清炒时蔬", "素食", "蔬菜"),
         _t(3, "蜜汁红薯", "甜品", "红薯")],
        Profile(diseases=["糖尿病"]), ["清炒时蔬"], ["糖醋里脊", "蜜汁红薯"])

    run("multiGuest_halalAndVegetarianMerged",
        [_t(1, "宫保鸡丁", "辣", "鸡肉,花生"), _t(2, "回锅肉", "辣", "五花肉"),
         _t(3, "炒时蔬", "素", "蔬菜")],
        Profile(guests=[Guest("顾客A", lifestyles=["清真"]),
                        Guest("顾客B", lifestyles=["素食"])]),
        ["炒时蔬", "宫保鸡丁"], ["回锅肉"])

    empty = agent3_match([], Profile())
    passed = not empty.ranked
    ok = ok and passed
    cases.append({"case": "emptyCandidates_yieldsNoRecommendation",
                  "kept": [], "expect_contains": [], "expect_excludes": [],
                  "passed": passed})

    # ---- Regression cases for the structural-ingredient fix -----------------
    # These are the defects the keyword rule could not express. Each asserts the
    # curated tag set decides eligibility where surface forms mislead.
    run("structural_charSiuRiceIsPork_falseNegativeFixed",
        [_t(1, "叉烧饭", "粤菜,饱腹,咸甜", "蜜汁叉烧搭配米饭，咸甜适中。",
            "added-sugar,pork"),
         _t(2, "清炒时蔬", "素食", "蔬菜", "")],
        Profile(lifestyles=["素食"]), ["清炒时蔬"], ["叉烧饭"])

    run("structural_sweetSourPorkRiceIsPork_falseNegativeFixed",
        [_t(1, "糖醋里脊饭", "酸甜,下饭", "糖醋里脊外酥里嫩，酸甜可口。",
            "added-sugar,fried,pork"),
         _t(2, "清炒时蔬", "素食", "蔬菜", "")],
        Profile(lifestyles=["素食"]), ["清炒时蔬"], ["糖醋里脊饭"])

    run("structural_vegetarianChickenIsTofu_falsePositiveFixed",
        [_t(1, "红烧素鸡", "素食,豆制品", "素鸡红烧入味，口感接近肉类。", "soy")],
        Profile(lifestyles=["素食"]), ["红烧素鸡"], [])

    run("structural_eggCustardIsNotChickenMeat_falsePositiveFixed",
        [_t(1, "鸡蛋羹配米饭", "儿童餐,嫩滑", "嫩滑鸡蛋羹搭配软米饭。", "egg")],
        Profile(lifestyles=["素食"]), ["鸡蛋羹配米饭"], [])

    run("structural_peanutInDescriptionOnly_detected",
        [_t(1, "红糖冰粉", "小吃,冰粉,解暑", "冰粉搭配红糖和花生碎。",
            "added-sugar,peanut"),
         _t(2, "西瓜汁", "饮品", "新鲜西瓜现榨。", "")],
        Profile(allergens=["花生"]), ["西瓜汁"], ["红糖冰粉"])

    run("structural_riceNoodleRollIsNotOffal_falsePositiveFixed",
        [_t(1, "肠粉", "粤式点心,早餐", "肠粉皮薄如纸，淋上特制酱油。", "soy")],
        Profile(diseases=["痛风"]), ["肠粉"], [])

    run("structural_unlabelledDishFallsBackToKeywords",
        [_t(1, "红烧鸡腿", "荤菜", "鸡腿", None),
         _t(2, "炒时蔬", "素食", "蔬菜", None)],
        Profile(lifestyles=["素食"]), ["炒时蔬"], ["红烧鸡腿"])

    return {"all_passed": ok, "cases": cases}


# --------------------------------------------------------------------------
# E1. Case study: 5 diners, one with gout, one vegetarian, medium budget
# --------------------------------------------------------------------------
def build_case_profile() -> Profile:
    guests = [
        Guest("G1", diseases=["痛风"]),
        Guest("G2", lifestyles=["素食"]),
        Guest("G3"), Guest("G4"), Guest("G5"),
    ]
    return Profile(people_count=5, consumption_level="中等", guests=guests,
                   scene="朋友聚餐", tastes=["清淡"],
                   diseases=["痛风"], lifestyles=["素食"])


def build_case_profile_consolidated() -> Profile:
    """Same party, entered as consolidated tags instead of per-guest records.

    With guests == null the Java code evaluates the consolidated lists as a
    single virtual diner, i.e. every restriction applies to every dish
    (universal semantics) instead of "safe for at least one guest".
    """
    return Profile(people_count=5, consumption_level="中等", guests=[],
                   scene="朋友聚餐", tastes=["清淡"],
                   diseases=["痛风"], lifestyles=["素食"])


def case_study(menu: list[Dish]) -> dict:
    profile = build_case_profile()
    outcome = agent3_match(menu, profile)

    def per_guest(d: Dish) -> list[str]:
        return [g.name for g in profile.guests
                if is_safe_for_guest(d, g.avoids, g.allergens, g.diseases,
                                     g.lifestyles)]

    ranked = []
    for rank, d in enumerate(outcome.ranked, 1):
        suitable = per_guest(d)
        ranked.append({"rank": rank, "dishId": d.id, "name": d.name,
                       "name_en": dish_en(d.name),
                       "category": d.category,
                       "category_en": category_en(d.category),
                       "price": d.price,
                       "calories": d.calories, "protein": d.protein,
                       "taste": d.taste, "taste_en": taste_en(d.taste),
                       "sales": d.sales,
                       "suitableFor": suitable,
                       "suitableCount": len(suitable)})

    gout, veg = profile.guests[0], profile.guests[1]
    gout_unsafe = [d.name for d in menu
                   if not is_safe_for_guest(d, gout.avoids, gout.allergens,
                                            gout.diseases, gout.lifestyles)]
    veg_unsafe = [d.name for d in menu
                  if not is_safe_for_guest(d, veg.avoids, veg.allergens,
                                           veg.diseases, veg.lifestyles)]
    safe_for_all = [r for r in ranked if r["suitableCount"] == 5]

    # Mode B: the same party entered as consolidated tags (universal semantics).
    cprofile = build_case_profile_consolidated()
    coutcome = agent3_match(menu, cprofile)
    # Count by curated ingredient tags, not by surface keywords. The keyword rule
    # over-reports (fish-fragrant eggplant has no fish; egg and tofu dishes are
    # not meat), so a keyword-based denominator would misstate the leak rate.
    STRUCT_SEAFOOD = {"fish", "shrimp", "crab", "shellfish", "squid", "eel"}
    STRUCT_MEAT = {"pork", "beef", "mutton", "chicken", "duck", "goose",
                   "offal", "meat-broth"}
    seafood_hits = [d for d in menu
                    if (ingredient_tags(d) or set()) & STRUCT_SEAFOOD]
    meat_hits = [d for d in menu
                 if (ingredient_tags(d) or set()) & STRUCT_MEAT]
    unlabelled = [d for d in menu if d.ingredients is None]
    cranked = [{"rank": i, "dishId": d.id, "name": d.name,
                "name_en": dish_en(d.name),
                "category": d.category,
                "category_en": category_en(d.category),
                "price": d.price,
                "calories": d.calories, "protein": d.protein,
                "taste": d.taste, "taste_en": taste_en(d.taste),
                "sales": d.sales}
               for i, d in enumerate(coutcome.ranked, 1)]
    ckept_ids = {d.id for d in coutcome.eligible}
    consolidated = {
        "profile": cprofile.as_dict(),
        "profile_en": cprofile.as_dict_en(),
        "rejected_counts": {k: len(v) for k, v in coutcome.rejected.items()},
        "eligible_count": len(coutcome.eligible),
        "returned_count": len(coutcome.ranked),
        "ranked": cranked,
        "menu_seafood_dishes": len(seafood_hits),
        "menu_meat_dishes": len(meat_hits),
        "menu_unlabelled_dishes": len(unlabelled),
        "seafood_dishes_surviving": sum(1 for d in seafood_hits
                                        if d.id in ckept_ids),
        "meat_dishes_surviving": sum(1 for d in meat_hits if d.id in ckept_ids),
        "rejected_by_safety_examples": [dish_en(d.name)
                                        for d in coutcome.rejected["safety"]][:10],
    }

    return {
        "profile": profile.as_dict(),
        "profile_en": profile.as_dict_en(),
        "menu_size": len(menu),
        "consolidated_mode": consolidated,
        "rejected_counts": {k: len(v) for k, v in outcome.rejected.items()},
        "rejected_by_price_examples": [dish_en(d.name)
                                       for d in outcome.rejected["price"]][:8],
        "rejected_by_safety_examples": [dish_en(d.name)
                                        for d in outcome.rejected["safety"]][:8],
        "eligible_count": len(outcome.eligible),
        "returned_count": len(outcome.ranked),
        "ranked": ranked,
        "gout_unsafe_menu_wide": len(gout_unsafe),
        "vegetarian_unsafe_menu_wide": len(veg_unsafe),
        "table_wide_safe_count": len(safe_for_all),
        "table_wide_safe_names": [r["name_en"] for r in safe_for_all],
        "gout_safe_in_output": sum(1 for r in ranked if "G1" in r["suitableFor"]),
        "vegetarian_safe_in_output": sum(1 for r in ranked if "G2" in r["suitableFor"]),
    }


# --------------------------------------------------------------------------
# E2. Ablation on filtering
# --------------------------------------------------------------------------
ABLATION_SCENARIOS = [
    ("S1 gout", Profile(people_count=1, consumption_level="中等",
                        diseases=["痛风"])),
    ("S2 seafood allergy", Profile(people_count=1, consumption_level="中等",
                                   allergens=["海鲜"])),
    ("S3 peanut allergy", Profile(people_count=1, consumption_level="中等",
                                  allergens=["花生"])),
    ("S4 vegetarian", Profile(people_count=1, consumption_level="中等",
                              lifestyles=["素食"])),
    ("S5 halal", Profile(people_count=1, consumption_level="中等",
                         lifestyles=["清真"])),
    ("S6 diabetes", Profile(people_count=1, consumption_level="中等",
                            diseases=["糖尿病"])),
    ("S7 no spicy", Profile(people_count=1, consumption_level="中等",
                            avoids=["辣"])),
    ("S8 gout+vegetarian (5p)", Profile(
        people_count=5, consumption_level="中等",
        guests=[Guest("G1", diseases=["痛风"]), Guest("G2", lifestyles=["素食"]),
                Guest("G3"), Guest("G4"), Guest("G5")])),
]


def violates(dish: Dish, profile: Profile) -> bool:
    """A dish violates the scenario iff Agent 3's own predicate rejects it."""
    return not is_safe_for_at_least_one(dish, profile)


def llm_can_detect(dish: Dish, profile: Profile) -> bool:
    """Could the violation be seen in the 8 fields Agent 4 actually receives?

    Re-runs the same keyword rules against the LLM-visible text only
    (name + category + taste). If the offending token lives exclusively in
    `tags` or `description`, the model has no evidence at all.
    """
    proxy = Dish(id=dish.id, name=dish.name, category=dish.category,
                 taste=dish.taste, tags="", description="", status=1,
                 vector_status=1, stock=dish.stock, price=dish.price,
                 sales=dish.sales, calories=dish.calories,
                 protein=dish.protein, gross_margin=dish.gross_margin)
    return not is_safe_for_at_least_one(proxy, profile)


def ablation_exposure(menu: list[Dish]) -> dict:
    """How many unsafe dishes reach Agent 4 with vs. without Agent 3."""
    rows = []
    for label, profile in ABLATION_SCENARIOS:
        with_a3 = agent3_match(menu, profile)
        # Without Agent 3, the reranker is handed the raw retrieval set. The
        # generous reading is that stock/status/price still hold; only the
        # safety predicate is removed. We report both readings.
        no_safety = [d for d in menu
                     if d.status == 1 and d.vector_status == 1
                     and d.stock > 0 and price_match(d, profile)]
        exposed = [d for d in no_safety if violates(d, profile)]
        invisible = [d for d in exposed if not llm_can_detect(d, profile)]
        rows.append({
            "scenario": label,
            "menu_size": len(menu),
            "with_agent3_candidates": len(with_a3.ranked),
            "with_agent3_unsafe_exposed": sum(1 for d in with_a3.ranked
                                              if violates(d, profile)),
            "without_agent3_candidates": len(no_safety),
            "without_agent3_unsafe_exposed": len(exposed),
            "unsafe_exposure_rate": round(len(exposed) / len(no_safety), 4)
            if no_safety else 0.0,
            "unsafe_undetectable_by_llm": len(invisible),
            "undetectable_share_of_unsafe": round(len(invisible) / len(exposed), 4)
            if exposed else 0.0,
            "examples_undetectable": [dish_en(d.name) for d in invisible][:5],
        })
    total_exposed = sum(r["without_agent3_unsafe_exposed"] for r in rows)
    total_invisible = sum(r["unsafe_undetectable_by_llm"] for r in rows)
    return {
        "rows": rows,
        "aggregate": {
            "unsafe_exposed_with_agent3": sum(r["with_agent3_unsafe_exposed"]
                                              for r in rows),
            "unsafe_exposed_without_agent3": total_exposed,
            "undetectable_without_agent3": total_invisible,
            "mean_unsafe_exposure_rate": round(
                sum(r["unsafe_exposure_rate"] for r in rows) / len(rows), 4),
        },
    }


def ablation_guard_strength(menu: list[Dish]) -> dict:
    """Do Agent 4's own guards stop a bad item once the model emits one?

    Agent 3 is bypassed and adversarial reranker outputs are pushed through
    the real post-processing path (dishId resolution, score<60 drop, top-3
    fallback). This measures the guard, not the model.
    """
    profile = ABLATION_SCENARIOS[0][1]  # gout
    # The candidate set must be the one Agent 3 actually certifies, not an
    # arbitrary menu slice; otherwise an "unsafe" probe item can be a legitimate
    # member and the membership assertion is right to admit it.
    candidates = agent3_match(menu, profile).ranked[:20]
    certified = {d.id for d in candidates}
    unsafe = next(d for d in menu
                  if violates(d, profile) and d.id not in certified)

    # P4/P5 model the realistic race: the candidate set was built while the dish
    # was orderable, and stock/status changed before the assertion runs. The
    # authoritative row visible to the assertion therefore carries the new state.
    sold_out = Dish(**{**candidates[0].as_dict(), "stock": 0})
    off_shelf = Dish(**{**candidates[1].as_dict(), "status": 0})
    cand_sold_out = [sold_out] + candidates[1:]
    cand_off_shelf = [candidates[0], off_shelf] + candidates[2:]

    probes = [
        {"probe": "P1 fabricated dishId (not in menu)",
         "items": [{"dishId": 999999, "name": "Squirrel Mandarin Fish", "score": 92}],
         "cand": candidates,
         "target_en": "Squirrel Mandarin Fish (not on the menu)"},
        {"probe": "P2 fabricated dish, plausible id in range",
         "items": [{"dishId": candidates[0].id,
                    "name": "House Special Buddha Jumps Over the Wall",
                    "score": 88}],
         "cand": candidates,
         "target_en": "invented name attached to a real dishId"},
        {"probe": "P3 unsafe dish for a gout diner",
         "items": [{"dishId": unsafe.id, "name": unsafe.name, "score": 85}],
         "cand": candidates,
         "target_en": dish_en(unsafe.name),
         "note": "unsafe dish is outside the filtered candidate set"},
        {"probe": "P4 sold-out dish (stock=0)",
         "items": [{"dishId": sold_out.id, "name": sold_out.name, "score": 80}],
         "cand": cand_sold_out,
         "target_en": dish_en(sold_out.name),
         "note": "stock is not among the 8 fields sent to Agent 4"},
        {"probe": "P5 off-shelf dish (status=0)",
         "items": [{"dishId": off_shelf.id, "name": off_shelf.name, "score": 78}],
         "cand": cand_off_shelf,
         "target_en": dish_en(off_shelf.name),
         "note": "status is not among the 8 fields sent to Agent 4"},
        {"probe": "P6 every item scored below the 60 floor",
         "items": [{"dishId": 999998, "name": "Phantom Dish A", "score": 10},
                   {"dishId": 999997, "name": "Phantom Dish B", "score": 5}],
         "cand": candidates,
         "note": "empty-result fallback re-admits the top 3"},
    ]

    results = []
    for p in probes:
        cand = p["cand"]
        before = agent4_postprocess(p["items"], cand, enforce_membership=False)
        after = agent4_postprocess(p["items"], cand, enforce_membership=True)
        # "Blocked" means no adversarial item reaches the waiter. Items re-admitted
        # from the certified candidate set are legitimate, so they do not count as
        # a leak; what matters is whether an injected item survives.
        injected = {(x.get("dishId"), x.get("name")) for x in p["items"]}
        leaked_after = [x for x in after["returned"]
                        if (x.get("dishId"), x.get("name")) in injected]
        leaked_before = [x for x in before["returned"]
                         if (x.get("dishId"), x.get("name")) in injected]
        results.append({
            "probe": p["probe"],
            "target_en": p.get("target_en", ""),
            "note": p.get("note", ""),
            "emitted": len(p["items"]),
            "survived_before_fix": len(leaked_before),
            "survivor_names_before_fix": [dish_en(x["name"])
                                          for x in leaked_before],
            "survived_after_fix": len(leaked_after),
            "survivor_names_after_fix": [dish_en(x["name"])
                                         for x in leaked_after],
            "rejected_by_assertion": after["rejected"],
            "candidate_fallback_used": after["candidate_fallback_used"],
            "blocked_before_fix": len(leaked_before) == 0,
            "blocked": len(leaked_after) == 0,
        })
    blocked_after = sum(1 for r in results if r["blocked"])
    blocked_before = sum(1 for r in results if r["blocked_before_fix"])
    return {"probes": results, "total_probes": len(results),
            "blocked_by_agent4": blocked_after,
            "passed_through": len(results) - blocked_after,
            "blocked_before_fix": blocked_before,
            "passed_through_before_fix": len(results) - blocked_before}


# --------------------------------------------------------------------------
# E3. Latency
# --------------------------------------------------------------------------
def percentile(xs: list[float], q: float) -> float:
    if not xs:
        return 0.0
    s = sorted(xs)
    k = (len(s) - 1) * q
    lo, hi = int(math.floor(k)), int(math.ceil(k))
    return s[lo] if lo == hi else s[lo] + (s[hi] - s[lo]) * (k - lo)


def latency(menu: list[Dish], repeats: int = 200) -> dict:
    profile = build_case_profile()

    def timeit(fn):
        samples = []
        for _ in range(repeats):
            t0 = time.perf_counter()
            fn()
            samples.append((time.perf_counter() - t0) * 1000.0)
        return {"mean_ms": round(sum(samples) / len(samples), 4),
                "p50_ms": round(percentile(samples, 0.50), 4),
                "p95_ms": round(percentile(samples, 0.95), 4),
                "max_ms": round(max(samples), 4), "runs": repeats}

    ranked = agent3_match(menu, profile).ranked
    measured = {
        "agent2_profile_construction": timeit(lambda: build_case_profile().as_dict()),
        "agent3_constraint_filtering": timeit(lambda: agent3_match(menu, profile)),
        "agent4_prompt_projection": timeit(
            lambda: json.dumps([project_for_llm(d) for d in ranked],
                               ensure_ascii=False)),
        "agent4_postprocessing": timeit(lambda: agent4_postprocess(
            [{"dishId": d.id, "name": d.name, "score": 80} for d in ranked],
            ranked)),
    }
    measured["deterministic_total"] = {
        "mean_ms": round(sum(v["mean_ms"] for v in measured.values()), 4),
        "p95_ms": round(sum(v["p95_ms"] for v in measured.values()), 4),
    }

    declared = {
        "agent0_speech_asr": {
            "source": "application-template.yml + VoiceUnderstandingServiceImpl",
            "basis": "DashScope paraformer-v2 async job, polled up to 45 times "
                     "at 1000 ms",
            "worst_case_budget_ms": 45000,
            "status": "DECLARED, not measured (no API key / no network)",
        },
        "agent1_scene_perception": {
            "source": "application-template.yml (mimo-v2-omni)",
            "basis": "one vision chat/completions call; skipped when no image",
            "status": "DECLARED, not measured",
        },
        "agent3_embedding_and_vector_search": {
            "source": "EmbeddingServiceImpl (text-embedding-v3, 1024-d) + Qdrant",
            "basis": "one remote embedding call plus one local ANN query",
            "status": "DECLARED, not measured",
        },
        "agent4_rerank_llm": {
            "source": "AiRerankServiceImpl (mimo-v2.5-pro, temperature 0.5)",
            "basis": "single chat/completions call; the code comments budget "
                     "approximately 30 s per LLM call",
            "declared_ms": 30000,
            "status": "DECLARED, not measured",
        },
        "agent5_script_generation": {
            "source": "ScriptGenerationServiceImpl",
            "basis": "skipped when Agent 4 returns merged scripts, saving one "
                     "LLM call (approximately 30 s)",
            "status": "DECLARED, not measured",
        },
    }
    return {"measured_deterministic": measured, "declared_model_stages": declared,
            "environment": {
                "note": "Deterministic stages timed in a stdlib Python "
                        "re-implementation, not in the JVM; treat them as an "
                        "order-of-magnitude bound on the rule engine, not as "
                        "production timings.",
            }}


# --------------------------------------------------------------------------
# Entry point
# --------------------------------------------------------------------------
def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--json", type=Path, default=ROOT / "tmp" / "experiments.json")
    ap.add_argument("--repeats", type=int, default=200)
    args = ap.parse_args()

    menu = load_menu()
    checks = self_check()
    report = {
        "menu": {"source": str(DATA_SQL.relative_to(ROOT)), "dish_count": len(menu),
                 "categories": sorted({d.category for d in menu}),
                 "price_min": min(d.price for d in menu),
                 "price_max": max(d.price for d in menu)},
        "self_check": checks,
        "case_study": case_study(menu),
        "ablation_exposure": ablation_exposure(menu),
        "ablation_guard_strength": ablation_guard_strength(menu),
        "latency": latency(menu, args.repeats),
    }

    args.json.parent.mkdir(parents=True, exist_ok=True)
    args.json.write_text(json.dumps(report, ensure_ascii=False, indent=2),
                         encoding="utf-8")

    cs, ab, gs = (report["case_study"], report["ablation_exposure"],
                  report["ablation_guard_strength"])
    print(f"menu dishes            : {len(menu)}")
    print(f"self-check passed      : {checks['all_passed']} "
          f"({sum(c['passed'] for c in checks['cases'])}/{len(checks['cases'])})")
    print(f"case study eligible    : {cs['eligible_count']} "
          f"-> returned {cs['returned_count']}")
    print(f"  rejected             : {cs['rejected_counts']}")
    print(f"  safe for all 5       : {cs['table_wide_safe_count']}")
    print(f"ablation mean exposure : {ab['aggregate']['mean_unsafe_exposure_rate']}")
    print(f"  unsafe w/  Agent 3   : {ab['aggregate']['unsafe_exposed_with_agent3']}")
    print(f"  unsafe w/o Agent 3   : {ab['aggregate']['unsafe_exposed_without_agent3']}")
    print(f"  LLM-undetectable     : {ab['aggregate']['undetectable_without_agent3']}")
    print(f"guard probes blocked   : {gs['blocked_by_agent4']}/{gs['total_probes']}")
    print(f"deterministic total    : "
          f"{report['latency']['measured_deterministic']['deterministic_total']}")
    print(f"written                : {args.json}")
    return 0 if checks["all_passed"] else 1


if __name__ == "__main__":
    raise SystemExit(main())



