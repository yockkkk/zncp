import os
import subprocess

OUTPUT_DIR = r"c:\Users\lenovo\Desktop\zncp\docs\branding"
os.makedirs(OUTPUT_DIR, exist_ok=True)
EDGE_PATH = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"

# -------------------------------------------------------------
# 方案 A (精修推荐版): 【暖盘笑颜 · 智选合一】 (Master Icon)
# 针对反馈优化：
# 1. 勾选形态更具动势与辨识度（左短弧起笔，底弧圆润温厚，右勾利落挺拔）
# 2. 墨绿弧与餐盘轮廓更加融为一体，呼应精致餐饮瓷器与餐盘盖
# 3. 智能节点更加考究，勾尖的主节点与右上方的推荐卫星节点自然连贯
# -------------------------------------------------------------
svg_master = '''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 800 800" width="800" height="800">
  <defs>
    <!-- 背景柔和奶油渐变 -->
    <linearGradient id="bgGrad" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#FFFDF9" />
      <stop offset="70%" stop-color="#FAF5EC" />
      <stop offset="100%" stop-color="#F2E9DC" />
    </linearGradient>

    <!-- 活力暖橙（渐变光泽：晨曦暖橙到熟透柿红） -->
    <linearGradient id="orangeGrad" x1="0%" y1="100%" x2="100%" y2="0%">
      <stop offset="0%" stop-color="#FF5400" />
      <stop offset="35%" stop-color="#FF7520" />
      <stop offset="100%" stop-color="#FFA43B" />
    </linearGradient>

    <!-- 典雅墨绿（有机健康、沉稳信任） -->
    <linearGradient id="forestGrad" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#225342" />
      <stop offset="50%" stop-color="#163E32" />
      <stop offset="100%" stop-color="#0E2820" />
    </linearGradient>

    <!-- 温润浅咖拿铁色 -->
    <linearGradient id="latteGrad" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#D6C5B4" />
      <stop offset="100%" stop-color="#9E8A78" />
    </linearGradient>

    <!-- 柔和瓷盘投影 -->
    <filter id="plateShadow" x="-20%" y="-20%" width="140%" height="140%">
      <feDropShadow dx="0" dy="18" stdDeviation="22" flood-color="#4A3828" flood-opacity="0.10" />
      <feDropShadow dx="0" dy="6" stdDeviation="8" flood-color="#FF7520" flood-opacity="0.08" />
    </filter>

    <!-- 智能勾选暖光晕 -->
    <filter id="glowTick" x="-20%" y="-20%" width="140%" height="140%">
      <feDropShadow dx="0" dy="8" stdDeviation="14" flood-color="#FF6B1A" flood-opacity="0.30" />
    </filter>
  </defs>

  <!-- 柔和微弧卡片背景 -->
  <rect width="800" height="800" rx="140" fill="url(#bgGrad)" />

  <!-- 环绕餐盘的智能数据微波 / 餐厅氛围环 -->
  <circle cx="400" cy="355" r="280" fill="none" stroke="#E6D7C5" stroke-width="2" stroke-dasharray="6 8" opacity="0.85" />
  <circle cx="400" cy="355" r="305" fill="none" stroke="#FF7520" stroke-width="1.5" stroke-dasharray="3 16" opacity="0.4" />

  <!-- 【餐盘基座】 (陶瓷厚实质感与双层盘沿) -->
  <g filter="url(#plateShadow)">
    <!-- 浅咖外圈盘底反光 -->
    <circle cx="400" cy="355" r="236" fill="#EDE4D6" />
    <!-- 纯净象牙白外盘沿 -->
    <circle cx="400" cy="355" r="230" fill="#FFFFFF" />
    <circle cx="400" cy="355" r="228" fill="none" stroke="#F4EDE1" stroke-width="2.5" />
    <!-- 细腻内盘面（柔和凹陷立体感） -->
    <circle cx="400" cy="355" r="185" fill="#FAF6EF" />
    <circle cx="400" cy="355" r="180" fill="#FCFAF5" stroke="#EAE0D2" stroke-width="1.5" />
  </g>

  <!-- 【设计元素 1：墨绿餐盖拱弧 / 品质健康食材轮廓】 -->
  <!-- 墨绿拱弧：既是餐盘上缘的健康绿韵，也是轻启的保温餐盖，象征“上菜”的服务仪式感 -->
  <path d="M 235 355 C 235 260, 310 185, 400 185 C 490 185, 565 260, 565 355" 
        fill="none" 
        stroke="url(#forestGrad)" 
        stroke-width="18" 
        stroke-linecap="round" />

  <!-- 墨绿盖顶把手 · 智能主信标 -->
  <line x1="400" y1="185" x2="400" y2="148" stroke="url(#forestGrad)" stroke-width="8" stroke-linecap="round" />
  <circle cx="400" cy="138" r="18" fill="url(#forestGrad)" />
  <circle cx="400" cy="138" r="8" fill="#FFFDF9" />
  <!-- 把手智能光环 -->
  <circle cx="400" cy="138" r="26" fill="none" stroke="#225342" stroke-width="2" stroke-dasharray="4 4" opacity="0.7" />

  <!-- 【设计元素 2 & 3：微笑轮廓 + 点菜勾选】 (暖橙核心超级符号) -->
  <!-- 
    精准黄金比例动态曲线：
    - 左侧短臂顺势滑入（x=280, y=365）
    - 盘底饱满开朗的暖心微笑大圆弧（最低点落在盘心下部 x=395, y=475）
    - 右侧挺拔破圈扬起，形成干脆有力的点单确认勾选（终点 x=555, y=260）
  -->
  <path d="M 285 375 
           C 295 440, 345 478, 400 478 
           C 460 478, 515 425, 555 330 
           L 575 275" 
        fill="none" 
        stroke="url(#orangeGrad)" 
        stroke-width="32" 
        stroke-linecap="round" 
        stroke-linejoin="round"
        filter="url(#glowTick)" />

  <!-- 盘底微笑辅助亲和线（浅咖色，如嘴角扬起的温厚笑窝） -->
  <path d="M 335 496 C 375 520, 430 520, 470 496" 
        fill="none" 
        stroke="url(#latteGrad)" 
        stroke-width="6" 
        stroke-linecap="round" 
        opacity="0.8" />

  <!-- 【设计元素 4：智能节点与推荐脉络】 (AI Smart Nodes) -->
  <!-- 勾尖核心节点：勾选确立，AI 推荐即时响应 -->
  <circle cx="575" cy="275" r="22" fill="url(#orangeGrad)" filter="url(#glowTick)" />
  <circle cx="575" cy="275" r="10" fill="#FFFFFF" />

  <!-- 智慧联接卫星节点群（象征算法连接顾客个性化口味） -->
  <!-- 卫星节点 1：右上墨绿核心数据节点 -->
  <line x1="575" y1="275" x2="640" y2="230" stroke="#FF7520" stroke-width="3.5" stroke-dasharray="4 4" opacity="0.85" />
  <circle cx="645" cy="226" r="15" fill="url(#forestGrad)" />
  <circle cx="645" cy="226" r="6.5" fill="#FAF6EE" />

  <!-- 卫星节点 2：上方浅咖偏好感知节点 -->
  <line x1="400" y1="138" x2="335" y2="128" stroke="#9E8A78" stroke-width="2.5" stroke-dasharray="3 4" opacity="0.6" />
  <circle cx="325" cy="126" r="10" fill="url(#latteGrad)" />
  <circle cx="325" cy="126" r="4.5" fill="#FFFFFF" />

  <!-- 点缀：美食品质星芒与智能光粒 -->
  <!-- 星芒：代表 Michelin/美味推荐闪光点 -->
  <path d="M 640 310 Q 650 310 650 300 Q 650 310 660 310 Q 650 310 650 320 Q 650 310 640 310 Z" fill="#FFA43B" />
  <circle cx="215" cy="305" r="5.5" fill="#FF7520" opacity="0.8" />
  <circle cx="238" cy="275" r="3.5" fill="#225342" opacity="0.6" />

  <!-- 【品牌字体与定位语设计】 -->
  <g transform="translate(400, 660)" text-anchor="middle">
    <!-- 主标中文“智味”：兼具科技感与美食温情的粗体圆角结构 -->
    <text font-family="'PingFang SC', 'Microsoft YaHei', 'Source Han Sans CN', sans-serif" 
          font-size="64" 
          font-weight="900" 
          letter-spacing="14" 
          fill="#163E32">智味</text>
    
    <!-- 标语中文字符：友好、亲切、明晰 -->
    <text y="46" 
          font-family="'PingFang SC', 'Microsoft YaHei', sans-serif" 
          font-size="19" 
          font-weight="600" 
          letter-spacing="5" 
          fill="#6B5949">餐饮 AI 智能点菜系统</text>

    <!-- 英文标注：国际化与专业感 -->
    <text y="74" 
          font-family="'Montserrat', 'Segoe UI', -apple-system, sans-serif" 
          font-size="13" 
          font-weight="700" 
          letter-spacing="4" 
          fill="#FF7520" 
          opacity="0.95">SMART TASTE · WARM SERVICE</text>
  </g>
</svg>
'''

