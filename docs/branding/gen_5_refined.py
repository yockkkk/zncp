import os
import subprocess

OUTPUT_DIR = r"c:\Users\lenovo\Desktop\zncp\docs\branding"
ROOT_DIR = r"c:\Users\lenovo\Desktop\zncp"
EDGE_PATH = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"

# =========================================================================
# 方案 1: 【元气笑盘 · 眨眼小智】
# 拟人化笑脸餐盘：头顶智能萌芽，眨眼微笑，腮红元气，嘴巴是利落的暖橙对勾！
# =========================================================================
svg_1 = '''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 800 800" width="800" height="800">
  <defs>
    <linearGradient id="bg1" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#FFFDF9" />
      <stop offset="100%" stop-color="#FAF4EA" />
    </linearGradient>
    <linearGradient id="orange1" x1="0%" y1="100%" x2="100%" y2="0%">
      <stop offset="0%" stop-color="#FF5000" />
      <stop offset="40%" stop-color="#FF7520" />
      <stop offset="100%" stop-color="#FFA43B" />
    </linearGradient>
    <linearGradient id="green1" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#245847" />
      <stop offset="100%" stop-color="#143D30" />
    </linearGradient>
    <filter id="shadow1" x="-15%" y="-15%" width="130%" height="130%">
      <feDropShadow dx="0" dy="16" stdDeviation="20" flood-color="#553F2E" flood-opacity="0.10" />
    </filter>
  </defs>

  <rect width="800" height="800" rx="140" fill="url(#bg1)" />

  <!-- 环形烟火氛围环 -->
  <circle cx="400" cy="355" r="275" fill="none" stroke="#E6D7C5" stroke-width="2.5" stroke-dasharray="6 10" opacity="0.75" />

  <!-- 1. 餐盘主体 (饱满大白盘 + 墨绿盘沿) -->
  <g filter="url(#shadow1)">
    <!-- 浅咖厚底盘 -->
    <circle cx="400" cy="355" r="230" fill="#ECE0D0" />
    <!-- 象牙白主盘身 -->
    <circle cx="400" cy="355" r="224" fill="#FFFFFF" />
    <!-- 墨绿精致盘沿圆弧 -->
    <circle cx="400" cy="355" r="218" fill="none" stroke="url(#green1)" stroke-width="12" />
    <!-- 盘内浅奶油心 -->
    <circle cx="400" cy="355" r="190" fill="#FAF6EE" />
  </g>

  <!-- 2. 头顶的 AI 智慧小萌芽 / 智能天线节点 -->
  <path d="M 400 137 Q 385 110 370 115 Q 375 90 400 95 Q 400 137 400 137 Z" fill="url(#green1)" />
  <line x1="400" y1="137" x2="425" y2="85" stroke="#FF7520" stroke-width="6" stroke-linecap="round" />
  <circle cx="430" cy="78" r="16" fill="url(#orange1)" />
  <circle cx="430" cy="78" r="7" fill="#FFFFFF" />

  <!-- 3. 拟人五官 (极具亲和力与喜感) -->
  <!-- 左眼：开怀大笑的弯弯月牙眼 (⌒) -->
  <path d="M 290 295 C 305 270, 340 270, 355 295" fill="none" stroke="url(#green1)" stroke-width="14" stroke-linecap="round" />

  <!-- 右眼：元气满满的眨眼圆睛 (●) + 高光星芒 -->
  <circle cx="485" cy="285" r="22" fill="url(#green1)" />
  <circle cx="478" cy="278" r="7" fill="#FFFFFF" />
  <circle cx="493" cy="292" r="3.5" fill="#FFFFFF" />
  <!-- 眨眼小睫毛 -->
  <line x1="510" y1="275" x2="525" y2="265" stroke="url(#green1)" stroke-width="5" stroke-linecap="round" />

  <!-- 两个元气暖橙红晕 (像刚吃完热饭红扑扑的脸庞) -->
  <ellipse cx="265" cy="360" rx="26" ry="16" fill="#FF7520" opacity="0.28" />
  <ellipse cx="535" cy="360" rx="26" ry="16" fill="#FF7520" opacity="0.28" />

  <!-- 4. 核心大嘴巴：大微笑 + 点菜勾选！ -->
  <path d="M 285 375 
           C 295 450, 350 482, 410 482 
           C 475 482, 530 425, 565 330 
           L 585 275" 
        fill="none" 
        stroke="url(#orange1)" 
        stroke-width="36" 
        stroke-linecap="round" 
        stroke-linejoin="round" />

  <!-- 勾尖核心节点 (点单成功的小欢喜) -->
  <circle cx="585" cy="275" r="22" fill="url(#orange1)" />
  <circle cx="585" cy="275" r="10" fill="#FFFFFF" />

  <!-- 品牌文字 -->
  <g transform="translate(400, 665)" text-anchor="middle">
    <text font-family="'PingFang SC', 'Microsoft YaHei', sans-serif" font-size="64" font-weight="900" letter-spacing="14" fill="#143D30">智味</text>
    <text y="46" font-family="'PingFang SC', 'Microsoft YaHei', sans-serif" font-size="19" font-weight="700" letter-spacing="4" fill="#756150">眨眼笑开颜 · 点菜真方便</text>
    <text y="74" font-family="'Montserrat', sans-serif" font-size="13" font-weight="700" letter-spacing="3" fill="#FF7520">SMILEY PLATE · SMART AI</text>
  </g>
</svg>
'''

