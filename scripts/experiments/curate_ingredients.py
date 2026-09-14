"""Emit db/dish_ingredients.sql from a curated dish -> ingredient-tag map.

Rationale: surface-form keyword matching over name/tags/description produces both
false negatives (叉烧饭, 糖醋里脊饭 are pork but contain no meat token) and false
positives (全麦三明治 and 鸡蛋羹配米饭 contain 鸡 only because of 鸡蛋; 红烧素鸡 is
tofu; 肠粉 contains 肠). Eligibility must be a set-membership test over a curated
field, not a substring test over prose.

Tags are ASCII enum identifiers, not display text: they are machine-facing and are
never shown to a guest. The generated SQL is the single source of truth consumed by
both the Java rule engine and the offline harness.

Curation is deliberately conservative: where a dish's composition is ambiguous (mixed
set meals, 麻辣香锅), the tag set is widened. Over-tagging removes an edible dish;
under-tagging serves an unsafe one. Only the second error is a safety failure.
"""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "food-recommend-backend/src/main/resources/db/dish_ingredients.sql"

# Canonical tag vocabulary.
MEAT = {"pork", "beef", "mutton", "chicken", "duck", "goose", "offal", "meat-broth"}
SEAFOOD = {"fish", "shrimp", "crab", "shellfish", "squid", "eel"}
ALLERGEN = {"peanut", "treenut", "egg", "dairy", "gluten", "soy", "sesame", "coconut"}
ATTRIBUTE = {"chili", "added-sugar", "fried", "cured", "seaweed"}
VOCAB = MEAT | SEAFOOD | ALLERGEN | ATTRIBUTE

