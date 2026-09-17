import os
import subprocess

OUTPUT_DIR = r"c:\Users\lenovo\Desktop\zncp\docs\branding"
ROOT_DIR = r"c:\Users\lenovo\Desktop\zncp"
EDGE_PATH = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"

# =========================================================================
# 方案 1: 【憨萌笑脸盘 · 眨眼好味道】 (Chubby Smiley Plate Mascot)
# 概念：把餐盘拟人化为一张元气满满的“大笑脸”，右眼调皮眨眼，嘴巴是饱满的勾选对勾！
# =========================================================================
svg_1 = '''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 800 800" width="800" height="800">
  <defs>
    <linearGradient id="bg1" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#FFFDF9" />
      <stop offset="100%" stop-color="#FAF4EA" />
    </linearGradient>
    <linearGradient id="orange1" x1="0%" y1="100%" x2="100%" y2="0%">
      <stop offset="0%" stop-color="#FF5500" />
      <stop offset="40%" stop-color="#FF7520" />
      <stop offset="100%" stop-color="#FFA843" />
    </linearGradient>
    <linearGradient id="green1" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#245847" />
      <stop offset="100%" stop-color="#143D30" />
    </linearGradient>
    <filter id="shadow1" x="-15%" y="-15%" width="130%" height="130%">
      <feDropShadow dx="0" dy="14" stdDeviation="18" flood-color="#553F2E" flood-opacity="0.10" />
    </filter>
  </defs>

  <rect width="800" height="800" rx="140" fill="url(#bg1)" />

  <!-- 环形烟火气微点 -->
  <circle cx="400" cy="355" r="275" fill="none" stroke="#E6D7C5" stroke-width="2.5" stroke-dasharray="6 10" opacity="0.75" />

  <!-- 1. 圆润餐盘底座 (饱满白瓷大盘) -->
  <g filter="url(#shadow1)">
    <!-- 浅咖色厚盘底边 -->
    <circle cx="400" cy="355" r="230" fill="#EFE5D6" />
    <circle cx="400" cy="355" r="224" fill="#FFFFFF" />
    <!-- 盘心内凹区域 -->
    <circle cx="400" cy="355" r="182" fill="#FCF9F2" stroke="#E8DAC8" stroke-width="2" />
  </g>

  <!-- 2. 墨绿餐盘沿装饰波浪（像荷叶边或餐巾，增加亲切感） -->
  <path d="M 235 355 C 235 260, 310 190, 400 190 C 490 190, 565 260, 565 355" 
        fill="none" 
        stroke="url(#green1)" 
        stroke-width="16" 
        stroke-linecap="round" />

  <!-- 3. 拟人化五官：左眼眯眯笑，右眼是智能节点与天线，腮红红扑扑 -->
  <!-- 左眼：开心的弯弯笑眼 (墨绿色) -->
  <path d="M 305 300 Q 330 275 355 300" fill="none" stroke="url(#green1)" stroke-width="12" stroke-linecap="round" />
  
  <!-- 右眼：眨眼的灵动智能节点 (暖橙色节点 + 眨眼星光) -->
  <circle cx="475" cy="290" r="18" fill="url(#orange1)" />
  <circle cx="475" cy="290" r="8" fill="#FFFFFF" />
  <!-- 智能连接小天线 -->
  <line x1="475" y1="272" x2="495" y2="235" stroke="#FF7520" stroke-width="4" stroke-dasharray="3 3" />
  <circle cx="498" cy="230" r="9" fill="url(#green1)" />

  <!-- 红扑扑的元气腮红 (浅咖/暖粉橙) -->
  <ellipse cx="270" cy="365" rx="24" ry="14" fill="#FF7520" opacity="0.25" />
  <ellipse cx="530" cy="365" rx="24" ry="14" fill="#FF7520" opacity="0.25" />

  <!-- 4. 核心超级大嘴巴：既是大笑脸，又是点菜勾选 (✓)！ -->
  <!-- 左起微微上扬，划过欢快大舌苔，右侧破盘冲天挑起成坚实勾选！ -->
  <path d="M 290 375 
           C 305 450, 355 480, 410 480 
           C 475 480, 530 420, 565 320 
           L 580 275" 
        fill="none" 
        stroke="url(#orange1)" 
        stroke-width="34" 
        stroke-linecap="round" 
        stroke-linejoin="round" />

  <!-- 勾尖终点智慧小饭粒/节点 -->
  <circle cx="580" cy="275" r="22" fill="url(#orange1)" />
  <circle cx="580" cy="275" r="10" fill="#FFFFFF" />

  <!-- 盘底捧着笑脸的温厚浅咖托弧 -->
  <path d="M 345 502 C 380 522, 425 522, 460 502" fill="none" stroke="#C4B09E" stroke-width="7" stroke-linecap="round" />

  <!-- 品牌文字 -->
  <g transform="translate(400, 665)" text-anchor="middle">
    <text font-family="'PingFang SC', 'Microsoft YaHei', sans-serif" font-size="64" font-weight="900" letter-spacing="14" fill="#143D30">智味</text>
    <text y="46" font-family="'PingFang SC', 'Microsoft YaHei', sans-serif" font-size="19" font-weight="700" letter-spacing="4" fill="#756150">笑口常开 · 智能点菜</text>
    <text y="74" font-family="'Montserrat', sans-serif" font-size="13" font-weight="700" letter-spacing="3" fill="#FF7520">SMILE &amp; SMART DINING</text>
  </g>
</svg>
'''