# =========================================================================
# 方案 2: 【烟火大碗 · 热腾腾勾】
# 经典墨绿陶碗，碗腹带着敦厚笑意，碗口蒸腾起巨大的点菜对勾与美味热气！
# =========================================================================
svg_2 = '''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 800 800" width="800" height="800">
  <defs>
    <linearGradient id="bg2" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#FFFDF9" />
      <stop offset="100%" stop-color="#FAF5EC" />
    </linearGradient>
    <linearGradient id="orange2" x1="0%" y1="100%" x2="100%" y2="0%">
      <stop offset="0%" stop-color="#FF5000" />
      <stop offset="50%" stop-color="#FF7520" />
      <stop offset="100%" stop-color="#FFA843" />
    </linearGradient>
    <linearGradient id="green2" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#245847" />
      <stop offset="100%" stop-color="#143D30" />
    </linearGradient>
    <filter id="shadow2" x="-15%" y="-15%" width="130%" height="130%">
      <feDropShadow dx="0" dy="16" stdDeviation="20" flood-color="#553F2E" flood-opacity="0.12" />
    </filter>
  </defs>

  <rect width="800" height="800" rx="140" fill="url(#bg2)" />

  <!-- 1. 蒸腾而上的美味热气与点菜勾选 (✓) -->
  <!-- 左侧轻盈热气 -->
  <path d="M 270 270 Q 245 220 270 170 Q 295 125 280 85" fill="none" stroke="url(#green2)" stroke-width="9" stroke-linecap="round" opacity="0.6" />
  <circle cx="280" cy="80" r="8" fill="url(#green2)" opacity="0.7" />

  <!-- 中间核心超级热气：点菜大勾选 (✓) 与智能节点 -->
  <path d="M 335 250 
           C 365 305, 415 305, 450 250 
           C 490 190, 545 120, 595 55" 
        fill="none" 
        stroke="url(#orange2)" 
        stroke-width="26" 
        stroke-linecap="round" />
  <!-- 热气顶端的智能大肉丸/核心推荐节点 -->
  <circle cx="595" cy="55" r="22" fill="url(#orange2)" />
  <circle cx="595" cy="55" r="10" fill="#FFFFFF" />
  <line x1="595" y1="55" x2="645" y2="35" stroke="#FF7520" stroke-width="4" stroke-dasharray="4 4" />
  <circle cx="645" cy="35" r="12" fill="url(#green2)" />
  <circle cx="645" cy="35" r="5" fill="#FAF6EE" />

  <!-- 右侧浅咖香气 -->
  <path d="M 480 260 Q 510 210 495 160 Q 480 120 500 85" fill="none" stroke="#C4B09E" stroke-width="8" stroke-linecap="round" opacity="0.75" />

  <!-- 2. 人间烟火大碗 (圆润敦厚，墨绿主体 + 白瓷沿) -->
  <g filter="url(#shadow2)">
    <!-- 碗足 -->
    <ellipse cx="400" cy="525" rx="100" ry="18" fill="#BAA590" />
    <!-- 墨绿大碗腹部 -->
    <path d="M 170 330 
             C 170 480, 275 530, 400 530 
             C 525 530, 630 480, 630 330 
             Z" 
          fill="url(#green2)" />
    <!-- 碗沿白瓷包口 -->
    <ellipse cx="400" cy="330" rx="230" ry="38" fill="#FFFFFF" stroke="#EAE0D0" stroke-width="3" />
    <ellipse cx="400" cy="330" rx="205" ry="26" fill="#FAF5EC" />

    <!-- 碗身上的开怀大笑脸 (暖橙大圆弧) -->
    <path d="M 275 400 
             C 320 475, 480 475, 525 400" 
          fill="none" 
          stroke="url(#orange2)" 
          stroke-width="22" 
          stroke-linecap="round" />
    <!-- 碗身可爱小酒窝 -->
    <circle cx="270" cy="395" r="10" fill="url(#orange2)" />
    <circle cx="530" cy="395" r="10" fill="url(#orange2)" />
  </g>

  <!-- 品牌文字 -->
  <g transform="translate(400, 665)" text-anchor="middle">
    <text font-family="'PingFang SC', 'Microsoft YaHei', sans-serif" font-size="64" font-weight="900" letter-spacing="14" fill="#143D30">智味</text>
    <text y="46" font-family="'PingFang SC', 'Microsoft YaHei', sans-serif" font-size="19" font-weight="700" letter-spacing="4" fill="#756150">热腾腾的一碗 · 懂你的人间滋味</text>
    <text y="74" font-family="'Montserrat', sans-serif" font-size="13" font-weight="700" letter-spacing="3" fill="#FF7520">WARM BOWL · HEARTY TASTE</text>
  </g>
</svg>
'''