# -------------------------------------------------------------
# 方案 B: 【掀盖见喜 · 尊享温情】 (The Service Cloche Hospitality)
# 核心特征：以法式/中高档餐饮经典的“保温盖(Cloche)”为视觉中枢，
# 象征“每次掀开，都是精心烹饪与智能推荐的美味惊喜”。
# -------------------------------------------------------------
svg_plan_b = '''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 800 800" width="800" height="800">
  <defs>
    <linearGradient id="bgWarmB" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#FFFDF9" />
      <stop offset="100%" stop-color="#FAF4EB" />
    </linearGradient>

    <linearGradient id="orangeB" x1="0%" y1="100%" x2="100%" y2="0%">
      <stop offset="0%" stop-color="#FF5A00" />
      <stop offset="50%" stop-color="#FF7A26" />
      <stop offset="100%" stop-color="#FFAC42" />
    </linearGradient>

    <linearGradient id="greenB" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#245847" />
      <stop offset="100%" stop-color="#12382B" />
    </linearGradient>

    <filter id="shadowB" x="-15%" y="-15%" width="130%" height="130%">
      <feDropShadow dx="0" dy="16" stdDeviation="20" flood-color="#4E3A2A" flood-opacity="0.10" />
    </filter>
  </defs>

  <rect width="800" height="800" rx="140" fill="url(#bgWarmB)" />

  <!-- 主图形居中 -->
  <g transform="translate(0, -20)">
    <!-- 装饰底盘光晕 -->
    <circle cx="400" cy="380" r="240" fill="#FFFFFF" filter="url(#shadowB)" />
    <circle cx="400" cy="380" r="236" fill="none" stroke="#F0E5D8" stroke-width="3" />

    <!-- 掀起的餐盖 (Cloche Dome) - 墨绿色调，带着优雅的倾角弧线 -->
    <path d="M 210 380 
             C 210 240, 310 160, 400 160 
             C 490 160, 590 240, 590 380" 
          fill="none" 
          stroke="url(#greenB)" 
          stroke-width="20" 
          stroke-linecap="round" />

    <!-- 餐盖顶部的智能节点手柄 -->
    <line x1="400" y1="160" x2="400" y2="120" stroke="url(#greenB)" stroke-width="8" stroke-linecap="round" />
    <circle cx="400" cy="110" r="20" fill="url(#orangeB)" />
    <circle cx="400" cy="110" r="9" fill="#FFFDF9" />
    <!-- 智能节点光波环 -->
    <circle cx="400" cy="110" r="32" fill="none" stroke="#FF7A26" stroke-width="2" stroke-dasharray="4 6" opacity="0.6" />

    <!-- 盘底基座微笑线 (温润厚实的餐盘底部) -->
    <path d="M 180 400 
             C 280 435, 520 435, 620 400 
             C 560 485, 240 485, 180 400 Z" 
          fill="#FAF3E6" 
          stroke="#C8B8A6" 
          stroke-width="4" 
          stroke-linejoin="round" />

    <!-- 盘中满溢的暖心微笑与点菜勾选 (破盖而出，热气腾腾的满意感) -->
    <path d="M 280 340 
             C 290 430, 360 460, 410 460 
             C 475 460, 530 405, 565 315 
             L 585 260" 
          fill="none" 
          stroke="url(#orangeB)" 
          stroke-width="28" 
          stroke-linecap="round" 
          stroke-linejoin="round" />

    <!-- 勾尖与智味星芒节点 -->
    <circle cx="585" cy="260" r="18" fill="url(#orangeB)" />
    <circle cx="585" cy="260" r="8" fill="#FFFFFF" />

    <!-- 智能连线卫星节点 -->
    <line x1="585" y1="260" x2="650" y2="220" stroke="#FF7A26" stroke-width="3" stroke-dasharray="4 4" />
    <circle cx="650" cy="220" r="14" fill="url(#greenB)" />
    <circle cx="650" cy="220" r="6" fill="#FAF6EE" />

    <!-- 香气微波 / 美味曲线 (3道暖意烟火气) -->
    <path d="M 330 290 Q 345 270 335 250" fill="none" stroke="#FFA43B" stroke-width="5" stroke-linecap="round" opacity="0.8" />
    <path d="M 370 270 Q 385 250 375 230" fill="none" stroke="#FF7A26" stroke-width="5" stroke-linecap="round" opacity="0.85" />
    <path d="M 430 270 Q 445 250 435 230" fill="none" stroke="#FFA43B" stroke-width="5" stroke-linecap="round" opacity="0.75" />
  </g>

  <!-- 品牌文字 -->
  <g transform="translate(400, 665)" text-anchor="middle">
    <text font-family="'PingFang SC', 'Microsoft YaHei', sans-serif" 
          font-size="64" 
          font-weight="900" 
          letter-spacing="14" 
          fill="#12382B">智味</text>
    <text y="46" 
          font-family="'PingFang SC', 'Microsoft YaHei', sans-serif" 
          font-size="19" 
          font-weight="600" 
          letter-spacing="5" 
          fill="#756251">让每一次点餐 · 都是温暖相遇</text>
    <text y="74" 
          font-family="'Montserrat', 'Segoe UI', sans-serif" 
          font-size="13" 
          font-weight="700" 
          letter-spacing="4" 
          fill="#FF7A26">SMART DINING · GOURMET AI</text>
  </g>
</svg>
'''