# =========================================================================
# 方案 2: 【热气腾腾 · 人间烟火碗】 (Steaming Warm Noodle/Rice Bowl)
# 概念：极接地气的经典粗陶大碗，碗身带着微笑，碗上蒸腾出三道“勾选”与“智能节点”热气！
# =========================================================================
svg_2 = '''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 800 800" width="800" height="800">
  <defs>
    <linearGradient id="bg2" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#FFFDF9" />
      <stop offset="100%" stop-color="#FAF5EC" />
    </linearGradient>
    <linearGradient id="orange2" x1="0%" y1="100%" x2="100%" y2="0%">
      <stop offset="0%" stop-color="#FF5500" />
      <stop offset="50%" stop-color="#FF7520" />
      <stop offset="100%" stop-color="#FFA843" />
    </linearGradient>
    <linearGradient id="green2" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#225845" />
      <stop offset="100%" stop-color="#123B2D" />
    </linearGradient>
    <filter id="shadow2" x="-15%" y="-15%" width="130%" height="130%">
      <feDropShadow dx="0" dy="16" stdDeviation="20" flood-color="#553F2E" flood-opacity="0.10" />
    </filter>
  </defs>

  <rect width="800" height="800" rx="140" fill="url(#bg2)" />

  <!-- 1. 蒸腾而上的美味热气 (三股热气，主热气化为潇洒的点菜大勾选与AI节点) -->
  <!-- 左热气 (墨绿柔和烟气) -->
  <path d="M 280 250 Q 260 210 285 170 Q 305 135 290 105" fill="none" stroke="url(#green2)" stroke-width="8" stroke-linecap="round" opacity="0.65" />
  <circle cx="290" cy="100" r="8" fill="url(#green2)" opacity="0.75" />

  <!-- 中热气：核心超级符号【勾选对勾 + 智能节点】 (暖橙发光) -->
  <path d="M 330 240 
           C 360 280, 400 280, 430 240 
           C 470 180, 520 120, 570 65" 
        fill="none" 
        stroke="url(#orange2)" 
        stroke-width="22" 
        stroke-linecap="round" />
  <!-- 顶端智能核心大节点 (像一颗饱满的智慧肉丸/香气节点) -->
  <circle cx="570" cy="65" r="20" fill="url(#orange2)" />
  <circle cx="570" cy="65" r="9" fill="#FFFFFF" />
  <!-- 卫星小光点 -->
  <circle cx="615" cy="45" r="10" fill="url(#green2)" />
  <line x1="570" y1="65" x2="615" y2="45" stroke="#FF7520" stroke-width="3" stroke-dasharray="3 3" />

  <!-- 右热气 (浅咖香气) -->
  <path d="M 480 230 Q 505 190 490 150 Q 475 120 495 90" fill="none" stroke="#C4B09E" stroke-width="7" stroke-linecap="round" opacity="0.75" />

  <!-- 2. 接地气的人间烟火碗/盘身 (圆润敦厚的碗盘轮廓) -->
  <g filter="url(#shadow2)">
    <!-- 碗底托架 -->
    <ellipse cx="400" cy="515" rx="90" ry="18" fill="#C4B09E" />

    <!-- 饱满陶碗外体 (墨绿与白瓷双层) -->
    <path d="M 180 320 
             C 180 470, 280 520, 400 520 
             C 520 520, 620 470, 620 320 
             Z" 
          fill="url(#green2)" />

    <!-- 碗沿白瓷包边（干净讲究） -->
    <ellipse cx="400" cy="320" rx="220" ry="36" fill="#FFFFFF" stroke="#EDE2D2" stroke-width="3" />
    <ellipse cx="400" cy="320" rx="195" ry="26" fill="#FAF5EB" />

    <!-- 碗身正面的【暖橙大笑脸】 (微笑轮廓) -->
    <path d="M 285 390 
             C 320 460, 480 460, 515 390" 
          fill="none" 
          stroke="url(#orange2)" 
          stroke-width="20" 
          stroke-linecap="round" />
    
    <!-- 碗身两枚喜庆的小圆酒窝/数据节点 -->
    <circle cx="280" cy="385" r="9" fill="url(#orange2)" />
    <circle cx="520" cy="385" r="9" fill="url(#orange2)" />
  </g>

  <!-- 品牌文字 -->
  <g transform="translate(400, 665)" text-anchor="middle">
    <text font-family="'PingFang SC', 'Microsoft YaHei', sans-serif" font-size="64" font-weight="900" letter-spacing="14" fill="#123B2D">智味</text>
    <text y="46" font-family="'PingFang SC', 'Microsoft YaHei', sans-serif" font-size="19" font-weight="700" letter-spacing="4" fill="#756150">热腾美味 · 随心而点</text>
    <text y="74" font-family="'Montserrat', sans-serif" font-size="13" font-weight="700" letter-spacing="3" fill="#FF7520">WARM TASTE · STEAMING FOOD</text>
  </g>
</svg>
'''

