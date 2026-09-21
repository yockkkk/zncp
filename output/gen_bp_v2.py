# -*- coding: utf-8 -*-
"""智味AI 商业计划书 V2.0 —— 按项目真实状态同步 + 品牌色体系（柿暖金橙/罗勒墨绿）。"""
import os
from docx import Document
from docx.shared import Pt, RGBColor, Cm
from docx.enum.text import WD_ALIGN_PARAGRAPH, WD_LINE_SPACING
from docx.enum.table import WD_TABLE_ALIGNMENT
from docx.oxml.ns import qn
from docx.oxml import OxmlElement

# ---------- 品牌色 ----------
ORANGE = "FF7520"   # 柿暖金橙 · 主品牌色
GREEN  = "163E32"   # 罗勒墨绿 · 品质辅色
CREAM  = "FAF5EC"   # 燕麦奶白 · 温馨底色
LATTE  = "9E8A78"   # 拿铁流咖 · 调和色
GREY   = "6B6B6B"
FONT   = "Microsoft YaHei"

LOGO_CANDIDATES = [
    r"C:\Users\lenovo\Desktop\zncp\docs\branding\logo_grounded_1.png",
    r"C:\Users\lenovo\Desktop\zncp\docs\branding\logo_grounded_2.png",
]
LOGO = next((p for p in LOGO_CANDIDATES if os.path.exists(p)), None)

doc = Document()

def set_ea(el_rpr, name=FONT):
    rf = el_rpr.find(qn('w:rFonts'))
    if rf is None:
        rf = OxmlElement('w:rFonts'); el_rpr.append(rf)
    for a in ('w:ascii', 'w:hAnsi', 'w:eastAsia', 'w:cs'):
        rf.set(qn(a), name)

normal = doc.styles['Normal']
normal.font.name = FONT; normal.font.size = Pt(11)
set_ea(normal.element.get_or_add_rPr())
normal.paragraph_format.line_spacing_rule = WD_LINE_SPACING.ONE_POINT_FIVE
normal.paragraph_format.space_after = Pt(6)

for s in doc.sections:
    s.top_margin = Cm(2.4); s.bottom_margin = Cm(2.2)
    s.left_margin = Cm(2.6); s.right_margin = Cm(2.6)

for lvl, sz, color in [(1, 18, GREEN), (2, 14, GREEN), (3, 12.5, ORANGE)]:
    st = doc.styles[f'Heading {lvl}']
    st.font.name = FONT; st.font.size = Pt(sz); st.font.bold = True
    st.font.color.rgb = RGBColor.from_string(color)
    set_ea(st.element.get_or_add_rPr())
    st.paragraph_format.space_before = Pt(14 if lvl == 1 else 10)
    st.paragraph_format.space_after = Pt(8 if lvl == 1 else 6)

def body(text, size=11, bold=False, color=None, align=None, after=6, before=0, indent=True):
    p = doc.add_paragraph()
    if align: p.alignment = align
    p.paragraph_format.space_after = Pt(after); p.paragraph_format.space_before = Pt(before)
    if indent: p.paragraph_format.first_line_indent = Pt(size * 2)
    r = p.add_run(text)
    r.font.name = FONT; r.font.size = Pt(size); r.font.bold = bold
    set_ea(r._element.get_or_add_rPr())
    if color: r.font.color.rgb = RGBColor.from_string(color)
    return p

def bullet(text, size=11):
    p = doc.add_paragraph(style='List Bullet')
    p.paragraph_format.space_after = Pt(3)
    r = p.add_run(text)
    r.font.name = FONT; r.font.size = Pt(size)
    set_ea(r._element.get_or_add_rPr())
    return p

def h1(t):
    p = doc.add_heading(t, level=1)
    p.paragraph_format.page_break_before = True
    return p
def h2(t): return doc.add_heading(t, level=2)
def h3(t): return doc.add_heading(t, level=3)

def shade(cell, fill):
    tcPr = cell._tc.get_or_add_tcPr()
    shd = OxmlElement('w:shd')
    shd.set(qn('w:val'), 'clear'); shd.set(qn('w:color'), 'auto'); shd.set(qn('w:fill'), fill)
    tcPr.append(shd)

