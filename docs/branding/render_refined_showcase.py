import os
import subprocess

EDGE_PATH = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"
OUTPUT_DIR = r"c:\Users\lenovo\Desktop\zncp\docs\branding"
ROOT_DIR = r"c:\Users\lenovo\Desktop\zncp"

logos = [
    ("logo_grounded_1.svg", "logo_grounded_1.png", "1_元气笑盘小智"),
    ("logo_grounded_2.svg", "logo_grounded_2.png", "2_烟火大碗热勾"),
    ("logo_grounded_3.svg", "logo_grounded_3.png", "3_掌勺小厨神"),
    ("logo_grounded_4.svg", "logo_grounded_4.png", "4_筷动美味笑勾"),
    ("logo_grounded_5.svg", "logo_grounded_5.png", "5_竹笼热包笑开颜")
]

for svg_name, png_name, title in logos:
    svg_path = os.path.join(OUTPUT_DIR, svg_name).replace('\\', '/')
    png_path = os.path.join(OUTPUT_DIR, png_name)
    html_temp = os.path.join(OUTPUT_DIR, f"temp_{png_name}.html")
    
    with open(html_temp, "w", encoding="utf-8") as f:
        f.write(f'''<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8">
<style>
  body {{ margin: 0; padding: 0; background: #FAF5EC; display: flex; justify-content: center; align-items: center; min-height: 100vh; }}
  img {{ width: 800px; height: 800px; border-radius: 0; }}
</style>
</head>
<body>
  <img src="file:///{svg_path}" />
</body>
</html>''')
    
    cmd = [
        EDGE_PATH,
        "--headless=new",
        "--disable-gpu",
        "--window-size=800,800",
        f"--screenshot={png_path}",
        f"file:///{html_temp.replace(os.sep, '/')}"
    ]
    subprocess.run(cmd, check=True)
    
    root_png = os.path.join(ROOT_DIR, f"智味AI_接地气_{title}.png")
    import shutil
    shutil.copy(png_path, root_png)
    print(f"Rendered and copied: {title}")