# =========================================================================
# 方案 3: 【可爱厨帽盘 · 贴心小掌柜】 (Little Chef Cap Mascot)
# 概念：一个戴着萌萌白厨师帽的小餐盘，帽子顶上有智能天线，盘里是一记标志性暖橙勾笑！
# =========================================================================
svg_3 = '''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 800 800" width="800" height="800">
  <defs>
    <linearGradient id="bg3" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#FFFDF9" />
      <stop offset="100%" stop-color="#FAF4EA" />
    </linearGradient>
    <linearGradient id="orange3" x1="0%" y1="100%" x2="100%" y2="0%">
      <stop offset="0%" stop-color="#FF5500" />
      <stop offset="50%" stop-color="#FF7520" />
      <stop offset="100%" stop-color="#FFA843" />
    </linearGradient>
    <linearGradient id="green3" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#245847" />
      <stop offset="100%" stop-color="#143D30" />
    </linearGradient>
    <filter id="shadow3" x="-15%" y="-15%" width="130%" height="130%">
      <feDropShadow dx="0" dy="14" stdDeviation="18" flood-color="#553F2E" flood-opacity="0.10" />
    </filter>
  </defs>

  <rect width="800" height="800" rx="140" fill="url(#bg3)" />

  <!-- 1. 俏皮可爱的白厨师帽 (戴在餐盘左上方，憨态可掬) -->
  <g transform="translate(340, 160)" filter="url(#shadow3)">
    <!-- 厨师帽泡泡蓬顶 -->
    <path d="M -90 10 
             C -130 -30, -100 -90, -40 -75 
             C -20 -120, 50 -120, 70 -75 
             C 120 -85, 140 -20, 100 15 
             Z" 
          fill="#FFFFFF" 
          stroke="#EAE0D0" 
          stroke-width="4" 
          stroke-linejoin="round" />
    <!-- 厨师帽底圈 -->
    <rect x="-85" y="10" width="180" height="34" rx="8" fill="#FAF5EB" stroke="#DFD2C0" stroke-width="2.5" />
    <!-- 厨师帽上暖橙色智能徽章 -->
    <circle cx="5" cy="27" r="9" fill="url(#orange3)" />
    <!-- 帽子顶上的智能小天线 -->
    <line x1="15" y1="-100" x2="25" y2="-135" stroke="url(#green3)" stroke-width="5" stroke-linecap="round" />
    <circle cx="28" cy="-142" r="12" fill="url(#orange3)" />
    <circle cx="28" cy="-142" r="5" fill="#FFFFFF" />
  </g>

  <!-- 2. 圆盘身躯 (干净白瓷圆盘) -->
  <g filter="url(#shadow3)">
    <circle cx="400" cy="380" r="215" fill="#FAF5EB" />
    <circle cx="400" cy="380" r="210" fill="#FFFFFF" stroke="#EFE5D6" stroke-width="3" />
    <circle cx="400" cy="380" r="170" fill="#FCFAF4" stroke="#E8DAC8" stroke-width="1.5" />
  </g>

  <!-- 墨绿领巾/盘缘装饰 (像小厨师的墨绿小领结) -->
  <path d="M 230 380 C 230 470, 310 545, 400 545 C 490 545, 570 470, 570 380" 
        fill="none" 
        stroke="url(#green3)" 
        stroke-width="12" 
        stroke-linecap="round" />
  <circle cx="400" cy="545" r="12" fill="url(#green3)" />

  <!-- 3. 核心大笑脸与点菜勾选 (充满治愈力的元气表情) -->
  <path d="M 285 365 
           C 295 440, 350 475, 405 475 
           C 465 475, 515 425, 550 340 
           L 575 285" 
        fill="none" 
        stroke="url(#orange3)" 
        stroke-width="32" 
        stroke-linecap="round" 
        stroke-linejoin="round" />

  <!-- 勾尖智能推荐节点 -->
  <circle cx="575" cy="285" r="20" fill="url(#orange3)" />
  <circle cx="575" cy="285" r="9" fill="#FFFFFF" />
  <!-- 美味星芒 -->
  <polygon points="620,250 625,265 640,270 625,275 620,290 615,275 600,270 615,265" fill="#FFA843" />

  <!-- 品牌文字 -->
  <g transform="translate(400, 665)" text-anchor="middle">
    <text font-family="'PingFang SC', 'Microsoft YaHei', sans-serif" font-size="64" font-weight="900" letter-spacing="14" fill="#143D30">智味</text>
    <text y="46" font-family="'PingFang SC', 'Microsoft YaHei', sans-serif" font-size="19" font-weight="700" letter-spacing="4" fill="#756150">大厨推荐 · 聪明懂味</text>
    <text y="74" font-family="'Montserrat', sans-serif" font-size="13" font-weight="700" letter-spacing="3" fill="#FF7520">CHEF AI · SMART ORDERING</text>
  </g>
</svg>
'''