def set_cell(cell, text, bold=False, white=False, size=10.5, align=None):
    cell.text = ''
    p = cell.paragraphs[0]
    if align: p.alignment = align
    p.paragraph_format.space_after = Pt(2); p.paragraph_format.space_before = Pt(2)
    r = p.add_run(text)
    r.font.name = FONT; r.font.size = Pt(size); r.font.bold = bold
    set_ea(r._element.get_or_add_rPr())
    if white: r.font.color.rgb = RGBColor.from_string("FFFFFF")

def make_table(headers, rows, widths=None):
    t = doc.add_table(rows=1, cols=len(headers))
    t.style = 'Table Grid'; t.alignment = WD_TABLE_ALIGNMENT.CENTER
    for i, htext in enumerate(headers):
        c = t.rows[0].cells[i]; shade(c, GREEN)
        set_cell(c, htext, bold=True, white=True, align=WD_ALIGN_PARAGRAPH.CENTER)
    for ri, row in enumerate(rows):
        cells = t.add_row().cells
        for i, val in enumerate(row):
            set_cell(cells[i], val)
            if ri % 2 == 1: shade(cells[i], CREAM)
    if widths:
        for i, w in enumerate(widths):
            for row in t.rows: row.cells[i].width = Cm(w)
    doc.add_paragraph().paragraph_format.space_after = Pt(2)
    return t

def add_toc():
    p = doc.add_paragraph(); run = p.add_run()
    f1 = OxmlElement('w:fldChar'); f1.set(qn('w:fldCharType'), 'begin')
    it = OxmlElement('w:instrText'); it.set(qn('xml:space'), 'preserve')
    it.text = 'TOC \\o "1-3" \\h \\z \\u'
    f2 = OxmlElement('w:fldChar'); f2.set(qn('w:fldCharType'), 'separate')
    run._r.append(f1); run._r.append(it); run._r.append(f2)
    ph = p.add_run('【请在 Word 中右键此处 →“更新域”自动生成带页码目录】')
    ph.font.name = FONT; ph.font.size = Pt(10.5); ph.font.color.rgb = RGBColor.from_string(GREY)
    set_ea(ph._element.get_or_add_rPr())
    end = OxmlElement('w:fldChar'); end.set(qn('w:fldCharType'), 'end')
    p.add_run()._r.append(end)

def add_footer_pagenum():
    for sec in doc.sections:
        fp = sec.footer.paragraphs[0]; fp.alignment = WD_ALIGN_PARAGRAPH.CENTER
        r = fp.add_run(); r.font.name = FONT; r.font.size = Pt(9)
        f1 = OxmlElement('w:fldChar'); f1.set(qn('w:fldCharType'), 'begin')
        it = OxmlElement('w:instrText'); it.set(qn('xml:space'), 'preserve'); it.text = 'PAGE'
        f2 = OxmlElement('w:fldChar'); f2.set(qn('w:fldCharType'), 'end')
        r._r.append(f1); r._r.append(it); r._r.append(f2)

def cover_line(text, size, bold, color, after, before=0):
    p = doc.add_paragraph(); p.alignment = WD_ALIGN_PARAGRAPH.CENTER
    p.paragraph_format.line_spacing_rule = WD_LINE_SPACING.SINGLE
    p.paragraph_format.space_after = Pt(after); p.paragraph_format.space_before = Pt(before)
    r = p.add_run(text); r.font.name = FONT; r.font.size = Pt(size); r.font.bold = bold
    set_ea(r._element.get_or_add_rPr())
    if color: r.font.color.rgb = RGBColor.from_string(color)
    return p

# ================= 封面 =================
sp = doc.add_paragraph(); sp.paragraph_format.space_before = Pt(10)
sp.paragraph_format.line_spacing_rule = WD_LINE_SPACING.SINGLE
if LOGO:
    lp = doc.add_paragraph(); lp.alignment = WD_ALIGN_PARAGRAPH.CENTER
    lp.paragraph_format.space_after = Pt(10)
    lp.paragraph_format.line_spacing_rule = WD_LINE_SPACING.SINGLE
    lp.add_run().add_picture(LOGO, width=Cm(6.0))
