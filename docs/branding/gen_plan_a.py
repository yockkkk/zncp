import os
import subprocess

OUTPUT_DIR = r"c:\Users\lenovo\Desktop\zncp\docs\branding"
os.makedirs(OUTPUT_DIR, exist_ok=True)
EDGE_PATH = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"

# ==========================================
# 方案 A: 【暖盘笑颜 · 智选合一】 (Primary Master Mark)
# 融合: 餐盘圆廓 + 微笑大弧度 + 勾选跃动 + 智能节点网络
# ==========================================
svg_plan_a = '''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 800 800" width="800" height="800">
  <defs>
    <!-- 渐变定义 -->
    <linearGradient id="bgWarmCream" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#FFFDF9" />
      <stop offset="60%" stop-color="#FAF5EC" />
      <stop offset="100%" stop-color="#F4ECE1" />
    </linearGradient>

    <!-- 暖橙渐变：饱满、有食欲、明亮热忱 -->
    <linearGradient id="warmOrange" x1="0%" y1="100%" x2="100%" y2="0%">
      <stop offset="0%" stop-color="#FF5A00" />
      <stop offset="40%" stop-color="#FF7A26" />
      <stop offset="100%" stop-color="#FFA843" />
    </linearGradient>

    <!-- 墨绿渐变：深邃、有机天然、高级稳定 -->
    <linearGradient id="inkGreen" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#245847" />
      <stop offset="50%" stop-color="#184335" />
      <stop offset="100%" stop-color="#0E2C22" />
    </linearGradient>

    <!-- 浅咖渐变：温润拿铁质感 -->
    <linearGradient id="lightCoffee" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#C2B09F" />
      <stop offset="100%" stop-color="#9C8775" />
    </linearGradient>

    <!-- 柔和阴影，打造瓷盘温润厚度 -->
    <filter id="ceramicShadow" x="-15%" y="-15%" width="130%" height="130%">
      <feDropShadow dx="0" dy="16" stdDeviation="20" flood-color="#5A4736" flood-opacity="0.12" />
      <feDropShadow dx="0" dy="4" stdDeviation="6" flood-color="#FF7A26" flood-opacity="0.08" />
    </filter>

    <filter id="nodeGlow" x="-30%" y="-30%" width="160%" height="160%">
      <feDropShadow dx="0" dy="6" stdDeviation="10" flood-color="#FF7A26" flood-opacity="0.35" />
    </filter>
  </defs>

  <!-- 画布底板 (柔和圆角卡片) -->
  <rect width="800" height="800" rx="140" fill="url(#bgWarmCream)" />

  <!-- 环形氛围装饰点阵（象征就餐氛围与微风烟火气） -->
  <circle cx="400" cy="360" r="280" fill="none" stroke="#EADECF" stroke-width="2" stroke-dasharray="4 8" opacity="0.8" />

  <!-- 1. 【餐盘主体】 Ceramic Dining Plate (极简现代扁平餐盘) -->
  <g filter="url(#ceramicShadow)">
    <!-- 外层温润盘沿 -->
    <circle cx="400" cy="360" r="230" fill="#FFFFFF" />
    <!-- 盘边细腻浅咖线 -->
    <circle cx="400" cy="360" r="228" fill="none" stroke="#F0E6D8" stroke-width="3" />
    <!-- 浅浅的盘内凹槽，带有柔和渐变 -->
    <circle cx="400" cy="360" r="185" fill="#FAF6EE" />
    <!-- 盘心内圈 -->
    <circle cx="400" cy="360" r="180" fill="#FCFAF4" stroke="#EDE2D2" stroke-width="1.5" />
  </g>

  <!-- 2. 【餐盘上缘与服务盖弧线 - 墨绿】 -->
  <!-- 墨绿色优雅半圆弧：既是餐盘上缘的精致围合，也是餐盘保温盖的轮廓，代表餐饮的品质与健康 -->
  <path d="M 230 360 C 230 265, 305 190, 400 190 C 495 190, 570 265, 570 360" 
        fill="none" 
        stroke="url(#inkGreen)" 
        stroke-width="18" 
        stroke-linecap="round" 
        opacity="0.95" />

  <!-- 墨绿盖顶把手与初级智能节点 -->
  <line x1="400" y1="190" x2="400" y2="155" stroke="url(#inkGreen)" stroke-width="8" stroke-linecap="round" />
  <circle cx="400" cy="145" r="16" fill="url(#inkGreen)" />
  <circle cx="400" cy="145" r="7" fill="#FAF6EE" />

  <!-- 3. 【核心超级符号：微笑大弧度 + 点菜勾选】 (暖橙) -->
  <!-- 
    该笔画为灵魂所在：
    从左上方倾斜而下，在盘底划过一个极其温暖、饱满的微笑大圆弧 (Smile)，
    随后带着点菜完成的自信与便捷，昂扬向上挑出利落的勾选 (Checkmark)！
  -->
  <path d="M 265 330 
           C 275 425, 335 480, 410 480 
           C 475 480, 525 435, 560 360 
           L 595 285" 
        fill="none" 
        stroke="url(#warmOrange)" 
        stroke-width="32" 
        stroke-linecap="round" 
        stroke-linejoin="round"
        filter="url(#nodeGlow)" />

  <!-- 浅咖色微笑下影衬线，增强立体感与微笑表情深度 -->
  <path d="M 320 495 C 370 525, 445 525, 495 495" 
        fill="none" 
        stroke="url(#lightCoffee)" 
        stroke-width="7" 
        stroke-linecap="round" 
        opacity="0.75" />

  <!-- 4. 【智能节点群】 Smart AI Nodes (AI 智慧之光) -->
  <!-- 勾尖主节点：代表智能推荐落点，圆满、精准 -->
  <circle cx="595" cy="285" r="22" fill="url(#warmOrange)" filter="url(#nodeGlow)" />
  <circle cx="595" cy="285" r="10" fill="#FFFFFF" />

  <!-- 卫星智能节点 1 (与勾尖相连的算法连线，象征口味画像与菜品连接) -->
  <line x1="595" y1="285" x2="655" y2="240" stroke="#FF7A26" stroke-width="4" stroke-dasharray="5 5" opacity="0.8" />
  <circle cx="655" cy="240" r="14" fill="url(#inkGreen)" />
  <circle cx="655" cy="240" r="6" fill="#FAF6EE" />

  <!-- 卫星智能节点 2 (左侧呼应，象征顾客点单心声) -->
  <line x1="400" y1="145" x2="330" y2="135" stroke="#9C8775" stroke-width="3" stroke-dasharray="4 4" opacity="0.6" />
  <circle cx="320" cy="133" r="10" fill="url(#lightCoffee)" />
  <circle cx="320" cy="133" r="4.5" fill="#FAF6EE" />

  <!-- 提味香气星芒（美食闪光，带来生机） -->
  <path d="M 645 320 Q 655 320 655 310 Q 655 320 665 320 Q 655 320 655 330 Q 655 320 645 320 Z" fill="#FFA843" />
  <circle cx="230" cy="290" r="6" fill="#FF7A26" opacity="0.8" />

  <!-- 5. 【品牌字形】 智味 Zhiwei (定制暖角圆润字体，兼具稳重与亲切) -->
  <g transform="translate(400, 665)" text-anchor="middle">
    <!-- 主标题 -->
    <text font-family="'Microsoft YaHei', 'PingFang SC', 'Source Han Sans CN', sans-serif" 
          font-size="64" 
          font-weight="900" 
          letter-spacing="14" 
          fill="#184335">智味</text>
    
    <!-- 英文副标与定位 -->
    <text y="46" 
          font-family="'Microsoft YaHei', 'PingFang SC', sans-serif" 
          font-size="19" 
          font-weight="600" 
          letter-spacing="5" 
          fill="#705C4B">AI 餐饮智能点菜系统</text>

    <text y="74" 
          font-family="'Segoe UI', -apple-system, sans-serif" 
          font-size="13" 
          font-weight="700" 
          letter-spacing="4" 
          fill="#FF7A26" 
          opacity="0.9">SMART DINING · WARM TASTE</text>
  </g>
</svg>
'''

with open(os.path.join(OUTPUT_DIR, "logo_plan_a.svg"), "w", encoding="utf-8") as f:
    f.write(svg_plan_a)

print("Logo Plan A SVG generated.")