# =========================================================================
# 方案 3: 【掌勺小厨神 · 戴白帽的智味】
# 盘身化为可爱小主厨，头戴蓬松白厨帽，帽檐镶嵌橙色智能星徽，盘内开怀大笑！
# =========================================================================
svg_3 = '''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 800 800" width="800" height="800">
  <defs>
    <linearGradient id="bg3" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#FFFDF9" />
      <stop offset="100%" stop-color="#FAF4EA" />
    </linearGradient>
    <linearGradient id="orange3" x1="0%" y1="100%" x2="100%" y2="0%">
      <stop offset="0%" stop-color="#FF5000" />
      <stop offset="50%" stop-color="#FF7520" />
      <stop offset="100%" stop-color="#FFA843" />
    </linearGradient>
    <linearGradient id="green3" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#245847" />
      <stop offset="100%" stop-color="#143D30" />
    </linearGradient>
    <filter id="shadow3" x="-15%" y="-15%" width="130%" height="130%">
      <feDropShadow dx="0" dy="16" stdDeviation="20" flood-color="#553F2E" flood-opacity="0.10" />
    </filter>
  </defs>

  <rect width="800" height="800" rx="140" fill="url(#bg3)" />

  <!-- 1. 蓬松可爱的大厨帽 (戴在盘子上方偏左) -->
  <g transform="translate(350, 150)" filter="url(#shadow3)">
    <!-- 厨师帽三个云朵大褶皱 -->
    <path d="M -110 30 
             C -150 -20, -110 -90, -45 -70 
             C -25 -130, 55 -130, 75 -70 
             C 130 -85, 160 -10, 115 30 
             Z" 
          fill="#FFFFFF" 
          stroke="#E8DAC8" 
          stroke-width="5" 
          stroke-linejoin="round" />
    <!-- 厨师帽底带 (奶油白) -->
    <rect x="-105" y="25" width="220" height="38" rx="10" fill="#FAF5EB" stroke="#DFD2C0" stroke-width="3" />
    <!-- 帽檐中央的智能推荐勋章 -->
    <circle cx="5" cy="44" r="11" fill="url(#orange3)" />
    <circle cx="5" cy="44" r="5" fill="#FFFFFF" />
    <!-- 帽子顶端的智慧天线与小星光 -->
    <line x1="15" y1="-105" x2="25" y2="-140" stroke="url(#green3)" stroke-width="6" stroke-linecap="round" />
    <circle cx="28" cy="-148" r="14" fill="url(#orange3)" />
    <circle cx="28" cy="-148" r="6" fill="#FFFFFF" />
  </g>

  <!-- 2. 圆盘身躯 (干净白瓷大圆盘 + 墨绿小领结托底) -->
  <g filter="url(#shadow3)">
    <circle cx="400" cy="385" r="215" fill="#FFFFFF" stroke="#ECE2D2" stroke-width="3.5" />
    <circle cx="400" cy="385" r="175" fill="#FAF6EE" />
  </g>

  <!-- 墨绿小围巾/托盘底弧 -->
  <path d="M 235 385 C 235 480, 310 550, 400 550 C 490 550, 565 480, 565 385" 
        fill="none" 
        stroke="url(#green3)" 
        stroke-width="14" 
        stroke-linecap="round" />
  <circle cx="400" cy="550" r="13" fill="url(#green3)" />

  <!-- 3. 盘中核心：微笑大圆弧 + 点单对勾！ -->
  <path d="M 285 370 
           C 295 445, 350 480, 405 480 
           C 465 480, 515 430, 555 340 
           L 580 280" 
        fill="none" 
        stroke="url(#orange3)" 
        stroke-width="34" 
        stroke-linecap="round" 
        stroke-linejoin="round" />

  <!-- 勾尖智能推荐节点 -->
  <circle cx="580" cy="280" r="22" fill="url(#orange3)" />
  <circle cx="580" cy="280" r="10" fill="#FFFFFF" />
  
  <!-- 厨神美味闪光 -->
  <path d="M 625 245 Q 635 245 635 235 Q 635 245 645 245 Q 635 245 635 255 Q 635 245 625 245 Z" fill="#FFA43B" />

  <!-- 品牌文字 -->
  <g transform="translate(400, 665)" text-anchor="middle">
    <text font-family="'PingFang SC', 'Microsoft YaHei', sans-serif" font-size="64" font-weight="900" letter-spacing="14" fill="#143D30">智味</text>
    <text y="46" font-family="'PingFang SC', 'Microsoft YaHei', sans-serif" font-size="19" font-weight="700" letter-spacing="4" fill="#756150">有大厨手艺 · 更有贴心算力</text>
    <text y="74" font-family="'Montserrat', sans-serif" font-size="13" font-weight="700" letter-spacing="3" fill="#FF7520">CHEF AI · SMART ORDERING</text>
  </g>
</svg>
'''