cover_line("智 味 AI", 34, True, GREEN, 4)
cover_line("多智能体协同的智慧餐饮点餐推荐平台", 15, False, LATTE, 6)
cover_line("商 业 计 划 书", 28, True, ORANGE, 34)
cover_line("项目名称：智味AI——多智能体协同的智慧餐饮点餐推荐系统", 13, True, "000000", 8)
cover_line("项目负责人：杨　俊", 13, True, "000000", 8)
cover_line("团队成员：王西霞　王晨皓", 13, True, "000000", 8)
cover_line("所在院校：衡阳师范学院 · 软件工程专业", 13, True, "000000", 8)
cover_line("指导教师：焦　铬　教授", 13, True, "000000", 8)
cover_line("撰写日期：2026 年 9 月", 13, True, "000000", 30)
cover_line("【内部资料 · 仅供参考】", 11, False, GREY, 0)

# ================= 保密声明 =================
_p = cover_line("保 密 声 明", 18, True, GREEN, 16, before=30)
_p.paragraph_format.page_break_before = True
body("本商业计划书包含智味AI创业团队的商业机密与技术方案，仅供本次创新创业大赛评审、投资评估及合作洽谈使用。未经团队书面许可，任何单位和个人不得复制、传播或向第三方披露本文档的全部或部分内容。")
body("本文档中涉及的市场数据、财务预测与发展规划仅用于商业计划评估目的，属于前瞻性描述，不构成任何形式的投资建议或收益承诺。收到本文档即视为同意上述保密约定。")

# ================= 目录 =================
_p = cover_line("目　录", 18, True, GREEN, 12, before=10)
_p.paragraph_format.page_break_before = True
add_toc()

# ================= 第一章 =================
h1("第一章　项目概述")
h2("▎ 1.1 项目简介")
body("智味AI 是一套面向线下餐饮堂食场景的多智能体（Multi-Agent）协同智慧点餐推荐系统。顾客到店后扫描桌码即可进入本桌就餐会话，自主点菜、用语音或标签召唤 AI 智能配餐，并在同一页面完成多批次点餐与结账买单；服务员通过小程序工作台实时接单、上菜、监控全店餐桌状态；店主在 Web 管理后台掌握经营数据、菜品与桌台配置，并追溯每一单推荐的来龙去脉。三端共用一套后端，形成“顾客—服务员—店主”数据闭环的餐厅数字化经营平台。")
body("系统的技术内核是一条多智能体推荐管线：由语音理解、场景感知、用户画像、菜品匹配、智能排序、话术生成共 6 个智能体构成，依据输入条件动态编排——标签或语音点餐走“画像→匹配→排序（内含话术）”主干，上传现场照片时自动叠加场景感知智能体。它融合多模态大模型与向量数据库检索，综合整桌人数、预算、口味偏好、忌口、过敏源与慢性疾病，生成兼顾安全与美味的配餐方案，并自动规避清真、海鲜过敏、糖尿病、痛风、高血压等风险菜品。")
body("与仅提供电子菜单的传统扫码点餐不同，智味AI 实现了从“被动展示”到“主动智能推荐”的跨越：对顾客，降低点餐决策成本并保障用餐安全；对商家，通过高毛利菜品隐性重排、顾客长期口味记忆与实时营收看板，提升客单价与复购率。系统已具备生产级工程能力——模型故障优雅降级、订单并发防抢单、库存与营收时机对齐、桌台与订单状态强一致性闭环。")

h2("▎ 1.2 创业背景")
body("餐饮是与民生联系最紧密的万亿级行业。扫码点餐已在国内堂食场景全面普及，完成了消费者的基础数字化教育；但绝大多数系统仍停留在“电子菜单＋下单收银”阶段，存在以下痛点：")
bullet("多人聚餐口味难协调：一桌人辣度、荤素、地域口味各异，点菜全凭“谁声音大听谁的”，易踩雷；")
bullet("食品安全靠人工记忆：忌口、过敏、慢病（糖尿病/痛风/高血压）与清真、素食等硬性要求依赖服务员经验口头把关，存在安全与合规风险；")
bullet("推荐能力依赖“老师傅”：优秀服务员的搭配与推荐经验难以标准化，无法复制到每一张餐桌；")
bullet("高毛利菜卖不动：菜单同质化，缺乏基于毛利与偏好的智能引导，客单价提升乏力；")
bullet("经营数据是“黑箱”：推荐是否被采纳、哪些菜受欢迎、每位员工贡献多少营业额，缺乏可量化沉淀。")
body("与此同时，大语言模型、多模态理解与向量检索技术已成熟到可工程化落地。我们判断，扫码点餐之后的下一个价值高地是“智能推荐”。因此团队打造智味AI，用多智能体工作流把“最适合这一桌人”的配餐能力，装进每一家餐厅。")