# =========================================================================
# 方案 4: 【勺叉欢聚 · 勾选好菜】 (Friendly Spoon & Fork Dining Action)
# 概念：接地气的木勺与筷勺形态，与盘中美食交融成一抹欢快的橙色笑勾，
# 强调“开饭了！一勺一筷尽是美味”的餐饮现场感！
# =========================================================================
svg_4 = '''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 800 800" width="800" height="800">
  <defs>
    <linearGradient id="bg4" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#FFFDF9" />
      <stop offset="100%" stop-color="#FAF5EC" />
    </linearGradient>
    <linearGradient id="orange4" x1="0%" y1="100%" x2="100%" y2="0%">
      <stop offset="0%" stop-color="#FF5500" />
      <stop offset="50%" stop-color="#FF7520" />
      <stop offset="100%" stop-color="#FFA843" />
    </linearGradient>
    <linearGradient id="green4" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#245847" />
      <stop offset="100%" stop-color="#143D30" />
    </linearGradient>
    <linearGradient id="wood4" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#CBB7A2" />
      <stop offset="100%" stop-color="#998370" />
    </linearGradient>
    <filter id="shadow4" x="-15%" y="-15%" width="130%" height="130%">
      <feDropShadow dx="0" dy="14" stdDeviation="18" flood-color="#553F2E" flood-opacity="0.10" />
    </filter>
  </defs>

  <rect width="800" height="800" rx="140" fill="url(#bg4)" />

  <!-- 1. 干净圆盘底座 -->
  <g filter="url(#shadow4)">
    <circle cx="400" cy="355" r="230" fill="#FFFFFF" />
    <circle cx="400" cy="355" r="225" fill="none" stroke="#EFE5D6" stroke-width="3" />
    <!-- 盘内浅咖围圈 -->
    <circle cx="400" cy="355" r="185" fill="#FAF6EE" stroke="#E2D4C2" stroke-width="2" />
  </g>

  <!-- 墨绿盘边点缀 (新鲜罗勒叶片质感) -->
  <path d="M 230 355 C 230 260, 310 185, 400 185" fill="none" stroke="url(#green4)" stroke-width="14" stroke-linecap="round" />
  <circle cx="400" cy="185" r="12" fill="url(#green4)" />

  <!-- 2. 接地气的手作木勺 (轻搭在盘左侧，传递餐饮温度) -->
  <g transform="rotate(-25 310 320)">
    <ellipse cx="280" cy="270" rx="30" ry="42" fill="url(#wood4)" opacity="0.9" />
    <rect x="274" y="310" width="12" height="110" rx="6" fill="url(#wood4)" />
  </g>

  <!-- 3. 盘中欢快的【暖橙美味勾选 + 大微笑】 -->
  <!-- 就像木勺舀起一口金黄诱人的美味，拉出一道让人垂涎欲滴的笑弧勾选！ -->
  <path d="M 295 385 
           C 310 450, 360 485, 415 485 
           C 480 485, 535 425, 570 330 
           L 590 270" 
        fill="none" 
        stroke="url(#orange4)" 
        stroke-width="32" 
        stroke-linecap="round" 
        stroke-linejoin="round" />

  <!-- 勾尖挑起的美食小丸子 / 智能节点 -->
  <circle cx="590" cy="270" r="22" fill="url(#orange4)" />
  <circle cx="590" cy="270" r="10" fill="#FFFFFF" />

  <!-- 伴生智能节点小气泡 (连接推荐菜品) -->
  <line x1="590" y1="270" x2="650" y2="225" stroke="#FF7520" stroke-width="3.5" stroke-dasharray="4 4" />
  <circle cx="650" cy="225" r="14" fill="url(#green4)" />
  <circle cx="650" cy="225" r="6" fill="#FFFFFF" />

  <!-- 品牌文字 -->
  <g transform="translate(400, 665)" text-anchor="middle">
    <text font-family="'PingFang SC', 'Microsoft YaHei', sans-serif" font-size="64" font-weight="900" letter-spacing="14" fill="#143D30">智味</text>
    <text y="46" font-family="'PingFang SC', 'Microsoft YaHei', sans-serif" font-size="19" font-weight="700" letter-spacing="4" fill="#756150">一勺一筷 · 尽是好味</text>
    <text y="74" font-family="'Montserrat', sans-serif" font-size="13" font-weight="700" letter-spacing="3" fill="#FF7520">TASTY SPOON &amp; BOWL AI</text>
  </g>
</svg>
'''