# =========================================================================
# 方案 4: 【筷动美味 · 夹起顺心勾】
# 接地气的木筷夹起一缕金黄诱人的美味笑勾，顶端连着智能好滋味！
# =========================================================================
svg_4 = '''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 800 800" width="800" height="800">
  <defs>
    <linearGradient id="bg4" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#FFFDF9" />
      <stop offset="100%" stop-color="#FAF5EC" />
    </linearGradient>
    <linearGradient id="orange4" x1="0%" y1="100%" x2="100%" y2="0%">
      <stop offset="0%" stop-color="#FF5000" />
      <stop offset="50%" stop-color="#FF7520" />
      <stop offset="100%" stop-color="#FFA843" />
    </linearGradient>
    <linearGradient id="green4" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#245847" />
      <stop offset="100%" stop-color="#143D30" />
    </linearGradient>
    <linearGradient id="wood4" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#B8A490" />
      <stop offset="100%" stop-color="#8F7A66" />
    </linearGradient>
    <filter id="shadow4" x="-15%" y="-15%" width="130%" height="130%">
      <feDropShadow dx="0" dy="16" stdDeviation="20" flood-color="#553F2E" flood-opacity="0.10" />
    </filter>
  </defs>

  <rect width="800" height="800" rx="140" fill="url(#bg4)" />

  <!-- 1. 圆润餐盘底座 (象牙白瓷盘 + 墨绿盘边) -->
  <g filter="url(#shadow4)">
    <circle cx="400" cy="355" r="230" fill="#FFFFFF" />
    <circle cx="400" cy="355" r="226" fill="none" stroke="#EDE2D2" stroke-width="3" />
    <circle cx="400" cy="355" r="185" fill="#FAF6EF" />
    <!-- 墨绿清爽下盘缘 -->
    <path d="M 230 355 C 230 450, 310 525, 400 525 C 490 525, 570 450, 570 355" 
          fill="none" 
          stroke="url(#green4)" 
          stroke-width="12" 
          stroke-linecap="round" />
  </g>

  <!-- 2. 一双温润木筷 (左上方斜切而下，极具烟火开饭现场感) -->
  <g>
    <!-- 第一支木筷 -->
    <path d="M 200 160 L 320 350" stroke="url(#wood4)" stroke-width="13" stroke-linecap="round" />
    <!-- 第二支木筷 -->
    <path d="M 225 150 L 335 345" stroke="url(#wood4)" stroke-width="11" stroke-linecap="round" />
  </g>

  <!-- 3. 木筷夹起金黄灿烂的【美味笑弧对勾】 -->
  <!-- 从筷尖顺势滑落盘心，挑起一个大大的开心微笑与利落勾选！ -->
  <path d="M 320 350 
           C 325 435, 365 475, 415 475 
           C 475 475, 530 420, 565 330 
           L 585 270" 
        fill="none" 
        stroke="url(#orange4)" 
        stroke-width="32" 
        stroke-linecap="round" 
        stroke-linejoin="round" />

  <!-- 筷尖挑起的智能美食小丸子 / AI 核心节点 -->
  <circle cx="585" cy="270" r="22" fill="url(#orange4)" />
  <circle cx="585" cy="270" r="10" fill="#FFFFFF" />

  <!-- 智能口味微星 -->
  <line x1="585" y1="270" x2="645" y2="225" stroke="#FF7520" stroke-width="3.5" stroke-dasharray="4 4" />
  <circle cx="645" cy="225" r="13" fill="url(#green4)" />
  <circle cx="645" cy="225" r="6" fill="#FAF6EE" />

  <!-- 品牌文字 -->
  <g transform="translate(400, 665)" text-anchor="middle">
    <text font-family="'PingFang SC', 'Microsoft YaHei', sans-serif" font-size="64" font-weight="900" letter-spacing="14" fill="#143D30">智味</text>
    <text y="46" font-family="'PingFang SC', 'Microsoft YaHei', sans-serif" font-size="19" font-weight="700" letter-spacing="4" fill="#756150">筷动心动 · 点你想吃</text>
    <text y="74" font-family="'Montserrat', sans-serif" font-size="13" font-weight="700" letter-spacing="3" fill="#FF7520">CHOPSTICKS &amp; BOWL · SMART FOOD</text>
  </g>
</svg>
'''