h2("▎ 1.3 项目目标")
make_table(
    ["时间", "阶段", "关键目标"],
    [["2026", "产品打磨", "完成生产级系统迭代，落地首批种子门店"],
     ["2027", "区域验证", "在湖南及华中区域规模化推广，跑通商业闭环"],
     ["2028", "标准化SaaS", "沉淀标准化SaaS产品与行业模板，跨区域复制"],
     ["2029", "生态发展", "打造连锁与供应链协同的智慧餐饮数据生态"]],
    widths=[2.5, 3.5, 9])
h3("短期目标（1 年）")
bullet("完成智味AI 生产级系统打磨（高可用、并发安全、数据一致性）；")
bullet("落地 30~50 家种子餐厅，验证客单价与采纳率提升效果；")
bullet("形成正餐、火锅、团餐等典型场景的标准化交付流程。")
h3("中期目标（2~3 年）")
bullet("推出标准化SaaS 订阅产品，服务门店数达千家量级；")
bullet("完善多行业配餐知识库与安全规则库，建立品牌口碑；")
bullet("实现规模化、可复制的营收增长与正向现金流。")
h3("长期目标")
body("成为区域内领先、具备全国复制能力的“AI+餐饮”智能推荐与数字化经营服务商，推动餐饮行业从“数字化点餐”迈向“智能化经营”。")

# ================= 第二章 =================
h1("第二章　市场分析")
h2("▎ 2.1 行业背景")
body("餐饮业是中国规模最大、韧性最强的消费市场之一。据国家统计局数据，2024 年全国餐饮收入约 5.6 万亿元并保持稳健增长。全国餐饮门店以百万计，其中中小连锁与单店占据绝大多数，是数字化服务的核心客群。")
body("经过外卖平台与扫码点餐的多年培育，餐饮业的“交易数字化”已较为普及，但“经营智能化”仍处早期：多数商家缺乏对顾客偏好、菜品结构与员工绩效的数据洞察，AI 在点餐推荐环节的渗透率极低。这既说明痛点真实存在，也意味着巨大的增量空间。")

h2("▎ 2.2 市场机会")
bullet("① 扫码点餐已完成市场教育，商家与顾客对“扫码—选菜”的心智成熟，智能推荐可无缝叠加；")
bullet("② 食品安全与健康饮食监管趋严，忌口/过敏/慢病的合规化配餐成为刚需；")
bullet("③ 餐饮利润承压，商家对“提客单价、卖高毛利、控成本”的经营工具付费意愿强；")
bullet("④ 大模型 API 成本快速下降，多智能体工作流具备低成本规模化部署条件；")
bullet("⑤ 通用AI 产品难以贴合餐饮实际业务流程，垂直场景的深度方案仍是空白。")

h2("▎ 2.3 目标客户")
h3("重点客群")
bullet("中小连锁正餐餐厅（火锅、中式正餐、地方菜系等）；")
bullet("有堂食、重体验的单店品牌餐厅；")
bullet("景区、商圈、交通枢纽等客群多元、口味差异大的餐厅；")
bullet("企事业单位团餐、康养与医院配餐等对安全配餐要求高的场景。")
h3("主要应用场景")
bullet("多人聚餐智能配餐（口味均衡＋安全规避）；")
bullet("扫码自助点餐＋AI 推荐提升客单价；")
bullet("忌口/过敏/慢病人群的安全用餐保障；")
bullet("高毛利菜品智能引导与新品推广；")
bullet("门店经营数据看板与员工绩效管理。")

h2("▎ 2.4 市场空间测算（TAM / SAM / SOM）")
make_table(
    ["层级", "口径", "测算逻辑", "量级（估算）"],
    [["TAM", "中国餐饮数字化服务市场", "全国餐饮门店数百万家 × 年均数字化/AI 支出", "数百亿元/年"],
     ["SAM", "中小连锁与正餐门店的AI推荐服务", "适合智能推荐的堂食门店 × SaaS 年费", "数十亿元/年"],
     ["SOM", "初期可获得市场（华中区域 3 年）", "目标渗透数千家门店 × 客单年费＋增值", "数千万元/年"]],
    widths=[1.8, 4.2, 5.5, 3.5])
