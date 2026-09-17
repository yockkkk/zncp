import os
import subprocess

OUTPUT_DIR = r"c:\Users\lenovo\Desktop\zncp\docs\branding"
EDGE_PATH = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"

html_board = '''<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<title>智味 AI 餐饮点菜系统 - 品牌视觉升级设计全案</title>
<style>
  * { box-sizing: border-box; margin: 0; padding: 0; }
  body {
    font-family: -apple-system, BlinkMacSystemFont, "PingFang SC", "Microsoft YaHei", "Segoe UI", sans-serif;
    background: #F4EFE6;
    color: #2D251E;
    padding: 40px;
    display: flex;
    justify-content: center;
  }
  .board-container {
    width: 1400px;
    background: #FCFAF6;
    border-radius: 36px;
    padding: 50px 60px;
    box-shadow: 0 20px 60px rgba(78, 58, 42, 0.12);
    border: 1px solid #EDE3D5;
  }
  
  /* 头部标题区 */
  .header {
    border-bottom: 2px solid #EAE0D2;
    padding-bottom: 30px;
    margin-bottom: 40px;
    display: flex;
    justify-content: space-between;
    align-items: flex-end;
  }
  .header-left h1 {
    font-size: 38px;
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
  .badge-tag {
    background: #FF7520;
    color: #FFFFFF;
    padding: 8px 18px;
    border-radius: 20px;
    font-size: 14px;
    font-weight: 700;
    letter-spacing: 1px;
    box-shadow: 0 4px 12px rgba(255, 117, 32, 0.3);
  }

  /* 核心对比区：新旧对比 */
  .section-title {
    font-size: 22px;
    font-weight: 800;
    color: #163E32;
    margin-bottom: 20px;
    display: flex;
    align-items: center;
    gap: 12px;
  }
  .section-title::before {
    content: "";
    display: inline-block;
    width: 6px;
    height: 22px;
    background: #FF7520;
    border-radius: 3px;
  }

  .compare-row {
    display: grid;
    grid-template-columns: 1fr 1.6fr;
    gap: 30px;
    margin-bottom: 50px;
  }
  .card-old {
    background: #F2F4F7;
    border-radius: 24px;
    padding: 24px;
    border: 1px solid #DCE2EA;
    display: flex;
    flex-direction: column;
    align-items: center;
  }
  .card-old h4 {
    color: #556987;
    font-size: 16px;
    margin-bottom: 16px;
  }
  .old-logo-img {
    width: 160px;
    height: 160px;
    object-fit: contain;
    border-radius: 16px;
    background: #FFFFFF;
    padding: 10px;
    box-shadow: 0 4px 12px rgba(0,0,0,0.06);
    margin-bottom: 16px;
  }
  .old-analysis {
    font-size: 13px;
    color: #6C7A8E;
    line-height: 1.6;
    text-align: left;
    width: 100%;
    background: #FFFFFF;
    padding: 12px 16px;
    border-radius: 12px;
  }

  .card-new {
    background: linear-gradient(135deg, #FFFDF9 0%, #FAF4EB 100%);
    border-radius: 24px;
    padding: 24px 30px;
    border: 2px solid #FFD9BC;
    box-shadow: 0 10px 30px rgba(255, 117, 32, 0.08);
    display: flex;
    flex-direction: column;
  }
  .card-new h4 {
    color: #163E32;
    font-size: 18px;
    font-weight: 800;
    margin-bottom: 16px;
    display: flex;
    justify-content: space-between;
    align-items: center;
  }
  .new-brand-hero {
    display: flex;
    align-items: center;
    gap: 28px;
    background: #FFFFFF;
    padding: 20px;
    border-radius: 20px;
    border: 1px solid #F0E6D8;
    margin-bottom: 18px;
  }
  .new-brand-hero img {
    width: 170px;
    height: 170px;
    border-radius: 18px;
  }
  .hero-text h3 {
    font-size: 26px;
    color: #163E32;
    margin-bottom: 6px;
  }
  .hero-text p {
    font-size: 14px;
    color: #7D6B5A;
    line-height: 1.6;
  }
  .hero-pill-group {
    display: flex;
    gap: 8px;
    margin-top: 10px;
  }
  .hero-pill {
    font-size: 11px;
    font-weight: 700;
    padding: 4px 10px;
    border-radius: 12px;
    background: #F4EFE6;
    color: #163E32;
  }

  /* 4大元素超级符号拆解 */
  .elements-grid {
    display: grid;
    grid-template-columns: repeat(4, 1fr);
    gap: 20px;
    margin-bottom: 50px;
  }
  .element-card {
    background: #FFFFFF;
    border-radius: 20px;
    padding: 22px;
    border: 1px solid #EFE5D8;
    text-align: center;
    box-shadow: 0 4px 16px rgba(0,0,0,0.03);
    transition: transform 0.2s;
  }
  .element-icon-box {
    width: 58px;
    height: 58px;
    margin: 0 auto 14px;
    border-radius: 16px;
    display: flex;
    align-items: center;
    justify-content: center;
    font-size: 24px;
  }
  .icon-smile { background: #FFF0E6; color: #FF7520; }
  .icon-plate { background: #E8EFEA; color: #163E32; }
  .icon-check { background: #FFF4DC; color: #E08518; }
  .icon-node { background: #F1ECE6; color: #7D6B5A; }
  .element-card h5 {
    font-size: 17px;
    font-weight: 800;
    color: #163E32;
    margin-bottom: 8px;
  }
  .element-card p {
    font-size: 13px;
    color: #7D6B5A;
    line-height: 1.5;
  }

  /* 色彩系统 */
  .color-palette-grid {
    display: grid;
    grid-template-columns: repeat(4, 1fr);
    gap: 20px;
    margin-bottom: 50px;
  }
  .color-swatch-card {
    border-radius: 20px;
    overflow: hidden;
    background: #FFFFFF;
    border: 1px solid #EDE2D4;
    box-shadow: 0 4px 14px rgba(0,0,0,0.03);
  }
  .swatch-color {
    height: 90px;
    display: flex;
    align-items: flex-end;
    padding: 12px 16px;
    color: #FFFFFF;
    font-weight: 800;
    font-size: 16px;
    letter-spacing: 0.5px;
  }
  .swatch-info {
    padding: 16px;
  }
  .swatch-info h6 {
    font-size: 15px;
    font-weight: 800;
    color: #163E32;
    margin-bottom: 4px;
  }
  .swatch-info .swatch-role {
    font-size: 12px;
    color: #FF7520;
    font-weight: 700;
    margin-bottom: 10px;
  }
  .swatch-codes {
    font-size: 11px;
    color: #8C7866;
    line-height: 1.6;
    font-family: monospace;
    background: #FAF6EF;
    padding: 8px 10px;
    border-radius: 8px;
  }

  /* 方案矩阵对比 */
  .schemes-grid {
    display: grid;
    grid-template-columns: repeat(3, 1fr);
    gap: 24px;
    margin-bottom: 50px;
  }
  .scheme-card {
    background: #FFFFFF;
    border-radius: 24px;
    padding: 24px;
    border: 1px solid #EDE2D4;
    text-align: center;
  }
  .scheme-card.highlight {
    border: 2px solid #FF7520;
    box-shadow: 0 10px 30px rgba(255, 117, 32, 0.12);
  }
  .scheme-tag {
    display: inline-block;
    font-size: 12px;
    font-weight: 800;
    padding: 4px 12px;
    border-radius: 12px;
    margin-bottom: 14px;
  }
  .tag-rec { background: #FF7520; color: #FFFFFF; }
  .tag-sub { background: #EFEAE1; color: #163E32; }
  .scheme-img {
    width: 220px;
    height: 220px;
    margin: 0 auto 16px;
    border-radius: 20px;
    box-shadow: 0 4px 16px rgba(0,0,0,0.06);
    background: #FDFCFA;
  }
  .scheme-title {
    font-size: 18px;
    font-weight: 800;
    color: #163E32;
    margin-bottom: 6px;
  }
  .scheme-desc {
    font-size: 13px;
    color: #7D6B5A;
    line-height: 1.5;
  }

  /* 真实应用场景 Mockups */
  .mockups-grid {
    display: grid;
    grid-template-columns: 1fr 1fr;
    gap: 30px;
  }
  .mockup-item {
    background: #FFFFFF;
    border-radius: 24px;
    padding: 28px;
    border: 1px solid #EDE2D4;
  }
  .mockup-header {
    font-size: 17px;
    font-weight: 800;
    color: #163E32;
    margin-bottom: 16px;
    display: flex;
    align-items: center;
    gap: 8px;
  }

  /* 桌贴立牌模拟 */
  .table-standee {
    width: 100%;
    background: linear-gradient(145deg, #FFFDF9 0%, #F5ECE0 100%);
    border-radius: 20px;
    border: 3px solid #EDE0CF;
    padding: 26px;
    text-align: center;
    box-shadow: 0 8px 24px rgba(78, 58, 42, 0.08);
  }
  .standee-header {
    display: flex;
    align-items: center;
    justify-content: center;
    gap: 12px;
    margin-bottom: 16px;
  }
  .standee-header img {
    width: 44px;
    height: 44px;
    border-radius: 10px;
  }
  .standee-header .title {
    font-size: 22px;
    font-weight: 900;
    color: #163E32;
    letter-spacing: 2px;
  }
  .table-number-box {
    background: #163E32;
    color: #FFFFFF;
    display: inline-block;
    padding: 6px 22px;
    border-radius: 12px;
    font-size: 20px;
    font-weight: 800;
    letter-spacing: 2px;
    margin-bottom: 14px;
  }
  .qr-code-box {
    width: 130px;
    height: 130px;
    margin: 0 auto 14px;
    background: #FFFFFF;
    border-radius: 16px;
    border: 2px solid #FF7520;
    display: flex;
    align-items: center;
    justify-content: center;
    font-size: 12px;
    color: #FF7520;
    font-weight: 700;
    box-shadow: 0 4px 16px rgba(255, 117, 32, 0.15);
  }
  .standee-tip {
    font-size: 14px;
    color: #7D6B5A;
    font-weight: 600;
  }
  .standee-highlight {
    color: #FF7520;
    font-weight: 800;
  }

  /* 系统 Header 模拟 */
  .system-header-mockup {
    background: #FFFDF9;
    border-radius: 20px;
    border: 1px solid #EDE2D4;
    padding: 20px;
    margin-bottom: 16px;
  }
  .system-nav {
    display: flex;
    align-items: center;
    justify-content: space-between;
    background: #163E32;
    padding: 12px 20px;
    border-radius: 14px;
    color: #FAF6EE;
  }
  .system-nav-left {
    display: flex;
    align-items: center;
    gap: 12px;
  }
  .nav-logo-icon {
    width: 32px;
    height: 32px;
    border-radius: 8px;
  }
  .nav-brand-title {
    font-size: 17px;
    font-weight: 900;
    letter-spacing: 1px;
    color: #FFFDF9;
  }
  .nav-role-badge {
    background: #FF7520;
    font-size: 11px;
    font-weight: 700;
    padding: 2px 8px;
    border-radius: 6px;
  }
  .nav-menu {
    display: flex;
    gap: 16px;
    font-size: 13px;
    font-weight: 600;
  }
  .nav-menu span.active {
    color: #FF7520;
    border-bottom: 2px solid #FF7520;
    padding-bottom: 2px;
  }
</style>
</head>
<body>

<div class="board-container">
  <!-- 头部信息 -->
  <div class="header">
    <div class="header-left">
      <h1>“智味” AI 餐饮点菜系统 · 品牌视觉升级</h1>
      <p>融入【微笑轮廓】【精致餐盘】【点菜勾选】【智能节点】· 赋予餐饮科技亲和温度与服务人情味</p>
    </div>
    <div class="badge-tag">VI BRANDING DESIGN 2026</div>
  </div>

  <!-- 新旧对比区 -->
  <div class="section-title">品牌设计进化 · 从冷感代码到温润烟火</div>
  <div class="compare-row">
    <!-- 旧版 -->
    <div class="card-old">
      <h4>旧版 Logo 痛点诊断</h4>
      <img src="file:///c:/Users/lenovo/Desktop/zncp/智味AI_logo.png" class="old-logo-img" alt="旧版Logo" />
      <div class="old-analysis">
        <strong>⚠️ 存在问题：</strong><br>
        1. <strong>冰冷科技感过重</strong>：全盘使用高冷电光蓝，缺乏餐饮行业唤醒食欲与热情温情的色彩本能；<br>
        2. <strong>元素割裂生硬</strong>：筷子与冒烟节点悬浮生硬，整体像工业流程图而非美食品牌；<br>
        3. <strong>亲和力不足</strong>：缺少微笑与服务交互感，未体现顾客与餐厅之间的信任纽带。
      </div>
    </div>

    <!-- 新版推荐 -->
    <div class="card-new">
      <h4>
        <span>新版方案核心提炼 · 【暖盘笑颜 · 智选合一】</span>
        <span style="color:#FF7520; font-size:14px;">主推推荐方案 ★★★★★</span>
      </h4>
      <div class="new-brand-hero">
        <img src="file:///c:/Users/lenovo/Desktop/zncp/docs/branding/logo_master_plan_a.png" alt="新版主标" />
        <div class="hero-text">
          <h3>让 AI 饱含餐饮的温度</h3>
          <p>新 Logo 以温润的<strong>奶油白瓷盘</strong>为承托，以深邃天然的<strong>罗勒墨绿</strong>勾勒餐盘与餐盖轮廓；以饱满热情的<strong>暖橙</strong>绘出极具亲和力的<strong>微笑大圆弧</strong>，并在右上方干脆利落地挑起<strong>点菜勾选</strong>；勾尖凝结着散发智能光芒的<strong>AI节点</strong>。</p>
          <div class="hero-pill-group">
            <span class="hero-pill">✓ 饱满微笑</span>
            <span class="hero-pill">✓ 仪式餐盘</span>
            <span class="hero-pill">✓ 便捷勾选</span>
            <span class="hero-pill">✓ 智能节点</span>
          </div>
        </div>
      </div>
    </div>
  </div>

  <!-- 4 大设计元素解构 -->
  <div class="section-title">超级符号解构 · 四重语义无缝融合</div>
  <div class="elements-grid">
    <div class="element-card">
      <div class="element-icon-box icon-smile">◡</div>
      <h5>微笑轮廓 · 亲切服务</h5>
      <p>盘底圆润饱满的笑脸弧线，传达服务员迎客的热情与顾客就餐后的满足感，让系统充满人情味。</p>
    </div>
    <div class="element-card">
      <div class="element-icon-box icon-plate">◯</div>
      <h5>精致餐盘 · 美味底蕴</h5>
      <p>双层温润的象牙瓷盘基座与墨绿拱形餐盖，承托每一道用心烹调的佳肴，赋予点餐仪式感。</p>
    </div>
    <div class="element-card">
      <div class="element-icon-box icon-check">✓</div>
      <h5>点菜勾选 · 顺畅便捷</h5>
      <p>由微笑弧线一笔挑起的动感勾线，象征“心仪菜品，一键选定”，传达敏捷流畅的点餐操作。</p>
    </div>
    <div class="element-card">
      <div class="element-icon-box icon-node">●</div>
      <h5>智能节点 · 算法懂你</h5>
      <p>勾尖与卫星相连的 AI 算法节点，代表个性化口味洞察与智能推荐，科技因服务而温暖。</p>
    </div>
  </div>

  <!-- 标准色彩系统 -->
  <div class="section-title">品牌标准色彩体系 · 色相与心理学映射</div>
  <div class="color-palette-grid">
    <!-- 暖橙 -->
    <div class="color-swatch-card">
      <div class="swatch-color" style="background: linear-gradient(135deg, #FF7520, #FF5400);">#FF7520</div>
      <div class="swatch-info">
        <h6>柿暖金橙 · 主品牌色</h6>
        <div class="swatch-role">食欲激发 · 热情与亲和力</div>
        <div class="swatch-codes">
          HEX: #FF7520<br>
          RGB: 255, 117, 32<br>
          CMYK: 0, 65, 95, 0
        </div>
      </div>
    </div>
    <!-- 墨绿 -->
    <div class="color-swatch-card">
      <div class="swatch-color" style="background: linear-gradient(135deg, #225342, #163E32);">#163E32</div>
      <div class="swatch-info">
        <h6>罗勒墨绿 · 品质辅色</h6>
        <div class="swatch-role">有机健康 · 沉稳与信赖感</div>
        <div class="swatch-codes">
          HEX: #163E32<br>
          RGB: 22, 62, 50<br>
          CMYK: 85, 45, 68, 48
        </div>
      </div>
    </div>
    <!-- 奶油白 -->
    <div class="color-swatch-card">
      <div class="swatch-color" style="background: linear-gradient(135deg, #FFFDF9, #FAF5EC); color:#7D6B5A;">#FAF5EC</div>
      <div class="swatch-info">
        <h6>燕麦奶油白 · 底蕴色</h6>
        <div class="swatch-role">温润瓷感 · 柔和不刺眼</div>
        <div class="swatch-codes">
          HEX: #FAF5EC<br>
          RGB: 250, 245, 236<br>
          CMYK: 2, 3, 7, 0
        </div>
      </div>
    </div>
    <!-- 浅咖色 -->
    <div class="color-swatch-card">
      <div class="swatch-color" style="background: linear-gradient(135deg, #D6C5B4, #9E8A78);">#9E8A78</div>
      <div class="swatch-info">
        <h6>拿铁浅咖 · 调和色</h6>
        <div class="swatch-role">木质桌席 · 人文温润感</div>
        <div class="swatch-codes">
          HEX: #9E8A78<br>
          RGB: 158, 138, 120<br>
          CMYK: 35, 40, 48, 12
        </div>
      </div>
    </div>
  </div>

  <!-- 三套方案横向矩阵 -->
  <div class="section-title">设计方案多维矩阵 · 适配不同业务场景</div>
  <div class="schemes-grid">
    <!-- 方案 A -->
    <div class="scheme-card highlight">
      <span class="scheme-tag tag-rec">推荐方案 · 核心全能标</span>
      <img src="file:///c:/Users/lenovo/Desktop/zncp/docs/branding/logo_master_plan_a.png" class="scheme-img" alt="方案A" />
      <div class="scheme-title">方案 A：暖盘笑颜 · 智选合一</div>
      <div class="scheme-desc">4大元素最浑然一体的呈现方式，兼具陶瓷盘质感、治愈微笑与利落点餐勾选，亲和力顶级。</div>
    </div>
    <!-- 方案 B -->
    <div class="scheme-card">
      <span class="scheme-tag tag-sub">进阶方案 · 餐饮仪式感</span>
      <img src="file:///c:/Users/lenovo/Desktop/zncp/docs/branding/logo_service_plan_b.png" class="scheme-img" alt="方案B" />
      <div class="scheme-title">方案 B：掀盖见喜 · 尊享温情</div>
      <div class="scheme-desc">强化餐盖掀开的端菜仪式感，伴随热气腾腾的香气曲线，特别适合中高档餐厅与特色餐饮。</div>
    </div>
    <!-- 方案 C -->
    <div class="scheme-card">
      <span class="scheme-tag tag-sub">应用方案 · 极简深色模式</span>
      <img src="file:///c:/Users/lenovo/Desktop/zncp/docs/branding/logo_minimal_plan_c.png" class="scheme-img" alt="方案C" />
      <div class="scheme-title">方案 C：极简双环 · 智味暗金</div>
      <div class="scheme-desc">墨绿高级暗调背景，荧光暖橙超级符号，专为手机小屏、App Icon、夜间模式定制，辨识度极高。</div>
    </div>
  </div>

  <!-- 实际落地场景模拟 -->
  <div class="section-title">全链路终端落地模拟 · 统一品牌感召力</div>
  <div class="mockups-grid">
    <!-- 桌贴立牌 -->
    <div class="mockup-item">
      <div class="mockup-header">🏷️ 顾客用餐区 · 桌面智能点餐立牌 / 桌贴</div>
      <div class="table-standee">
        <div class="standee-header">
          <img src="file:///c:/Users/lenovo/Desktop/zncp/docs/branding/logo_master_plan_a.png" alt="Logo" />
          <span class="title">智味 AI 智能餐厅</span>
        </div>
        <div class="table-number-box">餐桌号 A02</div>
        <div class="qr-code-box">
          <div style="text-align:center;">
            <div style="font-size:30px; margin-bottom:4px;">▣</div>
            <div>微信扫码点餐</div>
          </div>
        </div>
        <p class="standee-tip">扫码开启 <span class="standee-highlight">AI 个性化美味推荐</span> · 免排队更顺心</p>
      </div>
    </div>

    <!-- Web 管理后台 Header / 服务员端 -->
    <div class="mockup-item">
      <div class="mockup-header">💻 管理后台与服务员工作台 · 品牌横版组合应用</div>
      <div class="system-header-mockup">
        <div class="system-nav">
          <div class="system-nav-left">
            <img src="file:///c:/Users/lenovo/Desktop/zncp/docs/branding/logo_master_plan_a.png" class="nav-logo-icon" alt="Nav Logo" />
            <span class="nav-brand-title">智味 AI</span>
            <span class="nav-role-badge">服务员工作台</span>
          </div>
          <div class="nav-menu">
            <span class="active">桌况全景</span>
            <span>订单流水</span>
            <span>AI推荐分析</span>
          </div>
        </div>
      </div>
      <div style="background:#FAF5EC; border-radius:16px; padding:16px; border:1px dashed #D6C5B4; text-align:center;">
        <img src="file:///c:/Users/lenovo/Desktop/zncp/docs/branding/logo_horizontal_lockup.png" style="width:90%; height:auto; border-radius:12px;" alt="横版组合" />
      </div>
    </div>
  </div>

</div>

</body>
</html>'''

with open(os.path.join(OUTPUT_DIR, "presentation_board.html"), "w", encoding="utf-8") as f:
    f.write(html_board)

cmd = [
    EDGE_PATH,
    "--headless=new",
    "--disable-gpu",
    "--window-size=1520,2400",
    "--screenshot=c:\\Users\\lenovo\\Desktop\\zncp\\docs\\branding\\智味AI_品牌视觉升级提案全案.png",
    r"file:///c:/Users/lenovo/Desktop/zncp/docs/branding/presentation_board.html"
]
subprocess.run(cmd, check=True)
print("Presentation board PNG generated successfully!")