# dish name -> ingredient tags. Grounded in the seed description of each dish.
INGREDIENTS = {
    # 减脂餐
    "鸡胸肉沙拉": ["chicken"],
    "虾仁蔬菜饭": ["shrimp"],
    "藜麦鸡肉碗": ["chicken"],
    "三文鱼牛油果沙拉": ["fish"],
    "西兰花鸡胸肉": ["chicken"],
    "紫薯鸡胸肉餐": ["chicken"],
    "泰式柠檬虾沙拉": ["shrimp", "chili"],
    "豆腐鸡胸肉饼": ["chicken", "soy"],
    "金枪鱼蔬菜卷": ["fish", "gluten"],
    "蒸鳕鱼配芦笋": ["fish"],
    # 高蛋白餐
    "牛肉藜麦饭": ["beef"],
    "双蛋白质餐": ["chicken", "egg"],
    "牛排饭": ["beef"],
    "黑椒鸡腿饭": ["chicken"],
    "蒜香虾仁意面": ["shrimp", "gluten"],
    "照烧三文鱼饭": ["fish", "added-sugar"],
    "牛肉丸意面": ["beef", "gluten"],
    "烤鸡胸配红薯": ["chicken"],
    "铁板牛肉饭": ["beef"],
    "滑蛋牛肉饭": ["beef", "egg"],
    "金枪鱼牛油果碗": ["fish"],
    # 家常菜
    "番茄炒蛋": ["egg"],
    "宫保鸡丁": ["chicken", "peanut", "chili"],
    "红烧排骨": ["pork"],
    "鱼香肉丝": ["pork", "chili"],  # 鱼香 is a seasoning style; contains no fish
    "地三鲜": ["fried"],
    "回锅肉": ["pork", "chili"],
    "红烧茄子": [],
    "蒜蓉西兰花": [],
    "红烧鸡块": ["chicken"],
    "醋溜白菜": [],
    "土豆炖牛肉": ["beef"],
    # 川湘菜
    "水煮鱼": ["fish", "chili"],
    "辣子鸡": ["chicken", "chili", "fried"],
    "酸菜鱼": ["fish", "chili"],
    "剁椒鱼头": ["fish", "chili"],
    "毛血旺": ["duck", "offal", "pork", "chili"],
    "鱼香茄子": ["chili"],  # no fish
    "口水鸡": ["chicken", "chili"],
    "干锅花菜": ["chili"],
    "农家小炒肉": ["pork", "chili"],
    # 粤菜
    "白切鸡": ["chicken"],
    "虾饺皇": ["shrimp", "gluten"],
    "叉烧饭": ["pork", "added-sugar"],  # 叉烧 is pork; no meat token in any text field
    "干炒牛河": ["beef"],
    "豉汁蒸排骨": ["pork", "soy"],
    "肠粉": ["soy"],  # rice noodle roll; 肠 here is a shape, not offal
    "白灼菜心": [],
    "烧鹅饭": ["goose"],
    "煲仔饭": ["pork", "cured"],  # 腊味 cured sausage
    # 面食
    "番茄鸡蛋面": ["egg", "gluten"],
    "兰州拉面": ["beef", "meat-broth", "gluten"],
    "重庆小面": ["pork", "chili", "gluten"],
    "炸酱面": ["pork", "gluten", "soy"],
    "担担面": ["pork", "sesame", "peanut", "chili", "gluten"],
    "牛肉板面": ["beef", "gluten"],
    "葱油拌面": ["gluten"],
    "酸辣粉": ["chili", "meat-broth"],
    "岐山臊子面": ["pork", "chili", "gluten"],
    "三鲜炒面": ["shrimp", "pork", "gluten"],  # 火腿 ham
    # 米饭套餐
    "黄焖鸡米饭": ["chicken"],
    "黑椒牛柳饭": ["beef"],
    "咖喱鸡肉饭": ["chicken"],
    "卤肉饭": ["pork"],
    "红烧牛腩饭": ["beef", "meat-broth"],
    "照烧鸡腿饭": ["chicken", "added-sugar"],
    "糖醋里脊饭": ["pork", "added-sugar", "fried"],  # 里脊 is a pork cut
    "香菇滑鸡饭": ["chicken"],
    "回锅肉盖饭": ["pork", "chili"],
    "蒲烧鳗鱼饭": ["eel", "fish", "added-sugar"],
    # 多人套餐 (composition varies; tag set deliberately widened)
    "麻辣香锅双人套餐": ["pork", "chicken", "shrimp", "chili"],
    "四人家庭套餐": ["pork", "beef", "chicken", "meat-broth"],
    "商务双人套餐": ["pork", "beef", "chicken", "meat-broth"],
    "朋友聚餐六人套": ["pork", "beef", "chicken", "meat-broth"],
    "情侣浪漫双人餐": ["pork", "beef", "chicken", "dairy", "meat-broth"],
    "三口之家套餐": ["pork", "beef", "chicken", "meat-broth"],
    "周末朋友小聚套餐": ["pork", "beef", "chicken", "meat-broth"],
    "商务宴请八人套餐": ["pork", "beef", "chicken", "fish", "shrimp", "meat-broth"],
    # 儿童餐
    "迷你汉堡套餐": ["beef", "gluten", "fried"],
    "卡通造型饭团": ["chicken"],
    "儿童营养面": ["pork", "gluten"],
    "鸡蛋羹配米饭": ["egg"],  # 鸡蛋 is egg, not chicken meat
    "鱼肉蔬菜粥": ["fish", "meat-broth"],
    # 素食餐
    "清炒时蔬": [],
    "素食拼盘": [],
    "麻婆豆腐": ["soy", "chili"],
    "干煸四季豆": ["chili"],
    "素炒合菜": [],
    "菌菇豆腐煲": ["soy"],
    "红烧素鸡": ["soy"],  # 素鸡 is a tofu product despite the 鸡 in the name
    "清炒山药木耳": [],
    # 早餐
    "低脂鸡蛋三明治": ["egg", "gluten"],
    "皮蛋瘦肉粥": ["pork", "egg"],
    "豆浆油条套餐": ["soy", "gluten", "fried"],
    "全麦三明治": ["egg", "gluten"],  # egg only; lacto-ovo vegetarian safe
    "杂粮煎饼": ["egg", "gluten"],
    "红枣小米粥": [],
    "茶叶蛋+花卷": ["egg", "gluten"],
    "酸奶燕麦杯": ["dairy", "gluten"],
    "猪肉大葱包子": ["pork", "gluten"],
    # 夜宵
    "烧烤拼盘": ["pork", "beef", "chicken", "mutton", "chili"],
    "小龙虾": ["shellfish", "chili"],
    "砂锅粥": ["meat-broth"],
    "烤鸡翅": ["chicken", "added-sugar"],
    "铁板鱿鱼": ["squid"],
    "锡纸花甲粉": ["shellfish"],
    "红糖糍粑": ["added-sugar", "fried"],
    # 饮品
    "鲜榨橙汁": [],
    "蛋白奶昔": ["dairy"],
    "柠檬薄荷水": [],
    "珍珠奶茶": ["dairy", "added-sugar"],
    "冰美式": [],
    "西瓜汁": [],
    "蜂蜜柚子茶": ["added-sugar"],
    # 甜品
    "酸奶水果碗": ["dairy"],
    "红豆双皮奶": ["dairy", "added-sugar"],
    "抹茶蛋糕": ["gluten", "dairy", "egg", "added-sugar"],
    "杨枝甘露": ["dairy", "added-sugar"],
    "巧克力熔岩蛋糕": ["gluten", "dairy", "egg", "added-sugar"],
    "杏仁豆腐": ["treenut", "dairy", "added-sugar"],
    "芒果糯米饭": ["coconut", "added-sugar"],
    # 日韩料理
    "日式拉面": ["pork", "egg", "gluten", "meat-broth"],
    "韩式拌饭": ["beef", "egg", "chili"],
    "寿司拼盘": ["fish", "shrimp", "added-sugar"],
    "天妇罗定食": ["shrimp", "gluten", "fried", "soy"],
    "石锅拌饭": ["beef", "egg", "chili"],
    "韩式炸鸡": ["chicken", "fried", "added-sugar", "chili"],
    "味噌拉面": ["pork", "gluten", "meat-broth", "soy"],
    "韩式部队锅": ["pork", "gluten", "chili"],
    # 凉菜
    "拍黄瓜": [],
    "凉拌木耳": [],
    "红油耳片": ["pork", "offal", "chili"],  # 猪耳 pig ear
    "皮蛋豆腐": ["egg", "soy"],
    "凉拌三丝": ["seaweed"],
    # 汤品
    "紫菜蛋花汤": ["egg", "seaweed"],
    "冬瓜排骨汤": ["pork", "meat-broth"],
    "番茄牛腩汤": ["beef", "meat-broth"],
    "酸辣汤": ["chili", "meat-broth", "egg"],
    "玉米排骨汤": ["pork", "meat-broth"],
    "菌菇鸡汤": ["chicken", "meat-broth"],
    # 海鲜
    "清蒸鲈鱼": ["fish"],
    "蒜蓉粉丝蒸扇贝": ["shellfish"],
    "椒盐皮皮虾": ["shrimp"],
    "葱姜炒蟹": ["crab"],
    "红烧带鱼": ["fish"],
    "白灼虾": ["shrimp"],
    "酸辣鱿鱼须": ["squid", "chili"],
    # 小吃
    "炸薯条": ["fried"],
    "鸡米花": ["chicken", "fried"],
    "春卷": ["pork", "gluten", "fried"],
    "红糖冰粉": ["peanut", "added-sugar"],  # 花生碎 appears only in the description
    "蛋挞": ["egg", "dairy", "gluten", "added-sugar"],
}