body("随着产品成熟与区域复制，SOM 将随门店覆盖数与增值服务（AI 调用、经营分析、供应链协同）的提升而持续扩大。")

# ================= 第三章 =================
h1("第三章　产品与服务")
h2("▎ 3.1 产品定位")
body("智味AI 定位为“AI+餐饮”垂直场景的智能推荐与数字化经营平台。我们不研发底层大模型，而是充分利用成熟的多模态大模型、向量检索与智能体编排技术，围绕餐厅真实业务流程，交付“开箱即用、安全可靠、能提升经营效益”的智能应用。")
body("一句话概括产品理念：不是推荐“最好吃”，而是推荐“最适合这一桌人”——在保障全桌用餐安全的前提下，为顾客配出满意的一桌菜，为餐厅经营出更高的价值。")

h2("▎ 3.2 产品体系")
make_table(
    ["产品端", "载体", "核心功能"],
    [["顾客端", "微信小程序（扫码进入）",
      "扫码入座并建立本桌就餐会话、自主点菜、AI 智能配餐（支持长按语音）、我的桌单与多批次点餐、在线结账买单"],
     ["服务员端", "微信小程序 + Web 工作台",
      "点单中心实时接单/备菜/上菜、餐桌全景监控、异常清台、智能推荐（代客语音兜底）、个人出餐流水与业绩看板"],
     ["店主端", "Web 管理后台",
      "经营数据看板（含异常清台损耗监控）、菜品与向量管理、桌台与桌码管理、全渠道推荐溯源、员工管理"]],
    widths=[2.4, 3.6, 9.0])
body("系统按角色严格隔离权限：店主端与服务端能力经 JWT 鉴权并做方法级校验，顾客端以微信身份识别，三端共用同一套后端服务与数据。")

h2("▎ 3.3 技术方案")
h3("多智能体推荐管线")
body("推荐内核由 6 个智能体构成，依输入条件动态编排，而非固定串联：")
make_table(
    ["智能体", "职责", "调用模型"],
    [["Agent 0　语音理解", "把口语/语音文本解析为结构化标签（人数、预算、口味、忌口、过敏）", "qwen-flash，失败时链式回落 DeepSeek，最终降级为本地关键词规则"],
     ["Agent 1　场景感知", "解析现场照片，补充就餐场景与人数线索（仅上传图片时触发）", "qwen-vl-max（多模态视觉大模型）"],
     ["Agent 2　用户画像", "融合标签、场景与顾客长期口味记忆，生成结构化画像与检索文本", "规则引擎（无需外部模型，稳定零成本）"],
     ["Agent 3　菜品匹配", "语义向量召回候选菜品，叠加四级安全与预算过滤、顾客反馈加权", "text-embedding-v3 + Qdrant 向量库"],
     ["Agent 4　智能排序", "大模型重排候选菜并做高毛利隐性加权，同时产出推荐话术", "deepseek-chat"],
     ["Agent 5　话术生成", "独立生成服务员可直接朗读的推荐话术（Agent 4 已产出话术时自动跳过）", "deepseek-v4-pro"]],
    widths=[2.8, 7.4, 4.8])
body("标签与语音点餐走“画像→匹配→排序”主干；上传现场照片时自动叠加场景感知；语音转文字由 paraformer-v2 完成。智能体按需触发而非全量串联，既保证效果又显著降低调用成本与响应延迟。", before=4)

h3("技术栈")
make_table(
    ["层级", "技术", "说明"],
    [["顾客与服务端", "微信小程序（原生）", "扫码即用、无需安装，原生支持录音与实时消息监听"],
     ["Web 管理端", "Vue 3 + Vite + Element Plus + Pinia", "店主与服务员工作台，响应式数据看板"],
     ["后端服务", "Spring Boot 3.2.5 + Java 17 + MyBatis-Plus", "分层架构，Spring Security + JWT 做多角色权限隔离"],
     ["实时通信", "WebSocket（STOMP）", "顾客下单与结账清台提醒实时推送到服务员端"],
     ["业务数据库", "MySQL 8", "菜品、推荐记录、反馈、桌台、会话与员工账号"],
     ["向量数据库", "Qdrant", "1024 维语义向量，Cosine 距离，承载菜品召回与反馈反哺检索"],
     ["对象存储", "阿里云 OSS", "现场照片与语音音频存储，为外部模型提供公网可达 URL"],
     ["AI 能力", "多模态/向量化/大模型 API", "场景理解、语义向量、智能重排与话术生成"]],
    widths=[2.8, 5.0, 7.2])

