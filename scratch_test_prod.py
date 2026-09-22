import urllib.request
import json
import ssl

ctx = ssl.create_default_context()
ctx.check_hostname = False
ctx.verify_mode = ssl.CERT_NONE

queries = [
    "客人点了多少份猪肉多少份牛肉",
    "最火爆的菜是",
    "没有被点最多的菜吗",
    "狗肉多少人吃了"
]

url = "https://food.hynu.site/api/owner/copilot/chat"

for q in queries:
    payload = json.dumps({"storeId": 1, "message": q}).encode("utf-8")
    req = urllib.request.Request(url, data=payload, headers={"Content-Type": "application/json", "User-Agent": "SmokeTest/1.0"})
    try:
        with urllib.request.urlopen(req, context=ctx, timeout=15) as resp:
            data = json.loads(resp.read().decode("utf-8"))
            print("========================================")
            print("QUERY:", q)
            print("NARRATIVE:")
            print(data.get("narrative"))
            print("WIDGETS:", len(data.get("generativeWidgets", [])))
            for w in data.get("generativeWidgets", []):
                print("  Widget:", w.get("type"), "-", w.get("title"))
            print("STEPS:")
            for s in data.get("thoughtSteps", []):
                print(f"  [{s.get('step')}] {s.get('title')}: {s.get('description')}")
            print()
    except Exception as e:
        print(f"ERROR for {q}: {e}")