# 接下来生成 5 合 1 接地气展示画板
html_showcase = '''<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<title>智味 AI - 5款超接地气亲民品牌Logo提案</title>
<style>
  * { box-sizing: border-box; margin: 0; padding: 0; }
  body {
    font-family: -apple-system, BlinkMacSystemFont, "PingFang SC", "Microsoft YaHei", sans-serif;
    background: #F4EFE6;
    color: #2D251E;
    padding: 40px;
    display: flex;
    justify-content: center;
  }
  .container {
    width: 1560px;
    background: #FCFAF6;
    border-radius: 36px;
    padding: 50px 60px;
    box-shadow: 0 20px 60px rgba(78, 58, 42, 0.12);
    border: 1px solid #EDE3D5;
  }
  .header {
    border-bottom: 2px solid #EAE0D2;
    padding-bottom: 26px;
    margin-bottom: 36px;
    display: flex;
    justify-content: space-between;
    align-items: flex-end;
  }
  .header-left h1 {
    font-size: 36px;
    font-weight: 900;
    color: #163E32;
    letter-spacing: 2px;
    margin-bottom: 8px;
  }
  .header-left p {
    font-size: 16px;
    color: #7D6B5A;
    letter-spacing: 1px;
  }
  .badge {
    background: #FF7520;
    color: #FFFFFF;
    padding: 8px 20px;
    border-radius: 20px;
    font-size: 14px;
    font-weight: 800;
  }
  .cards-grid {
    display: grid;
    grid-template-columns: repeat(5, 1fr);
    gap: 22px;
    margin-bottom: 40px;
  }
  .card {
    background: #FFFFFF;
    border-radius: 24px;
    padding: 20px;
    border: 1px solid #EDE2D4;
    text-align: center;
    box-shadow: 0 6px 18px rgba(0,0,0,0.04);
  }
  .card.featured {
    border: 2px solid #FF7520;
    box-shadow: 0 10px 26px rgba(255, 117, 32, 0.15);
  }
  .card-tag {
    display: inline-block;
    font-size: 12px;
    font-weight: 800;
    padding: 4px 10px;
    border-radius: 10px;
    margin-bottom: 12px;
  }
  .tag-1 { background: #FF7520; color: #FFFFFF; }
  .tag-2 { background: #163E32; color: #FFFFFF; }
  .tag-3 { background: #FAF0E4; color: #9E5B1D; }
  .tag-4 { background: #E8EFEA; color: #163E32; }
  .tag-5 { background: #F5EAE0; color: #7A5B44; }
  
  .card-img {
    width: 230px;
    height: 230px;
    margin: 0 auto 16px;
    border-radius: 18px;
    background: #FAF6EF;
    border: 1px solid #EFE5D8;
    box-shadow: 0 4px 12px rgba(0,0,0,0.03);
  }
  .card-title {
    font-size: 18px;
    font-weight: 900;
    color: #163E32;
    margin-bottom: 8px;
  }
  .card-desc {
    font-size: 13px;
    color: #7D6B5A;
    line-height: 1.6;
    text-align: left;
    background: #FAF6EF;
    padding: 12px 14px;
    border-radius: 12px;
    border: 1px solid #EFE8DE;
  }
  .footer-banner {
    background: linear-gradient(135deg, #FFFDF9 0%, #FAF2E6 100%);
    border-radius: 20px;
    border: 2px dashed #E5D5C2;
    padding: 24px 30px;
    display: flex;
    justify-content: space-between;
    align-items: center;
  }
  .footer-banner h4 {
    font-size: 18px;
    color: #163E32;
    margin-bottom: 6px;
  }
  .footer-banner p {
    font-size: 14px;
    color: #7D6B5A;
  }
</style>
</head>
<body>

<div class="container">
  <div class="header">
    <div class="header-left">
      <h1>“智味” AI 餐饮点菜系统 · 5款接地气亲民 Logo 提案</h1>
      <p>融入【微笑轮廓】【精致餐盘/陶碗/竹笼】【点菜勾选】【智能节点】· 拒绝冰冷生硬，拥抱市井烟火与人情味</p>
    </div>
    <div class="badge">5 DESIGNS READY</div>
  </div>

  <div class="cards-grid">
    <!-- 图 1 -->
    <div class="card featured">
      <span class="card-tag tag-1">推荐 1 · 萌趣拟人</span>
      <img src="file:///c:/Users/lenovo/Desktop/zncp/docs/branding/logo_grounded_1.png" class="card-img" alt="方案1" />
      <div class="card-title">① 元气笑盘 · 眨眼小智</div>
      <div class="card-desc">
        <strong>【设计亮点】</strong><br>
        餐盘化身萌萌笑脸，左眼弯弯笑，右眼调皮眨眼，腮红元气满满；嘴巴是一抹灿烂的暖橙对勾（✓），头顶一株可爱的 AI 智慧萌芽！亲和力顶级。
      </div>
    </div>

    <!-- 图 2 -->
    <div class="card">
      <span class="card-tag tag-2">推荐 2 · 烟火日常</span>
      <img src="file:///c:/Users/lenovo/Desktop/zncp/docs/branding/logo_grounded_2.png" class="card-img" alt="方案2" />
      <div class="card-title">② 烟火大碗 · 热腾腾勾</div>
      <div class="card-desc">
        <strong>【设计亮点】</strong><br>
        极接地气的经典墨绿陶碗，碗腹带着敦厚笑意；碗口蒸腾而出的暖橙热气巧妙形成顺畅的“点菜对勾”与智能核心大节点，传递热气腾腾的刚出锅美味！
      </div>
    </div>

    <!-- 图 3 -->
    <div class="card">
      <span class="card-tag tag-3">推荐 3 · 贴心主厨</span>
      <img src="file:///c:/Users/lenovo/Desktop/zncp/docs/branding/logo_grounded_3.png" class="card-img" alt="方案3" />
      <div class="card-title">③ 掌勺小厨神 · 戴白帽</div>
      <div class="card-desc">
        <strong>【设计亮点】</strong><br>
        餐盘化身为戴着蓬松白厨师帽的“AI 小当家”，帽顶伸出智能天线，盘底系着墨绿围巾，盘心是一记标志性的大笑脸与点菜勾选，既专业又可爱。
      </div>
    </div>

    <!-- 图 4 -->
    <div class="card">
      <span class="card-tag tag-4">推荐 4 · 筷动美味</span>
      <img src="file:///c:/Users/lenovo/Desktop/zncp/docs/branding/logo_grounded_4.png" class="card-img" alt="方案4" />
      <div class="card-title">④ 筷动美味 · 夹起笑勾</div>
      <div class="card-desc">
        <strong>【设计亮点】</strong><br>
        中餐最地道的“一双木筷”，夹起盘中金黄诱人的美味笑勾，顶端连接智能小丸子节点，充满“马上动筷子”的临场食欲感与趣味性。
      </div>
    </div>

    <!-- 图 5 -->
    <div class="card">
      <span class="card-tag tag-5">推荐 5 · 市井包点</span>
      <img src="file:///c:/Users/lenovo/Desktop/zncp/docs/branding/logo_grounded_5.png" class="card-img" alt="方案5" />
      <div class="card-title">⑤ 竹笼热包 · 满嘴笑开花</div>
      <div class="card-desc">
        <strong>【设计亮点】</strong><br>
        竹制小蒸笼托着白白胖胖的笑脸包子，包子褶痕化身3颗智能节点，包口开怀大笑并挑出点菜勾选，极富烟火气，让人看一眼就倍感温暖亲切。
      </div>
    </div>
  </div>

  <div class="footer-banner">
    <div>
      <h4>🎨 标准色彩贯穿始终</h4>
      <p>5 款方案均严格遵循<strong>【暖橙】</strong>激发食欲、<strong>【奶油白】</strong>温润净洁、<strong>【墨绿】</strong>天然健康、<strong>【浅咖】</strong>人文质朴的色彩基因。</p>
    </div>
    <div style="font-weight:800; color:#163E32; font-size:15px;">
      可按需自如应用在 小程序头像 / 桌面扫码立牌 / 实体餐具 / 店员围裙工牌
    </div>
  </div>
</div>

</body>
</html>'''

with open(os.path.join(OUTPUT_DIR, "showcase_5_grounded.html"), "w", encoding="utf-8") as f:
    f.write(html_showcase)

# render showcase png
cmd = [
    EDGE_PATH,
    "--headless=new",
    "--disable-gpu",
    "--window-size=1640,960",
    f"--screenshot={os.path.join(OUTPUT_DIR, '智味AI_5款接地气Logo全景提案.png')}",
    f"file:///{os.path.join(OUTPUT_DIR, 'showcase_5_grounded.html').replace(os.sep, '/')}"
]
subprocess.run(cmd, check=True)

# copy showcase to root
import shutil
shutil.copy(os.path.join(OUTPUT_DIR, "智味AI_5款接地气Logo全景提案.png"), os.path.join(ROOT_DIR, "智味AI_5款接地气Logo全景提案.png"))
shutil.copy(os.path.join(OUTPUT_DIR, "showcase_5_grounded.html"), os.path.join(ROOT_DIR, "智味AI_5款接地气Logo全景提案.html"))

print("All 5 grounded logos and showcase poster completed successfully!")