h3("工程化与高可用设计")
bullet("模型故障优雅降级：重排序大模型异常（限流、超时、鉴权失败）时自动降级为按销量与毛利率的规则排序，并输出兜底话术；向量召回不可用时降级为按销量召回。顾客点餐链路永不中断；")
bullet("订单并发防抢单：订单状态流转采用条件更新（比较并交换）语义，仅当订单仍处于预期前序状态时才允许变更，从数据库层面杜绝双人接单与重复备菜；")
bullet("库存与营收时机对齐：顾客下单仅校验库存，服务员接单时才原子扣减，取消订单自动回补，保证账实一致；")
bullet("桌台—会话—订单强一致性：店内有未完结订单或活跃会话时，桌台必须呈现为“就餐中”，系统在读取时自动校正状态倒挂；")
bullet("可靠消息与容错：顾客点单通过通知事件表持久化（Outbox 模式）并由定时任务补偿推送，离线不漏单；反馈反哺索引失败自动重试，仍失败则进入死信队列待人工处理。")

h2("▎ 3.4 项目特色（核心创新点）")
h3("一、多人配餐安全硬规则")
body("在语义召回之外叠加“安全硬拦截”：清真防线、过敏源防线（海鲜／花生坚果等）、疾病防线（糖尿病／痛风／高血压）、素食防线。只有对全桌至少一位顾客安全的菜品才进入排序，把“食品安全”从服务员经验升级为系统级保障。")
h3("二、长期口味记忆与反馈反哺")
body("顾客凭手机号或微信身份可调取历史采纳记录，自动推导长期口味偏好与长效忌口并注入本次推荐；同时，每一次采纳都会反向索引进向量库，在后续召回中为相似需求加权，使系统“越用越懂这一桌人”。")
h3("三、高毛利菜品隐性重排")
body("在保证推荐合理性的前提下，将毛利率作为重排的隐性加权因子，自然提升高毛利与主推新品的曝光，帮助商家在不损伤体验的前提下提升利润。")
h3("四、桌台—会话—订单全链路一致性闭环")
body("以桌台三态（空闲／就餐中／待清理）、就餐会话与订单状态机组成强一致闭环：扫码即占用、点单即占用、结账转待清理并实时提醒服务员、清台自动释放并归档订单。系统彻底消除“桌台显示空闲却仍在出餐”的账实脱节。")
h3("五、经营数据闭环与损耗监控")
body("推荐、采纳、出餐与结账数据实时回流，折算为员工业绩与门店流水；异常清台自动留痕并计入损耗监控，形成“推荐—采纳—营收—复盘—优化”的完整经营闭环。")

# ================= 第四章 =================
h1("第四章　商业模式")
h2("▎ 4.1 商业模式")
body("智味AI 坚持“SaaS 订阅为主 + 实施服务 + 增值服务”的复合商业模式。创业初期以标杆门店的实施部署快速验证价值、打磨产品；随着标准化程度提高，逐步以 SaaS 年费订阅实现规模化、可复制的稳定收入，并通过 AI 调用与数据增值服务提升客户终身价值（LTV）。")

h2("▎ 4.2 收入来源")
make_table(
    ["收入类型", "说明", "计费方式"],
    [["SaaS 订阅", "门店按年订阅智能点餐推荐与经营看板", "按门店/年，分基础版与专业版"],
     ["实施与定制", "菜品向量初始化、安全规则配置、私有化对接", "按项目一次性收费"],
     ["AI 增值服务", "多模态场景识别、话术定制、超量AI 调用", "按用量／增值包收费"],
     ["数据与经营分析", "顾客偏好洞察、菜单结构优化、供应链协同", "增值订阅"]],
    widths=[3.0, 7.0, 5.0])