def main() -> int:
    import sys
    sys.path.insert(0, str(Path(__file__).resolve().parent))
    from agent3_experiments import load_menu

    menu = load_menu()
    names = [d.name for d in menu]
    missing = [n for n in names if n not in INGREDIENTS]
    extra = [n for n in INGREDIENTS if n not in names]
    if missing or extra:
        print("missing curation: %d" % len(missing))
        print("unknown dish names: %d" % len(extra))
        (ROOT / "tmp" / "_curation_gap.txt").write_text(
            "MISSING\n" + "\n".join(missing) + "\n\nEXTRA\n" + "\n".join(extra),
            encoding="utf-8")
        return 1
    bad = sorted({t for tags in INGREDIENTS.values() for t in tags} - VOCAB)
    if bad:
        print("tags outside vocabulary: %s" % bad)
        return 1

    lines = [
        "-- Curated per-dish ingredient tags (Agent 3 structural eligibility data).",
        "-- Generated by scripts/experiments/curate_ingredients.py -- do not hand-edit.",
        "-- Eligibility is a set-membership test over these tags. Dishes whose tag set",
        "-- is unknown (NULL) fall back to the legacy keyword rule.",
        "USE food_recommend;",
        "",
        "ALTER TABLE dish ADD COLUMN IF NOT EXISTS ingredients VARCHAR(255)",
        "    COMMENT '结构化配料标签，逗号分隔；NULL 表示未标注，回退关键词规则';",
        "",
    ]
    for d in menu:
        tags = ",".join(sorted(INGREDIENTS[d.name]))
        safe = d.name.replace("'", "''")
        lines.append("UPDATE dish SET ingredients = '%s' WHERE name = '%s';" % (tags, safe))
    OUT.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("wrote %s (%d dishes)" % (OUT, len(menu)))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