# =========================================================================
# 方案 5: 【竹笼热包 · 满嘴笑开花】
# 接地气老少皆宜的“小蒸笼与笑眯眯的包子/点心”！包顶是智能节点，包嘴是暖橙对勾！
# =========================================================================
svg_5 = '''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 800 800" width="800" height="800">
  <defs>
    <linearGradient id="bg5" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#FFFDF9" />
      <stop offset="100%" stop-color="#FAF5EC" />
    </linearGradient>
    <linearGradient id="orange5" x1="0%" y1="100%" x2="100%" y2="0%">
      <stop offset="0%" stop-color="#FF5000" />
      <stop offset="50%" stop-color="#FF7520" />
      <stop offset="100%" stop-color="#FFA843" />
    </linearGradient>
    <linearGradient id="green5" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#245847" />
      <stop offset="100%" stop-color="#143D30" />
    </linearGradient>
    <linearGradient id="bamboo5" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#DDCFBE" />
      <stop offset="100%" stop-color="#BAA590" />
    </linearGradient>
    <filter id="shadow5" x="-15%" y="-15%" width="130%" height="130%">
      <feDropShadow dx="0" dy="16" stdDeviation="20" flood-color="#553F2E" flood-opacity="0.10" />
    </filter>
  </defs>

  <rect width="800" height="800" rx="140" fill="url(#bg5)" />

  <!-- 1. 竹制蒸笼底盘 (最地道的生活质感) -->
  <g filter="url(#shadow5)">
    <!-- 蒸笼外圈竹篾 -->
    <circle cx="400" cy="355" r="236" fill="url(#bamboo5)" />
    <!-- 蒸笼内嵌白瓷盘 -->
    <circle cx="400" cy="355" r="218" fill="#FFFFFF" stroke="#EAE0D0" stroke-width="3" />
    <circle cx="400" cy="355" r="185" fill="#FAF6EE" />
  </g>

  <!-- 蒸笼底下的新鲜小绿叶垫衬 -->
  <path d="M 230 355 C 230 455, 310 530, 400 530 C 490 530, 570 455, 570 355" 
        fill="none" 
        stroke="url(#green5)" 
        stroke-width="14" 
        stroke-linecap="round" />

  <!-- 2. 白白嫩嫩的笑眯眯小包子/点心 -->
  <!-- 包子饱满轮廓 -->
  <g filter="url(#shadow5)">
    <path d="M 260 380 
             C 250 280, 320 230, 400 230 
             C 480 230, 550 280, 540 380 
             C 535 440, 265 440, 260 380 Z" 
          fill="#FFFFFF" 
          stroke="#EAE0D0" 
          stroke-width="3" />
  </g>

  <!-- 包子头顶的智能节点褶皱 (3枚小数据节点，代表AI正在为美味加热) -->
  <circle cx="360" cy="245" r="9" fill="url(#green5)" />
  <circle cx="400" cy="235" r="11" fill="url(#orange5)" />
  <circle cx="440" cy="245" r="9" fill="url(#green5)" />
  <line x1="360" y1="245" x2="400" y2="235" stroke="#CBB7A2" stroke-width="2.5" stroke-dasharray="2 3" />
  <line x1="400" y1="235" x2="440" y2="245" stroke="#CBB7A2" stroke-width="2.5" stroke-dasharray="2 3" />

  <!-- 拟人笑眼 (眯成一条缝的幸福笑意) -->
  <path d="M 310 300 Q 330 285 350 300" fill="none" stroke="url(#green5)" stroke-width="7" stroke-linecap="round" />
  <path d="M 450 300 Q 470 285 490 300" fill="none" stroke="url(#green5)" stroke-width="7" stroke-linecap="round" />

  <!-- 粉嘟嘟的小腮红 -->
  <circle cx="295" cy="340" r="15" fill="#FF7520" opacity="0.25" />
  <circle cx="505" cy="340" r="15" fill="#FF7520" opacity="0.25" />

  <!-- 3. 包子开怀大笑的【暖橙勾选大嘴巴】 -->
  <path d="M 320 345 
           C 330 420, 370 445, 410 445 
           C 460 445, 505 400, 540 320 
           L 565 265" 
        fill="none" 
        stroke="url(#orange5)" 
        stroke-width="28" 
        stroke-linecap="round" 
        stroke-linejoin="round" />

  <!-- 勾尖挑起的美味蒸气小珍珠/节点 -->
  <circle cx="565" cy="265" r="18" fill="url(#orange5)" />
  <circle cx="565" cy="265" r="8" fill="#FFFFFF" />

  <!-- 品牌文字 -->
  <g transform="translate(400, 665)" text-anchor="middle">
    <text font-family="'PingFang SC', 'Microsoft YaHei', sans-serif" font-size="64" font-weight="900" letter-spacing="14" fill="#143D30">智味</text>
    <text y="46" font-family="'PingFang SC', 'Microsoft YaHei', sans-serif" font-size="19" font-weight="700" letter-spacing="4" fill="#756150">皮薄馅靓热气足 · 智能点单笑开颜</text>
    <text y="74" font-family="'Montserrat', sans-serif" font-size="13" font-weight="700" letter-spacing="3" fill="#FF7520">WARM STEAMER · TASTY AI</text>
  </g>
</svg>
'''

logos = [
    ("logo_grounded_1.svg", "logo_grounded_1.png", svg_1, "1_元气笑盘小智"),
    ("logo_grounded_2.svg", "logo_grounded_2.png", svg_2, "2_烟火大碗热勾"),
    ("logo_grounded_3.svg", "logo_grounded_3.png", svg_3, "3_掌勺小厨神"),
    ("logo_grounded_4.svg", "logo_grounded_4.png", svg_4, "4_筷动美味笑勾"),
    ("logo_grounded_5.svg", "logo_grounded_5.png", svg_5, "5_竹笼热包笑开颜")
]

for svg_name, png_name, svg_content, title in logos:
    svg_path = os.path.join(OUTPUT_DIR, svg_name)
    with open(svg_path, "w", encoding="utf-8") as f:
        f.write(svg_content)
    with open(os.path.join(ROOT_DIR, f"智味AI_接地气_{title}.svg"), "w", encoding="utf-8") as f:
        f.write(svg_content)

print("5 Refined Grounded SVGs generated.")