h2("▎ 4.3 盈利思路")
make_table(
    ["阶段", "盈利重点"],
    [["创业初期", "以实施服务与标杆门店获取收入，验证市场需求与效果"],
     ["中期", "以标准化SaaS 订阅规模化获客，提高交付效率与毛利"],
     ["后期", "以增值服务与数据生态提升客户 LTV，实现规模化盈利"]],
    widths=[3.0, 12.0])

# ================= 第五章 =================
h1("第五章　核心竞争优势")
h2("▎ 5.1 从“电子菜单”到“AI 智能配餐”的代差优势")
body("市面扫码点餐多为电子菜单，本质是“下单工具”；智味AI 提供的是“会思考的点餐大脑”——理解一桌人的口味与安全需求并主动配餐。这是产品定位上的代差，而非功能上的微创新。")
h2("▎ 5.2 真正能落地的多智能体工程能力")
body("我们不仅有算法，更有生产级工程：多智能体按需编排、模型故障优雅降级、订单条件更新防抢单、库存与营收原子对齐、桌台状态强一致自愈、通知事件持久化防漏单。项目具备完整可运行的顾客端、服务员端与店主端系统，涵盖 9 个后端服务模块与 60 余个接口，配套自动化测试与持续集成（CI，含 MySQL 与向量库服务），落地可靠性远高于“仅有演示”的同类方案。")
h2("▎ 5.3 帮商家赚钱的经营价值闭环")
body("通过高毛利隐性重排、长期口味记忆与反馈反哺、异常损耗监控，智味AI 直接作用于客单价、复购率与经营效率，商家付费逻辑清晰、投入产出可量化，形成强粘性。")
h2("▎ 5.4 同专业学生团队的协作与成本优势")
body("智味AI 由衡阳师范学院软件工程专业的三名同学共同组建。三人专业同源、技术栈一致，沟通与协作成本极低，需求到上线的迭代速度快：杨俊负责整体统筹、多智能体推荐管线与三端系统工程实现，王西霞负责产品设计与用户体验，王晨皓负责市场拓展与运营推广，“技术＋产品＋运营”三线并进。")
body("作为学生创业团队，开发成本低、学习能力强，能够紧跟AI 技术前沿快速迭代；依托学校创新创业平台与导师指导，具备良好的研发与资源支持。")
h3("SWOT 分析")
make_table(
    ["优势 S", "劣势 W"],
    [["完整可运行的三端系统与多智能体工程能力，垂直场景方案深、落地可靠",
      "初创品牌影响力与资金有限，销售渠道有待建立"],
     ["机会 O", "挑战 T"],
     ["扫码点餐已普及、AI 落地窗口期、政策鼓励大学生创新创业",
      "巨头与SaaS 厂商可能跟进，市场竞争与技术迭代快"]],
    widths=[7.5, 7.5])

# ================= 第六章 =================
h1("第六章　团队介绍")
h2("▎ 6.1 团队组成")
body("智味AI 创业团队由衡阳师范学院软件工程专业的三名在校学生组成：杨俊、王西霞、王晨皓。团队坚持“技术＋产品＋运营”协同发展的组织模式，三人专业同源、技术栈一致，具备从算法研发、系统工程到产品落地的完整能力结构。")
body("其中，杨俊为项目发起人，负责整体统筹与核心技术研发；王西霞负责产品设计与用户体验；王晨皓负责市场拓展与运营推广。三人分工明确、协作紧密，覆盖项目从研发到落地的完整链路。")
h3("团队分工")
make_table(
    ["岗位", "姓名", "主要职责"],
    [["项目负责人 / 技术负责人", "杨　俊", "整体规划与进度管理、多智能体推荐管线与后端研发、三端系统工程实现、部署运维与对外合作"],
     ["产品负责人", "王西霞", "需求调研、功能定义、交互与视觉设计、用户体验优化"],
     ["运营负责人", "王晨皓", "种子门店拓展、用户反馈收集、宣传推广与市场验证"]],
    widths=[3.6, 2.2, 9.2])
h2("▎ 6.2 导师支持")
body("项目由衡阳师范学院焦铬教授担任指导教师。焦铬教授围绕技术路线、商业模式、项目管理与创新创业等方面给予指导，并协助团队对接创新创业平台、实验资源与行业合作，帮助团队持续完善产品、提升项目可行性。")