# =========================================================================
# 方案 5: 【圆滚滚包点 · 蒸笼笑开颜】 (Chubby Dim Sum & Steamer Basket)
# 概念：极具中国市井餐饮亲和力的“小蒸笼与白嫩笑脸包子”！
# 蒸笼就是餐盘，包子折痕化为智能节点，包口开怀大笑并挑出点菜对勾！
# =========================================================================
svg_5 = '''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 800 800" width="800" height="800">
  <defs>
    <linearGradient id="bg5" x1="0%" y1="0%" x2="100%" y2="100%">
      <stop offset="0%" stop-color="#FFFDF9" />
      <stop offset="100%" stop-color="#FAF5EC" />
    </linearGradient>
    <linearGradient id="orange5" x1="0%" y1="100%" x2="100%" y2="0%">
      <stop offset="0%" stop-color="#FF5500" />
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
      <feDropShadow dx="0" dy="14" stdDeviation="18" flood-color="#553F2E" flood-opacity="0.10" />
    </filter>
  </defs>

  <rect width="800" height="800" rx="140" fill="url(#bg5)" />

  <!-- 1. 竹木蒸笼/大餐盘 (天然竹色浅咖，亲切朴实，接地气之王) -->
  <g filter="url(#shadow5)">
    <!-- 蒸笼外圈 -->
    <circle cx="400" cy="355" r="235" fill="url(#bamboo5)" />
    <!-- 蒸笼内嵌瓷托盘 -->
    <circle cx="400" cy="355" r="215" fill="#FFFFFF" stroke="#EFE4D6" stroke-width="3" />
    <circle cx="400" cy="355" r="180" fill="#FAF6EF" />
  </g>

  <!-- 墨绿竹编/青菜垫底弧线 (清爽解腻) -->
  <path d="M 230 355 C 230 460, 310 535, 400 535 C 490 535, 570 460, 570 355" 
        fill="none" 
        stroke="url(#green5)" 
        stroke-width="14" 
        stroke-linecap="round" />

  <!-- 2. 白白嫩嫩的笑脸包点/盘中美物 (极简饱满轮廓) -->
  <ellipse cx="400" cy="345" rx="150" ry="110" fill="#FFFFFF" stroke="#EAE0D0" stroke-width="2.5" />

  <!-- 包子顶部的三个智能节点蒸孔 (代表AI算法蒸腾出香气) -->
  <circle cx="360" cy="275" r="9" fill="url(#green5)" />
  <circle cx="400" cy="260" r="11" fill="url(#orange5)" />
  <circle cx="440" cy="275" r="9" fill="url(#green5)" />
  <line x1="360" y1="275" x2="400" y2="260" stroke="#C4B09E" stroke-width="2.5" stroke-dasharray="2 3" />
  <line x1="400" y1="260" x2="440" y2="275" stroke="#C4B09E" stroke-width="2.5" stroke-dasharray="2 3" />

  <!-- 两个元气小腮红 -->
  <circle cx="300" cy="350" r="14" fill="#FF7520" opacity="0.25" />
  <circle cx="500" cy="350" r="14" fill="#FF7520" opacity="0.25" />

  <!-- 3. 包子开怀笑嘴：大微笑 + 点菜勾选！ -->
  <path d="M 315 355 
           C 325 425, 365 455, 410 455 
           C 460 455, 505 410, 545 320 
           L 570 260" 
        fill="none" 
        stroke="url(#orange5)" 
        stroke-width="28" 
        stroke-linecap="round" 
        stroke-linejoin="round" />

  <!-- 勾尖小红点/智能灵感之光 -->
  <circle cx="570" cy="260" r="18" fill="url(#orange5)" />
  <circle cx="570" cy="260" r="8" fill="#FFFFFF" />

  <!-- 品牌文字 -->
  <g transform="translate(400, 665)" text-anchor="middle">
    <text font-family="'PingFang SC', 'Microsoft YaHei', sans-serif" font-size="64" font-weight="900" letter-spacing="14" fill="#143D30">智味</text>
    <text y="46" font-family="'PingFang SC', 'Microsoft YaHei', sans-serif" font-size="19" font-weight="700" letter-spacing="4" fill="#756150">热气腾腾 · 饱含心意</text>
    <text y="74" font-family="'Montserrat', sans-serif" font-size="13" font-weight="700" letter-spacing="3" fill="#FF7520">WARM DIM SUM · SMART FOOD</text>
  </g>
</svg>
'''

logos = [
    ("logo_grounded_1.svg", "logo_grounded_1.png", svg_1, "1_憨萌笑脸盘"),
    ("logo_grounded_2.svg", "logo_grounded_2.png", svg_2, "2_人间烟火碗"),
    ("logo_grounded_3.svg", "logo_grounded_3.png", svg_3, "3_可爱大厨帽"),
    ("logo_grounded_4.svg", "logo_grounded_4.png", svg_4, "4_勺叉欢聚勾"),
    ("logo_grounded_5.svg", "logo_grounded_5.png", svg_5, "5_蒸笼笑开颜")
]

for svg_name, png_name, svg_content, title in logos:
    svg_path = os.path.join(OUTPUT_DIR, svg_name)
    with open(svg_path, "w", encoding="utf-8") as f:
        f.write(svg_content)
    # Also save to root
    with open(os.path.join(ROOT_DIR, f"智味AI_接地气Logo_{title}.svg"), "w", encoding="utf-8") as f:
        f.write(svg_content)

print("5 grounded SVGs written!")