# -------------------------------------------------------------
# 方案 C: 【现代极简 · 智味双环标】 (Clean App Icon & Monogram)
# 核心特征：以最纯粹的极简现代几何构建，去除多余投影装饰，
# 超高识别度，在 16px、32px、64px 下依然极度清晰，专为移动端打造。
# -------------------------------------------------------------
svg_plan_c = '''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 800 800" width="800" height="800">
  <defs>
    <linearGradient id="bgC" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#1C4538" />
      <stop offset="100%" stop-color="#0E2820" />
    </linearGradient>

    <linearGradient id="orangeC" x1="0%" y1="100%" x2="100%" y2="0%">
      <stop offset="0%" stop-color="#FF5A00" />
      <stop offset="50%" stop-color="#FF7A26" />
      <stop offset="100%" stop-color="#FFA843" />
    </linearGradient>

    <filter id="glowC" x="-20%" y="-20%" width="140%" height="140%">
      <feDropShadow dx="0" dy="8" stdDeviation="16" flood-color="#FF7A26" flood-opacity="0.4" />
    </filter>
  </defs>

  <!-- 墨绿沉静底板（高级夜间/品质餐饮质感） -->
  <rect width="800" height="800" rx="160" fill="url(#bgC)" />

  <!-- 白色与奶油白外环：极简餐盘 -->
  <circle cx="400" cy="360" r="230" fill="none" stroke="#FAF6EE" stroke-width="18" stroke-linecap="round" opacity="0.95" />
  
  <!-- 盘心微笑勾选超级符号 (暖橙流光) -->
  <path d="M 280 370 
           C 290 445, 345 480, 400 480 
           C 460 480, 520 425, 560 325 
           L 580 265" 
        fill="none" 
        stroke="url(#orangeC)" 
        stroke-width="36" 
        stroke-linecap="round" 
        stroke-linejoin="round"
        filter="url(#glowC)" />

  <!-- 勾尖智能节点 -->
  <circle cx="580" cy="265" r="26" fill="url(#orangeC)" filter="url(#glowC)" />
  <circle cx="580" cy="265" r="12" fill="#FAF6EE" />

  <!-- 智能连接卫星节点（奶油白高亮） -->
  <line x1="580" y1="265" x2="640" y2="215" stroke="#FAF6EE" stroke-width="4" stroke-dasharray="5 5" opacity="0.8" />
  <circle cx="640" cy="215" r="16" fill="#FAF6EE" />
  <circle cx="640" cy="215" r="8" fill="#1C4538" />

  <!-- 盘顶盖把手智能节点 -->
  <circle cx="400" cy="130" r="18" fill="#FAF6EE" />
  <circle cx="400" cy="130" r="8" fill="#FF7A26" />
  <line x1="400" y1="130" x2="400" y2="160" stroke="#FAF6EE" stroke-width="6" stroke-linecap="round" opacity="0.8" />

  <!-- 浅咖微表情微笑副弧 -->
  <path d="M 340 510 C 380 530, 425 530, 465 510" fill="none" stroke="#D6C5B4" stroke-width="8" stroke-linecap="round" opacity="0.75" />

  <!-- 文字系统（深色底反白极简模式） -->
  <g transform="translate(400, 670)" text-anchor="middle">
    <text font-family="'PingFang SC', 'Microsoft YaHei', sans-serif" 
          font-size="64" 
          font-weight="900" 
          letter-spacing="16" 
          fill="#FAF6EE">智味</text>
    <text y="46" 
          font-family="'PingFang SC', 'Microsoft YaHei', sans-serif" 
          font-size="20" 
          font-weight="600" 
          letter-spacing="6" 
          fill="#D6C5B4">AI 智能点菜系统</text>
  </g>
</svg>
'''