# ================= 第七章 =================
h1("第七章　发展规划")
for title, sub, items in [
    ("第一阶段（2026 年）", "产品打磨与种子验证阶段",
     ["完成生产级系统迭代与稳定性加固", "落地 30~50 家种子门店",
      "沉淀典型餐饮场景标准化交付流程", "验证客单价与采纳率提升效果"]),
    ("第二阶段（2027 年）", "区域推广与商业验证阶段",
     ["在湖南及华中区域规模化推广", "推出标准化SaaS 订阅产品",
      "完善多行业配餐知识库与安全规则库", "建立长期合作客户与品牌口碑"]),
    ("第三阶段（2028 年以后）", "标准化与生态发展阶段",
     ["完善产品体系与行业模板，跨区域复制", "拓展 AI 增值与经营数据分析服务",
      "构建连锁与供应链协同的数据生态", "打造区域领先的智慧餐饮服务品牌"]),
]:
    hp = doc.add_paragraph(); hp.paragraph_format.space_after = Pt(2)
    r = hp.add_run(title + "　" + sub)
    r.font.name = FONT; r.font.size = Pt(12); r.font.bold = True
    r.font.color.rgb = RGBColor.from_string(ORANGE)
    set_ea(r._element.get_or_add_rPr())
    for it in items: bullet(it)
h2("▎ 未来发展方向")
body("团队将持续关注多智能体协同、多模态理解、餐饮知识库与经营智能化方向，结合商家真实需求不断迭代，推动餐饮行业从“数字化点餐”走向“智能化经营”，为中小餐饮商家的数字化升级提供持续支持。")

# ================= 第八章 =================
h1("第八章　资金需求与风险分析")
h2("▎ 8.1 资金需求")
body("项目目前处于产品打磨与市场验证阶段。获得创业支持后，资金将主要用于以下方面，团队坚持精益创业、合理控制成本、提高资金使用效率：")
make_table(
    ["用途", "说明"],
    [["产品研发", "多智能体推荐引擎与三端系统的持续研发与优化"],
     ["云服务与AI 调用", "服务器、向量数据库、对象存储及大模型 API 调用费用"],
     ["市场推广", "种子门店实施、渠道拓展与品牌宣传"],
     ["运营与办公", "团队日常运营、办公与测试设备"]],
    widths=[3.5, 11.5])

h2("▎ 8.2 风险分析")
h3("（一）技术更新风险")
body("AI 技术迭代快、模型更替频繁。应对：采用开放可插拔架构，模型与业务解耦，具备多模型链式降级能力，可快速接入或替换新模型。")
h3("（二）市场竞争风险")
body("扫码点餐与SaaS 厂商可能跟进智能推荐。应对：聚焦垂直场景深度与工程可靠性，以数据闭环与经营价值构建壁垒，快速抢占标杆客户。")
h3("（三）客户拓展风险")
body("初创品牌获客难度较大。应对：以标杆门店案例、可量化投入产出、校企与创业基地资源逐步扩大影响力，形成口碑转介绍。")
h3("（四）数据与合规风险")
body("涉及顾客偏好与健康相关敏感信息。应对：坚持数据最小化与脱敏存储、严格权限隔离、敏感字段加密，遵循个人信息保护与食品安全相关合规要求。")
h3("（五）团队发展风险")
body("团队成员均为在校学生，面临课程安排、升学毕业与时间投入不稳定等因素影响，且项目对发起人的技术统筹仍有较高依赖。应对：建立规范的项目与文档管理制度，加强技术文档与知识沉淀以降低单点依赖；明确各成员职责边界与工作交接机制，并在产品进入规模化推广阶段前适当吸纳后备成员，保障项目持续推进。")

# ================= 结束语 =================
h1("结束语")
body("智味AI 将坚持“不是推荐最好吃，而是推荐最适合这一桌人”的产品理念，以多智能体协同为核心，帮助餐饮商家把AI 真正落到“帮顾客吃好、帮商家赚钱”的业务价值上。")
body("团队将依托学校创新创业平台，持续提升技术与产品能力，逐步形成具有自主知识产权的“AI+餐饮”应用产品，努力成长为具有创新能力与社会价值的科技创业团队。")

add_footer_pagenum()
out = r"C:\Users\lenovo\Desktop\zncp\docs\competition\智味AI_商业计划书.docx"
doc.save(out)
print("SAVED:", out)
print("LOGO USED:", LOGO)