# -------------------------------------------------------------
# 横版组合 (Horizontal Brand Lockup) - 用于系统 Header、小票抬头、Web端
# -------------------------------------------------------------
svg_horizontal = '''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1200 400" width="1200" height="400">
  <defs>
    <linearGradient id="bgH" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#FFFDF9" />
      <stop offset="100%" stop-color="#FAF5EC" />
    </linearGradient>

    <linearGradient id="orangeH" x1="0%" y1="100%" x2="100%" y2="0%">
      <stop offset="0%" stop-color="#FF5400" />
      <stop offset="40%" stop-color="#FF7520" />
      <stop offset="100%" stop-color="#FFA43B" />
    </linearGradient>

    <linearGradient id="forestH" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#225342" />
      <stop offset="100%" stop-color="#0E2820" />
    </linearGradient>

    <filter id="shadowH" x="-15%" y="-15%" width="130%" height="130%">
      <feDropShadow dx="0" dy="10" stdDeviation="14" flood-color="#4A3828" flood-opacity="0.10" />
    </filter>
    <filter id="glowH" x="-20%" y="-20%" width="140%" height="140%">
      <feDropShadow dx="0" dy="6" stdDeviation="10" flood-color="#FF7520" flood-opacity="0.30" />
    </filter>
  </defs>

  <rect width="1200" height="400" rx="40" fill="url(#bgH)" />

  <!-- 左侧图形标志 (Scale & Center at x=230, y=200) -->
  <g transform="translate(230, 200) scale(0.55)">
    <!-- 装饰环 -->
    <circle cx="0" cy="0" r="280" fill="none" stroke="#E6D7C5" stroke-width="2" stroke-dasharray="6 8" opacity="0.85" />
    <!-- 餐盘 -->
    <g filter="url(#shadowH)">
      <circle cx="0" cy="0" r="230" fill="#FFFFFF" />
      <circle cx="0" cy="0" r="185" fill="#FAF6EF" />
      <circle cx="0" cy="0" r="180" fill="#FCFAF5" stroke="#EAE0D2" stroke-width="1.5" />
    </g>
    <!-- 墨绿餐盖弧 -->
    <path d="M -165 0 C -165 -95, -90 -170, 0 -170 C 90 -170, 165 -95, 165 0" 
          fill="none" 
          stroke="url(#forestH)" 
          stroke-width="18" 
          stroke-linecap="round" />
    <line x1="0" y1="-170" x2="0" y2="-205" stroke="url(#forestH)" stroke-width="8" stroke-linecap="round" />
    <circle cx="0" cy="-215" r="18" fill="url(#forestH)" />
    <circle cx="0" cy="-215" r="8" fill="#FFFDF9" />
    <!-- 核心微笑勾选 -->
    <path d="M -115 20 
             C -105 85, -55 123, 0 123 
             C 60 123, 115 70, 155 -25 
             L 175 -80" 
          fill="none" 
          stroke="url(#orangeH)" 
          stroke-width="32" 
          stroke-linecap="round" 
          stroke-linejoin="round"
          filter="url(#glowH)" />
    <!-- 勾尖节点 -->
    <circle cx="175" cy="-80" r="22" fill="url(#orangeH)" filter="url(#glowH)" />
    <circle cx="175" cy="-80" r="10" fill="#FFFFFF" />
    <!-- 卫星节点 -->
    <line x1="175" y1="-80" x2="240" y2="-125" stroke="#FF7520" stroke-width="3.5" stroke-dasharray="4 4" />
    <circle cx="245" cy="-129" r="15" fill="url(#forestH)" />
    <circle cx="245" cy="-129" r="6.5" fill="#FAF6EE" />
  </g>

  <!-- 中间优雅细分隔线 -->
  <line x1="440" y1="90" x2="440" y2="310" stroke="#DFD3C3" stroke-width="2" stroke-linecap="round" />

  <!-- 右侧品牌标准字与品牌体系 -->
  <g transform="translate(480, 145)">
    <!-- 品牌大字 -->
    <text x="0" y="70" 
          font-family="'PingFang SC', 'Microsoft YaHei', sans-serif" 
          font-size="88" 
          font-weight="900" 
          letter-spacing="16" 
          fill="#163E32">智味</text>
    
    <!-- AI 标牌徽章 -->
    <rect x="250" y="8" width="68" height="38" rx="10" fill="url(#orangeH)" filter="url(#glowH)" />
    <text x="284" y="34" 
          font-family="'Montserrat', -apple-system, sans-serif" 
          font-size="22" 
          font-weight="900" 
          fill="#FFFFFF" 
          text-anchor="middle">AI</text>

    <!-- 中文副标题 -->
    <text x="4" y="132" 
          font-family="'PingFang SC', 'Microsoft YaHei', sans-serif" 
          font-size="24" 
          font-weight="600" 
          letter-spacing="8" 
          fill="#6B5949">餐饮智能点菜系统</text>

    <!-- 英文副标题 -->
    <text x="6" y="170" 
          font-family="'Montserrat', 'Segoe UI', sans-serif" 
          font-size="15" 
          font-weight="700" 
          letter-spacing="5" 
          fill="#FF7520">SMART DINING · WARM SERVICE EXPERIENCE</text>
  </g>
</svg>
'''

with open(os.path.join(OUTPUT_DIR, "logo_master_plan_a.svg"), "w", encoding="utf-8") as f:
    f.write(svg_master)

with open(os.path.join(OUTPUT_DIR, "logo_service_plan_b.svg"), "w", encoding="utf-8") as f:
    f.write(svg_plan_b)

with open(os.path.join(OUTPUT_DIR, "logo_minimal_plan_c.svg"), "w", encoding="utf-8") as f:
    f.write(svg_plan_c)

with open(os.path.join(OUTPUT_DIR, "logo_horizontal_lockup.svg"), "w", encoding="utf-8") as f:
    f.write(svg_horizontal)

print("All 4 SVGs generated successfully!")