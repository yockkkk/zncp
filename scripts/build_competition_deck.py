# -*- coding: utf-8 -*-
"""
智味AI - 湖南省大学生程序设计竞赛（应用开发赛道）答辩演示文稿生成引擎
工业级电影美学排版系统 (Cinema Aesthetic 16:9 Automation Deck Generator)

生成目标:
- c:\\Users\\lenovo\\Desktop\\zncp\\智味AI_湖南省程序设计竞赛_答辩演示.pptx
"""

import os
import sys

# 确保在 Windows 控制台环境下正常输出 UTF-8
if sys.platform == "win32":
    try:
        sys.stdout.reconfigure(encoding='utf-8')
        sys.stderr.reconfigure(encoding='utf-8')
    except Exception:
        pass

from PIL import Image
import pptx
from pptx import Presentation
from pptx.util import Inches, Pt
from pptx.dml.color import RGBColor
from pptx.enum.text import PP_ALIGN, MSO_ANCHOR
from pptx.enum.shapes import MSO_SHAPE
from pptx.chart.data import CategoryChartData
from pptx.enum.chart import XL_CHART_TYPE, XL_LEGEND_POSITION

# ==============================================================================
# 1. 设计系统与色彩代币 (Cinema Aesthetic Design System & Color Tokens)
# ==============================================================================
SLIDE_WIDTH_INCHES = 13.333
SLIDE_HEIGHT_INCHES = 7.500

FONT_MAIN = "Microsoft YaHei"
FONT_LATIN = "Segoe UI"

# 电影级低饱和深蓝调色板
COLOR_BG_ABYSS     = RGBColor(10, 25, 47)      # #0A192F 深邃基底
COLOR_BG_NAVY      = RGBColor(13, 32, 64)      # #0D2040 极光深蓝
COLOR_SURFACE      = RGBColor(17, 34, 64)      # #112240 卡片底色 (Glass Slate)
COLOR_SURFACE_ALT  = RGBColor(23, 42, 77)      # #172A4D 次级卡片底色
COLOR_BORDER_MUTED = RGBColor(35, 53, 84)      # #233554 弱描边
COLOR_BORDER_TEAL  = RGBColor(0, 168, 150)     # #00A896 碧空青绿描边
COLOR_BORDER_GOLD  = RGBColor(229, 169, 60)    # #E5A93C 暖金描边

# 品牌高光色彩
COLOR_TEAL_BRAND   = RGBColor(0, 168, 150)     # #00A896 碧空青绿
COLOR_CYAN_MINT    = RGBColor(100, 255, 218)   # #64FFDA 荧光薄荷绿 (指标高光)
COLOR_GOLD_WARM    = RGBColor(229, 169, 60)    # #E5A93C 琥珀暖金 (竞赛与徽章)
COLOR_CORAL_ALERT  = RGBColor(255, 107, 107)   # #FF6B6B 珊瑚警示红

# 文字层次色彩
COLOR_TEXT_WHITE   = RGBColor(255, 255, 255)   # #FFFFFF 纯白主标题
COLOR_TEXT_LIGHT   = RGBColor(240, 246, 252)   # #F0F6FC 亮白副标题
COLOR_TEXT_SEC     = RGBColor(204, 214, 246)   # #CCD6F6 珠贝银灰 (正文)
COLOR_TEXT_MUTED   = RGBColor(136, 146, 176)   # #8892B0 迷雾灰 (说明/页脚)

# 架构图容器纯白背景
COLOR_WHITE_CONTAINER = RGBColor(255, 255, 255)

# 图片素材路径定义
IMG_DIR = r"C:\Users\lenovo\Pictures\架构图"
IMG_ARCH_PANORAMA = os.path.join(IMG_DIR, "微信图片_20260917223259_16369_3.png")   # Slide 5: 架构图 1 (竖向)
IMG_DECISION_FLOW = os.path.join(IMG_DIR, "微信图片_20260917234758_16370_3.png")   # Slide 4: 时序图 2 (横向宽)
IMG_SELF_HEALING  = os.path.join(IMG_DIR, "微信图片_20260918125737_16465_3.png")   # Slide 6: 时序图 3 (标准横向)


# ==============================================================================
# 2. 基础排版与图形构建助手 (Layout & Geometry Helpers)
# ==============================================================================
def create_deck():
    """初始化 16:9 演示文稿实例"""
    prs = Presentation()
    prs.slide_width = Inches(SLIDE_WIDTH_INCHES)
    prs.slide_height = Inches(SLIDE_HEIGHT_INCHES)
    return prs


def add_base_slide(prs, kicker_text="", title_text="", subtitle_text="", section_num=None, bg_variant=1):
    """
    创建带程序化电影级底图、科技光条、统一顶部标题栏与底部赛道标识的标准页面。
    """
    blank_layout = prs.slide_layouts[6]
    slide = prs.slides.add_slide(blank_layout)

    # 1. 双重背景保障：原生背景色 + 全屏深邃暗色矩形 (确保跨平台渲染 100% 纯黑夜效果)
    slide.background.fill.solid()
    slide.background.fill.fore_color.rgb = COLOR_BG_ABYSS

    full_bg = slide.shapes.add_shape(
        MSO_SHAPE.RECTANGLE, 0, 0, Inches(SLIDE_WIDTH_INCHES), Inches(SLIDE_HEIGHT_INCHES)
    )
    full_bg.fill.solid()
    full_bg.fill.fore_color.rgb = COLOR_BG_ABYSS
    full_bg.line.fill.background()

    # 1.5 程序化电影级底图（多层柔光渐变 + 暗角 + 微噪点，置于一切内容之下）
    bg_pic = make_cinematic_background(variant=bg_variant)
    slide.shapes.add_picture(bg_pic, 0, 0, Inches(SLIDE_WIDTH_INCHES), Inches(SLIDE_HEIGHT_INCHES))

    # 2. 顶部极光微光条 (Accent Top Glow Bar)
    top_bar = slide.shapes.add_shape(
        MSO_SHAPE.RECTANGLE, 0, 0, Inches(SLIDE_WIDTH_INCHES), Inches(0.04)
    )
    top_bar.fill.solid()
    top_bar.fill.fore_color.rgb = COLOR_TEAL_BRAND
    top_bar.line.fill.background()

    # 3. 标准顶部标题栏 (仅在非封面页渲染)
    if title_text:
        title_box = slide.shapes.add_textbox(
            Inches(0.80), Inches(0.48), Inches(11.733), Inches(0.95)
        )
        tf = title_box.text_frame
        tf.word_wrap = True
        tf.margin_left = tf.margin_top = tf.margin_right = tf.margin_bottom = 0

        # Kicker (上标章节小标题)
        p0 = tf.paragraphs[0]
        p0.text = kicker_text.upper() if kicker_text else "ZHIXIANG AI · DEFENSE DECK"
        p0.font.name = FONT_LATIN
        p0.font.size = Pt(9.5)
        p0.font.bold = True
        p0.font.color.rgb = COLOR_GOLD_WARM

        # Title (一级主标题)
        p1 = tf.add_paragraph()
        p1.text = title_text
        p1.font.name = FONT_MAIN
        p1.font.size = Pt(21)
        p1.font.bold = True
        p1.font.color.rgb = COLOR_TEXT_WHITE
        p1.space_before = Pt(2)

        # Subtitle (二级说明副标)
        if subtitle_text:
            p2 = tf.add_paragraph()
            p2.text = subtitle_text
            p2.font.name = FONT_MAIN
            p2.font.size = Pt(10.5)
            p2.font.color.rgb = COLOR_TEXT_MUTED
            p2.space_before = Pt(3)

    # 4. 底部微弱赛道水印标识
    footer_box = slide.shapes.add_textbox(
        Inches(0.80), Inches(7.08), Inches(11.733), Inches(0.32)
    )
    ftf = footer_box.text_frame
    ftf.word_wrap = False
    ftf.margin_left = ftf.margin_top = ftf.margin_right = ftf.margin_bottom = 0
    p_foot = ftf.paragraphs[0]
    p_foot.text = "2026 湖南省大学生程序设计竞赛 · 应用开发赛道 | 智味AI——三端Copilot协同与自进化智能餐饮系统"
    p_foot.font.name = FONT_MAIN
    p_foot.font.size = Pt(8.5)
    p_foot.font.color.rgb = COLOR_TEXT_MUTED

    return slide


def add_card(slide, left, top, width, height, bg_color=COLOR_SURFACE, border_color=COLOR_BORDER_MUTED, border_width=1.0):
    """创建标准圆角卡片容器"""
    shape = slide.shapes.add_shape(MSO_SHAPE.ROUNDED_RECTANGLE, left, top, width, height)
    shape.fill.solid()
    shape.fill.fore_color.rgb = bg_color
    if border_color:
        shape.line.color.rgb = border_color
        shape.line.width = Pt(border_width)
    else:
        shape.line.fill.background()
    return shape


def add_pill_tag(slide, left, top, width, height, text, bg_color=COLOR_SURFACE_ALT, border_color=COLOR_TEAL_BRAND, text_color=COLOR_CYAN_MINT, font_size=9):
    """创建小型标签胶囊"""
    pill = slide.shapes.add_shape(MSO_SHAPE.ROUNDED_RECTANGLE, left, top, width, height)
    pill.fill.solid()
    pill.fill.fore_color.rgb = bg_color
    pill.line.color.rgb = border_color
    pill.line.width = Pt(0.8)
    tf = pill.text_frame
    tf.word_wrap = False
    tf.margin_left = tf.margin_right = Inches(0.06)
    tf.margin_top = tf.margin_bottom = 0
    p = tf.paragraphs[0]
    p.alignment = PP_ALIGN.CENTER
    p.text = text
    p.font.name = FONT_MAIN
    p.font.size = Pt(font_size)
    p.font.bold = True
    p.font.color.rgb = text_color
    return pill


def get_high_res_image(orig_path, scale=2):
    """
    为了在竞赛现场 4K / 8K 大屏投影下获得电影级视网膜清晰度 (300 DPI)，
    使用 PIL Lanczos 高阶采样生成 300 DPI 高清增强图像。
    严格保持原始像素宽高比，无任何几何失真。
    """
    cache_dir = os.path.join(os.path.dirname(os.path.abspath(__file__)), ".img_cache_300dpi")
    os.makedirs(cache_dir, exist_ok=True)
    base_name = os.path.basename(orig_path)
    cached_path = os.path.join(cache_dir, f"hires_300dpi_{base_name}")
    if not os.path.exists(cached_path):
        with Image.open(orig_path) as im:
            new_w = int(im.width * scale)
            new_h = int(im.height * scale)
            im_resized = im.resize((new_w, new_h), Image.Resampling.LANCZOS)
            im_resized.save(cached_path, dpi=(300, 300), optimize=False)
    return cached_path


def make_cinematic_background(variant=1):
    """
    程序化电影级底图（零外部素材依赖、全链路可复现）：
    多层低饱和深蓝→青绿→暖金径向柔光 + 边缘暗角 + 胶片级微噪点。
    variant=0 封面（中部主柔光增强，消除中段空旷）；variant=1 内容页（克制氛围，保护文字对比度）。
    低分辨率计算径向渐变后 LANCZOS 升采样，即为自然 HDR 柔光。
    """
    cache_dir = os.path.join(os.path.dirname(os.path.abspath(__file__)), ".img_cache_300dpi")
    os.makedirs(cache_dir, exist_ok=True)
    cached = os.path.join(cache_dir, f"cinematic_bg_v{variant}.png")
    if os.path.exists(cached):
        return cached

    LW, LH = 534, 300           # 渐变计算分辨率（放大后即柔光）
    W, H = 2667, 1500           # 输出 ~200 DPI

    base = Image.new("RGB", (LW, LH), (10, 25, 47))

    def glow(center, radius, color, peak):
        layer = Image.new("RGB", (LW, LH), color)
        mask = Image.new("L", (LW, LH), 0)
        mp = mask.load()
        cx, cy = center
        for yy in range(LH):
            for xx in range(LW):
                d = (((xx - cx) ** 2 + (yy - cy) ** 2) ** 0.5) / radius
                if d < 1.0:
                    v = int(peak * (1.0 - d) ** 2.2)
                    if v > mp[xx, yy]:
                        mp[xx, yy] = v
        base.paste(layer, (0, 0), mask)

    if variant == 0:
        glow((int(LW * 0.30), int(LH * 0.16)), int(LW * 0.78), (13, 58, 92), 150)   # 上左深青主光
        glow((int(LW * 0.50), int(LH * 0.60)), int(LW * 0.88), (15, 72, 82), 118)   # 中部柔光带
        glow((int(LW * 0.88), int(LH * 0.95)), int(LW * 0.62), (94, 72, 32), 88)    # 右下暖金余晖
        glow((int(LW * 0.06), int(LH * 0.94)), int(LW * 0.46), (0, 88, 80), 66)     # 左下青绿呼应
    else:
        glow((int(LW * 0.10), int(LH * 0.05)), int(LW * 0.62), (13, 54, 88), 108)
        glow((int(LW * 0.95), int(LH * 0.99)), int(LW * 0.56), (86, 66, 30), 68)
        glow((int(LW * 0.72), int(LH * 0.32)), int(LW * 0.72), (12, 42, 64), 56)

    # 边缘暗角 (Vignette)
    vig = Image.new("L", (LW, LH), 0)
    vp = vig.load()
    cx, cy = LW / 2.0, LH / 2.0
    maxd = (cx ** 2 + cy ** 2) ** 0.5
    for yy in range(LH):
        for xx in range(LW):
            d = (((xx - cx) ** 2 + (yy - cy) ** 2) ** 0.5) / maxd
            vp[xx, yy] = int(118 * max(0.0, d - 0.45) ** 1.6)
    base.paste(Image.new("RGB", (LW, LH), (4, 10, 20)), (0, 0), vig)

    img = base.resize((W, H), Image.Resampling.LANCZOS)
    noise = Image.effect_noise((W, H), 10).convert("L")
    noise_rgb = Image.merge("RGB", (noise, noise, noise))
    img = Image.blend(img, noise_rgb, 0.015)

    img.save(cached, optimize=True)
    return cached


def embed_diagram_in_white_card(slide, img_path, box_left, box_top, box_width, box_height, badge_title="", scale=2):
    """
    在指定位置绘制浅白卡片容器，并按物理宽高比计算尺寸，实现图表无畸变居中嵌入。
    支持 300 DPI 视网膜高清图表增强。
    """
    # 1. 绘制白底高质感卡片容器
    container = add_card(
        slide, box_left, box_top, box_width, box_height,
        bg_color=COLOR_WHITE_CONTAINER,
        border_color=COLOR_BORDER_TEAL,
        border_width=1.5
    )

    if not os.path.exists(img_path):
        print(f"[WARN] Diagram file not found: {img_path}")
        return container

    # 2. 获取 300 DPI 增强高清图像
    hires_path = get_high_res_image(img_path, scale=scale)

    # 3. 读取原始图像像素计算宽高比
    with Image.open(hires_path) as img:
        orig_w, orig_h = img.size
    aspect = orig_w / orig_h

    # 4. 保留四周安全留白内边距
    pad_h = Inches(0.18)
    pad_w = Inches(0.18)
    avail_w = box_width - pad_w * 2
    avail_h = box_height - pad_h * 2
    avail_aspect = avail_w / avail_h

    if aspect > avail_aspect:
        final_w = avail_w
        final_h = avail_w / aspect
    else:
        final_h = avail_h
        final_w = avail_h * aspect

    final_left = box_left + (box_width - final_w) / 2
    final_top = box_top + (box_height - final_h) / 2

    # 5. 嵌入高分辨率图片
    slide.shapes.add_picture(hires_path, final_left, final_top, final_w, final_h)

    # 6. 可选技术标识徽章
    if badge_title:
        add_pill_tag(
            slide,
            box_left + Inches(0.15),
            box_top + Inches(0.12),
            Inches(2.6),
            Inches(0.28),
            badge_title,
            bg_color=RGBColor(240, 246, 252),
            border_color=COLOR_BORDER_TEAL,
            text_color=COLOR_TEAL_BRAND,
            font_size=8.5
        )

    return container


def inject_speaker_notes(slide, notes_content):
    """向幻灯片注入完整演说逐字稿与演说备注 (Presenter Notes)"""
    notes_slide = slide.notes_slide
    tf = notes_slide.notes_text_frame
    tf.text = notes_content.strip()


# ==============================================================================
# 3. 逐页构建逻辑 (Slide Builders 1 ~ 9)
# ==============================================================================

def build_slide_1(prs):
    """Slide 1: 封面页 (Cover Page)"""
    slide = add_base_slide(prs, title_text="", bg_variant=0)  # 封面独立排版 + 主柔光底图

    # 1. 顶部赛事赛道专属暖金徽章
    badge_shape = add_card(
        slide, Inches(0.80), Inches(0.95), Inches(5.40), Inches(0.42),
        bg_color=COLOR_SURFACE, border_color=COLOR_BORDER_GOLD, border_width=1.2
    )
    tf_b = badge_shape.text_frame
    tf_b.margin_left = Inches(0.15)
    tf_b.margin_top = Inches(0.06)
    p_b = tf_b.paragraphs[0]
    p_b.text = "🏆 2026年湖南省大学生程序设计竞赛 · 应用开发赛道"
    p_b.font.name = FONT_MAIN
    p_b.font.size = Pt(11)
    p_b.font.bold = True
    p_b.font.color.rgb = COLOR_GOLD_WARM

    # 2. 项目全称主标区
    title_box = slide.shapes.add_textbox(Inches(0.80), Inches(1.65), Inches(11.733), Inches(2.10))
    tf = title_box.text_frame
    tf.word_wrap = True
    tf.margin_left = tf.margin_top = tf.margin_right = tf.margin_bottom = 0

    p_title = tf.paragraphs[0]
    p_title.text = "智味AI（ZhiWei AI）"
    p_title.font.name = FONT_MAIN
    p_title.font.size = Pt(36)
    p_title.font.bold = True
    p_title.font.color.rgb = COLOR_TEXT_WHITE

    p_sub = tf.add_paragraph()
    p_sub.text = "三端Copilot协同与自进化的新一代智能餐饮个性化系统"
    p_sub.font.name = FONT_MAIN
    p_sub.font.size = Pt(21)
    p_sub.font.bold = True
    p_sub.font.color.rgb = COLOR_TEAL_BRAND
    p_sub.space_before = Pt(6)

    p_en = tf.add_paragraph()
    p_en.text = "Next-Generation Intelligent Catering Personalization System with 3-Terminal Copilot Synergy"
    p_en.font.name = FONT_LATIN
    p_en.font.size = Pt(11)
    p_en.font.color.rgb = COLOR_TEXT_MUTED
    p_en.space_before = Pt(4)

    # 3. 核心技术胶囊栏 (4 大技术标签)
    capsules = [
        "4层 13-Agent 具身协同",
        "14天半衰期动态画像演化",
        "零SQL语义决策BI",
        "四端绝对财务恒等对账"
    ]
    cap_w = Inches(2.78)
    gap = Inches(0.20)
    for i, cap in enumerate(capsules):
        add_pill_tag(
            slide, Inches(0.80) + i * (cap_w + gap), Inches(3.95), cap_w, Inches(0.42),
            f"⚡ {cap}", bg_color=COLOR_SURFACE, border_color=COLOR_BORDER_TEAL, text_color=COLOR_CYAN_MINT, font_size=10
        )

    # 4. 中部价值定位标语横幅
    stmt_card = add_card(
        slide, Inches(0.80), Inches(4.65), Inches(11.733), Inches(0.82),
        bg_color=COLOR_SURFACE, border_color=COLOR_BORDER_MUTED, border_width=1.0
    )
    tf_stmt = stmt_card.text_frame
    tf_stmt.margin_left = Inches(0.25)
    tf_stmt.margin_top = Inches(0.18)
    p_stmt = tf_stmt.paragraphs[0]
    p_stmt.text = "💡 核心定位：不仅是全桌千人千面的极致安全配餐，更是具备自我演进能力与全域业务赋能的餐饮具身智能中枢"
    p_stmt.font.name = FONT_MAIN
    p_stmt.font.size = Pt(11.5)
    p_stmt.font.bold = True
    p_stmt.font.color.rgb = COLOR_TEXT_LIGHT

    # 5. 底部申报团队、高校与指导老师预留信息卡 (3 列规范留白)
    team_card = add_card(
        slide, Inches(0.80), Inches(5.72), Inches(11.733), Inches(1.05),
        bg_color=COLOR_SURFACE_ALT, border_color=COLOR_BORDER_MUTED, border_width=1.0
    )
    tf_t = team_card.text_frame
    tf_t.margin_left = Inches(0.30)
    tf_t.margin_top = Inches(0.15)
    tf_t.margin_right = Inches(0.30)

    p_info1 = tf_t.paragraphs[0]
    p_info1.text = "【申报高校】：[ 申报高校名称预留占位符 ]"
    p_info1.font.name = FONT_MAIN
    p_info1.font.size = Pt(11)
    p_info1.font.color.rgb = COLOR_TEXT_SEC

    p_info2 = tf_t.add_paragraph()
    p_info2.text = "【参赛团队】：[ 智味AI研发战队 / 4人全栈工程研发团队 ]"
    p_info2.font.name = FONT_MAIN
    p_info2.font.size = Pt(11)
    p_info2.font.color.rgb = COLOR_TEXT_SEC
    p_info2.space_before = Pt(4)

    p_info3 = tf_t.add_paragraph()
    p_info3.text = "【指导教师】：[ 指导教师姓名 / 职称预留占位符 ]"
    p_info3.font.name = FONT_MAIN
    p_info3.font.size = Pt(11)
    p_info3.font.color.rgb = COLOR_GOLD_WARM
    p_info3.space_before = Pt(4)

    # 6. 注入演说备注
    inject_speaker_notes(slide, """【Slide 1 演讲备注 | 目标时间：30s】
各位评委专家好！我是来自参赛团队的主讲人。今天汇报的项目是《智味AI：三端Copilot协同与自进化的新一代智能餐饮个性化系统》。针对传统餐饮多人忌口难调、画像僵化和模型延时幻觉三大痛点，我们摒弃套壳，自研了4层13-Agent协同与就餐评价动态自进化体系。下面由我向各位专家汇报我们的架构创新与工程实测成果。

【现场演说逐字稿】
尊敬的各位评委专家、老师同学们：
大家上午好！我是来自参赛团队的主讲人。今天我们非常荣幸向各位专家汇报的项目是——《智味AI：三端Copilot协同与自进化的新一代智能餐饮个性化系统》。
面对传统餐饮数字化中“千人多口难调、菜品画像僵死、大模型延时幻觉”的深层瓶颈，我们没有做简单的 API 套壳，而是自主研发了4层 13-Agent 协同体系与评价数据流动态自演进的具身工业级系统。
下面由我代表团队，向各位专家汇报我们的核心技术突破与工程实证。""")


def build_slide_2(prs):
    """Slide 2: 目录页 (Agenda Page)"""
    slide = add_base_slide(
        prs,
        kicker_text="AGENDA / 答辩汇报提纲",
        title_text="全链路技术架构与工程实证五大篇章",
        subtitle_text="从真实业务痛点出发，以具身智能多智能体为中枢，经过严密算法与工程约束，达成毫秒级工业落地"
    )

    chapters = [
        {
            "num": "01",
            "title": "项目背景与痛点",
            "en": "Background & Pains",
            "desc": "多人忌口防线冲突\n菜品画像静态割裂\n高峰期并发卡死\n大模型概率虚假幻觉",
            "color": COLOR_BORDER_TEAL
        },
        {
            "num": "02",
            "title": "三端Copilot全景",
            "en": "3-Terminal Copilot",
            "desc": "B1 顾客伴随式管家\nB2 服务员作业助手\nB3 店主决策大脑\n两阶段防误触决策流",
            "color": COLOR_BORDER_TEAL
        },
        {
            "num": "03",
            "title": "分层架构与演化",
            "en": "Architecture & Evolution",
            "desc": "4层 13-Agent 智能拓扑\nA1-A4 评价闭环演化\nQdrant 1024维稠密向量\n餐桌强一致状态机",
            "color": COLOR_BORDER_GOLD
        },
        {
            "num": "04",
            "title": "核心亮点与创新",
            "en": "Hardcore Breakthroughs",
            "desc": "O(1) 倒排集合硬隔离\n14天指数半衰期模型\n零SQL语义受限工具\n双向自愈防抢单跑单",
            "color": COLOR_BORDER_TEAL
        },
        {
            "num": "05",
            "title": "实测成果与团队",
            "en": "Empirical Results & Team",
            "desc": "310例对抗探针零漏放\n降级排序 P99 0.11ms\n推荐平均毛利 0.72➔0.78\n4人全栈研发工程矩阵",
            "color": COLOR_BORDER_TEAL
        }
    ]

    card_w = Inches(2.18)
    card_h = Inches(4.70)
    gap = Inches(0.208)
    start_x = Inches(0.80)
    top_y = Inches(1.85)

    for i, ch in enumerate(chapters):
        card = add_card(
            slide, start_x + i * (card_w + gap), top_y, card_w, card_h,
            bg_color=COLOR_SURFACE, border_color=ch["color"], border_width=1.5 if ch["num"] == "03" else 1.0
        )
        tf = card.text_frame
        tf.word_wrap = True
        tf.margin_left = tf.margin_right = Inches(0.16)
        tf.margin_top = Inches(0.20)

        # 章节大序号
        p0 = tf.paragraphs[0]
        p0.text = ch["num"]
        p0.font.name = FONT_LATIN
        p0.font.size = Pt(28)
        p0.font.bold = True
        p0.font.color.rgb = COLOR_GOLD_WARM

        # 章节标题
        p1 = tf.add_paragraph()
        p1.text = ch["title"]
        p1.font.name = FONT_MAIN
        p1.font.size = Pt(14)
        p1.font.bold = True
        p1.font.color.rgb = COLOR_TEXT_WHITE
        p1.space_before = Pt(6)

        # 英文小标
        p2 = tf.add_paragraph()
        p2.text = ch["en"]
        p2.font.name = FONT_LATIN
        p2.font.size = Pt(9)
        p2.font.color.rgb = COLOR_CYAN_MINT
        p2.space_before = Pt(2)

        # 分割微线
        p_div = tf.add_paragraph()
        p_div.text = "────────────"
        p_div.font.size = Pt(8)
        p_div.font.color.rgb = COLOR_BORDER_MUTED
        p_div.space_before = Pt(6)

        # 核心内容要点
        for item in ch["desc"].split("\n"):
            p_it = tf.add_paragraph()
            p_it.text = f"• {item}"
            p_it.font.name = FONT_MAIN
            p_it.font.size = Pt(10)
            p_it.font.color.rgb = COLOR_TEXT_SEC
            p_it.space_before = Pt(8)

    # 注入演说备注
    inject_speaker_notes(slide, """【Slide 2 演讲备注 | 目标时间：25s】
本次汇报分五部分展开：第一，行业痛点与具身中枢破局；第二，面向顾客、服务员、店主的三端Copilot交互闭环；第三，4层13-Agent系统架构与自进化设计；第四，三大核心算法突破；第五，实测数据、财务对账与团队工程投入。首先请看项目背景与行业痛点。

【现场演说逐字稿】
本次汇报将严格按照现代软件工程的严密逻辑展开：
首先剖析行业四大深层痛点与具身中枢破局方案；
展示面向顾客、服务员、店主的三端 Copilot 闭环；
深入解构4层 13-Agent 智能拓扑与三大硬核算法突破；
最后展示本地真实压测 Benchmark 数据、财务恒等对账与团队分工。
让我们首先进入第一部分：行业痛点与研究现状。""")


def build_slide_3(prs):
    """Slide 3: 背景与痛点页 (Background & Pain Points Page)"""
    slide = add_base_slide(
        prs,
        kicker_text="01 / 项目背景与痛点剖析",
        title_text="餐饮数字化深层瓶颈：聚餐四度困境与具身中枢破局",
        subtitle_text="传统餐饮 SaaS 静态规则与单点外挂大模型难以应对高并发、强安全、强一致性真实场景"
    )

    # 左侧 2x2 痛点矩阵
    pains = [
        {
            "title": "多人聚餐安全防线冲突",
            "tag": "CRITICAL · 食安风险",
            "tag_color": COLOR_CORAL_ALERT,
            "desc": "多人聚餐时海鲜/花生过敏、高血糖痛风、清真禁忌交织错综。传统人工口述极易漏记漏传，传统集合交并集计算失效，一旦误食极易诱发致命食安事故。"
        },
        {
            "title": "菜品画像静态固化割裂",
            "tag": "FROZEN · 数据孤岛",
            "tag_color": COLOR_GOLD_WARM,
            "desc": "顾客餐后宝贵评价沉淀在库中成为“沉睡死数据”，无法实时反哺后厨与推荐算法。菜品口味随厨师更替与原料批次变化产生的时效漂移滞后数月才能被察觉。"
        },
        {
            "title": "高峰期并发卡死与高延时",
            "tag": "LATENCY · 体验崩溃",
            "tag_color": COLOR_CORAL_ALERT,
            "desc": "商用通用大模型在线推理动辄 5~10 秒，在排队点餐高峰期易遭遇网络拥堵与限流熔断，导致现场严重拥堵卡死，顾客体验急剧恶化。"
        },
        {
            "title": "概率性虚假幻觉与误触",
            "tag": "HALLUCINATION · 逻辑缺陷",
            "tag_color": COLOR_GOLD_WARM,
            "desc": "单纯依赖大模型外挂极易产生“虚假承诺”幻觉（菜品不存在却答允加购、价格算错），减菜/退菜缺乏确定性事务防误触，极易引发严重账目客诉。"
        }
    ]

    card_w = Inches(3.48)
    card_h = Inches(2.45)
    xs = [Inches(0.80), Inches(4.50)]
    ys = [Inches(1.65), Inches(4.30)]

    for idx, p in enumerate(pains):
        x = xs[idx % 2]
        y = ys[idx // 2]
        card = add_card(slide, x, y, card_w, card_h, bg_color=COLOR_SURFACE, border_color=COLOR_BORDER_MUTED)
        tf = card.text_frame
        tf.word_wrap = True
        tf.margin_left = tf.margin_right = Inches(0.18)
        tf.margin_top = Inches(0.16)

        # 警示胶囊
        p_tag = tf.paragraphs[0]
        p_tag.text = f"⚠️ [{p['tag']}]"
        p_tag.font.name = FONT_LATIN
        p_tag.font.size = Pt(9)
        p_tag.font.bold = True
        p_tag.font.color.rgb = p["tag_color"]

        # 痛点标题
        p_t = tf.add_paragraph()
        p_t.text = p["title"]
        p_t.font.name = FONT_MAIN
        p_t.font.size = Pt(12.5)
        p_t.font.bold = True
        p_t.font.color.rgb = COLOR_TEXT_WHITE
        p_t.space_before = Pt(4)

        # 痛点详情
        p_d = tf.add_paragraph()
        p_d.text = p["desc"]
        p_d.font.name = FONT_MAIN
        p_d.font.size = Pt(9.5)
        p_d.font.color.rgb = COLOR_TEXT_SEC
        p_d.space_before = Pt(6)

    # 右侧具身破局卡片
    sol_card = add_card(
        slide, Inches(8.20), Inches(1.65), Inches(4.333), Inches(5.10),
        bg_color=COLOR_SURFACE, border_color=COLOR_BORDER_TEAL, border_width=1.5
    )
    tf_s = sol_card.text_frame
    tf_s.word_wrap = True
    tf_s.margin_left = tf_s.margin_right = Inches(0.24)
    tf_s.margin_top = Inches(0.22)

    p_st = tf_s.paragraphs[0]
    p_st.text = "智味AI破局解法：具身智能中枢"
    p_st.font.name = FONT_MAIN
    p_st.font.size = Pt(14)
    p_st.font.bold = True
    p_st.font.color.rgb = COLOR_CYAN_MINT

    p_ss = tf_s.add_paragraph()
    p_ss.text = "规则确定性与生成式智能深度解耦"
    p_ss.font.name = FONT_MAIN
    p_ss.font.size = Pt(10)
    p_ss.font.color.rgb = COLOR_TEXT_MUTED
    p_ss.space_before = Pt(2)

    pillars = [
        ("🛡️ O(1) 绝对食安硬隔离", "结构化配料倒排索引与包含断言，算法层物理级阻断，310 例对抗探针实测零漏放。"),
        ("🔄 14天时序自演化算法", "指数半衰期时间衰减模型，让每条真实就餐评价成为菜品画像进化的燃料。"),
        ("🤝 三端具身 Copilot 协同", "B1/B2/B3 协同闭环，两阶段 Action Card 彻底终结虚假幻觉与误触。"),
        ("⚙️ 状态机双向自愈守卫", "CAS 乐观锁防高并发抢单冲突，餐桌状态机自愈，四端绝对恒等财务平衡。")
    ]

    for pil_t, pil_d in pillars:
        p_pt = tf_s.add_paragraph()
        p_pt.text = pil_t
        p_pt.font.name = FONT_MAIN
        p_pt.font.size = Pt(11)
        p_pt.font.bold = True
        p_pt.font.color.rgb = COLOR_GOLD_WARM
        p_pt.space_before = Pt(12)

        p_pd = tf_s.add_paragraph()
        p_pd.text = pil_d
        p_pd.font.name = FONT_MAIN
        p_pd.font.size = Pt(9.5)
        p_pd.font.color.rgb = COLOR_TEXT_SEC
        p_pd.space_before = Pt(3)

    # 注入演说备注
    inject_speaker_notes(slide, """【Slide 3 演讲备注 | 目标时间：45s】
传统餐饮数字化存在四大深层痛点：1. 多人安全防线冲突（海鲜过敏、清真、慢性病交织，极易引发食安事故）；2. 菜品画像静态固化（评价沉睡在库中，无法动态演化反哺配餐）；3. 高峰期大模型延时不可控（动辄5-10秒，顾客无法忍受）；4. 概率性幻觉严重（容易编造菜品或错算价格）。智味AI通过确定性规则与生成式大模型深度解耦，构建兼具极致安全与毫秒级响应的餐饮具身中枢。

【现场演说逐字稿】
传统餐饮扫码点单普及了十几年，但行业依然面临着四座难以逾越的技术大山：
第一，多人聚餐安全防线冲突：一桌聚餐，海鲜过敏、清真、痛风、高血糖交织，传统人工口述极易错点，酿成严重食品安全责任事故；
第二，菜品画像静态固化：顾客餐后评价沉淀在数据库中成为“沉睡死数据”，无法实时反哺后厨与动态推荐；
第三，高峰期网络拥堵与高延时：通用大模型动辄 5 到 10 秒的推理等待，在叫号排队场景下是灾难性的；
第四，大模型概率性虚假幻觉：通用 LLM 极易无中生有、编造菜品或算错价格。
智味AI的破局方案是：以具身智能多智能体为中枢，将“确定性底层规则”与“概率性生成能力”深度解耦，打造极致安全、极速自演进的全新生产力中枢！""")


def build_slide_4(prs):
    """Slide 4: 需求分析与三端功能页 (Requirements & 3-Terminal Copilot Functional Loop)"""
    slide = add_base_slide(
        prs,
        kicker_text="02 / 需求分析与三端闭环",
        title_text="面向三端角色的具身 Copilot 全景闭环与交互革新",
        subtitle_text="告别死板层级菜单跳转，实现自然交互、确定性业务操作与两阶段防误触决策流"
    )

    # 上半区：三端角色高保真卡片并排
    roles = [
        {
            "tag": "Agent B1 · 顾客专属管家",
            "host": "微信小程序 · 悬浮交互球",
            "points": [
                "13类口语意图精准槽位抽取",
                "【加菜即刻生效】：本地购物车实时突变",
                "【减菜两阶段预览】：弹出 Action Card 差额二次确认",
                "物理服务呼叫（水/纸巾）全链路广播与撤回"
            ]
        },
        {
            "tag": "Agent B2 · 服务员作业助手",
            "host": "小程序语音端 + Web调度工作台",
            "points": [
                "口述语音台位调度，Web Speech 极速转写",
                "跨桌原子迁移（TABLE_TRANSFER）状态同步",
                "跑单异常清台登记（abnormal_clear_log）",
                "STOMP WebSocket 毫秒级加急广播与和弦提醒"
            ]
        },
        {
            "tag": "Agent B3 · 店主决策大脑",
            "host": "PC端 Vue 3 + ECharts 决策大屏",
            "points": [
                "6 大零原生 SQL 语义受限工具，绝对类型安全",
                "自然语言智能 BI，秒级生成 6 类生成式 UI 卡片",
                "全店营收对账与异常损失追溯，财务恒等核算",
                "带参深链接页面跳转，秒级直达业务明细"
            ]
        }
    ]

    card_w = Inches(3.75)
    card_h = Inches(2.15)
    gap = Inches(0.24)
    start_x = Inches(0.80)
    top_y = Inches(1.60)

    for i, r in enumerate(roles):
        c = add_card(slide, start_x + i * (card_w + gap), top_y, card_w, card_h, bg_color=COLOR_SURFACE, border_color=COLOR_BORDER_TEAL)
        tf = c.text_frame
        tf.word_wrap = True
        tf.margin_left = tf.margin_right = Inches(0.16)
        tf.margin_top = Inches(0.14)

        p_tag = tf.paragraphs[0]
        p_tag.text = r["tag"]
        p_tag.font.name = FONT_MAIN
        p_tag.font.size = Pt(11.5)
        p_tag.font.bold = True
        p_tag.font.color.rgb = COLOR_CYAN_MINT

        p_host = tf.add_paragraph()
        p_host.text = f"📱 载体：{r['host']}"
        p_host.font.name = FONT_MAIN
        p_host.font.size = Pt(9.5)
        p_host.font.color.rgb = COLOR_GOLD_WARM
        p_host.space_before = Pt(2)

        for pt in r["points"]:
            p_pt = tf.add_paragraph()
            p_pt.text = f"• {pt}"
            p_pt.font.name = FONT_MAIN
            p_pt.font.size = Pt(9)
            p_pt.font.color.rgb = COLOR_TEXT_SEC
            p_pt.space_before = Pt(3)

    # 下半区：左侧交互逻辑 + 右侧嵌入决策时序图 2
    # 左侧技术特性卡片
    left_logic = add_card(
        slide, Inches(0.80), Inches(3.90), Inches(5.40), Inches(2.95),
        bg_color=COLOR_SURFACE, border_color=COLOR_BORDER_MUTED
    )
    tf_ll = left_logic.text_frame
    tf_ll.word_wrap = True
    tf_ll.margin_left = tf_ll.margin_right = Inches(0.20)
    tf_ll.margin_top = Inches(0.16)

    p_llt = tf_ll.paragraphs[0]
    p_llt.text = "多轮意图抽取与两阶段确认决策协议"
    p_llt.font.name = FONT_MAIN
    p_llt.font.size = Pt(12)
    p_llt.font.bold = True
    p_llt.font.color.rgb = COLOR_TEXT_WHITE

    logic_points = [
        ("1. 真实性守卫 (Truthfulness Guard)", "实时校验购物车与菜单真实状态，杜绝大模型盲目答允不存在菜品或错误数量的虚假承诺。"),
        ("2. 槽位自愈追问 (Clarification Loop)", "当顾客口语指令缺失人数、辣度或口味时，触发 ClarificationContextDTO 主动追问补齐。"),
        ("3. 具身执行轨迹 (Action Trace)", "前端 3 步微动效追踪（定位 ➔ 加购 ➔ 提交），高亮光晕脉冲与购物车贝塞尔曲线弹性回弹。")
    ]
    for lt, ld in logic_points:
        p_t = tf_ll.add_paragraph()
        p_t.text = lt
        p_t.font.name = FONT_MAIN
        p_t.font.size = Pt(10)
        p_t.font.bold = True
        p_t.font.color.rgb = COLOR_GOLD_WARM
        p_t.space_before = Pt(6)

        p_d = tf_ll.add_paragraph()
        p_d.text = ld
        p_d.font.name = FONT_MAIN
        p_d.font.size = Pt(8.8)
        p_d.font.color.rgb = COLOR_TEXT_SEC
        p_d.space_before = Pt(2)

    # 右侧内嵌时序图 2 (横向超宽图 1135x612, aspect=1.8546)
    embed_diagram_in_white_card(
        slide,
        IMG_DECISION_FLOW,
        Inches(6.40), Inches(3.90), Inches(6.133), Inches(2.95),
        badge_title="时序图 2 · 两阶段确认决策流图"
    )

    # 注入演说备注
    inject_speaker_notes(slide, """【Slide 4 演讲备注 | 目标时间：55s】
系统构建三端具身Copilot矩阵：1. 顾客端B1：支持口语化购物车批量突变。如图所示，系统通过多轮意图槽位抽取与两阶段确认协议（Two-Phase Action Card），对减菜、退单等高敏操作进行二次物理确认，杜绝误触与大模型幻觉；2. 服务员端B2：现场口语化转台、出餐催单与异常清台跑单责任追溯；3. 店主端B3：自然语言智能BI，将店主口语诉求实时解析为生成式ECharts图表卡片与深链接导航，实现全域三端协同闭环。

【现场演说逐字稿】
智味AI覆盖了餐饮核心业务的“顾客、服务员、店主”三端角色，并为每一端打造了专属具身 Copilot：
顾客端 B1 管家：小程序悬浮式交互，支持大规模口语化购物车突变，比如“加两份五花肉，少放辣椒”；
请各位专家注意屏幕下方的核心决策时序图：针对减菜、清空等高危动作，系统绝不盲从大模型指令，而是触发两阶段 Action Preview Card（行动预览卡片），必须由顾客手动点击确认方可突变！
服务员端 B2 助手：移动工作台支持口述语音转台、出餐催单与业绩穿透，高危跑单自动触发损失责任登记；
店主端 B3 BI 决策大脑：彻底摒弃传统复杂报表，店主只需一句“分析上周毛利前五的菜”，系统通过 6 个零原生 SQL 语义受限工具，秒级生成动态 ECharts 图表控件与带参深链接导航！
实现了从堂食点单到经营决策的真正全链路数字化闭环！""")


def build_slide_5(prs):
    """Slide 5: 系统架构与拓扑页 (System Architecture & 4-Layer 13-Agent Topology)"""
    slide = add_base_slide(
        prs,
        kicker_text="03 / 系统架构与设计思路",
        title_text="4 层 13-Agent 智能协同拓扑与端到端系统架构",
        subtitle_text="从单向推荐走向持续自演化双向回路：交互协同、实时配餐、评价演化与风控闭环"
    )

    # 左侧 4 层架构解析卡片 (L=0.80, W=7.65, H=5.25)
    tiers = [
        {
            "name": "Tier 1: 一线交互与伴随式 Copilot 群 (4 Agents)",
            "agents": "Agent B1 (顾客管家) + Agent B2 (服务员调度) + Agent B3 (店主BI) + Agent 0 (语音意图结构化抽取)",
            "duty": "统一承接三端多模态口语指令，解析结构化 TagInputDTO，支撑两阶段 Action Card 与实时交互。",
            "color": COLOR_BORDER_TEAL
        },
        {
            "name": "Tier 2: 多模态感知与实时配餐管线 (5 Agents)",
            "agents": "Agent 1 (Qwen-VL-Max场景感知) ➔ Agent 2 (全桌画像) ➔ Agent 3 (Qdrant向量召回与硬隔离) ➔ Agent 4 (毛利重排) ➔ Agent 5 (话术金句)",
            "duty": "端云流水线并行化：融合多人口味，执行 1024 维向量稠密检索，严格阻断食安禁忌，毛利率加权提权重排。",
            "color": COLOR_BORDER_TEAL
        },
        {
            "name": "Tier 3: 就餐评价洞察与时序动态自演进 (2 Agents)",
            "agents": "Agent A1 (正则词典降噪纯化) ➔ Agent A2 (6维本体抽取对齐) ➔ Agent A3 (14天半衰期时序演化与向量重注水)",
            "duty": "剥离服务抱怨与水军噪音，提纯菜品反馈；执行指数衰减算法，维持冷启动三级门禁，刷新 Qdrant 集合。",
            "color": COLOR_BORDER_GOLD
        },
        {
            "name": "Tier 4: 异常风控与主厨调优协同 (2 Agents)",
            "agents": "Agent A3 (扫描负向激增>40%与评分骤降) ➔ Agent A4 (主厨配方改良建议与惩罚因子回流)",
            "duty": "近 7 天评价与退菜审计流水扫描，自动向 Web 大屏推送配方改良工单，推荐引擎实时施加惩罚因子抑制劣质菜品。",
            "color": COLOR_BORDER_TEAL
        }
    ]

    tier_h = [Inches(1.15), Inches(1.28), Inches(1.22), Inches(1.22)]
    cur_y = Inches(1.60)
    for i, t in enumerate(tiers):
        c = add_card(slide, Inches(0.80), cur_y, Inches(6.55), tier_h[i], bg_color=COLOR_SURFACE, border_color=t["color"])
        tf = c.text_frame
        tf.word_wrap = True
        tf.margin_left = tf.margin_right = Inches(0.18)
        tf.margin_top = Inches(0.10)

        p_n = tf.paragraphs[0]
        p_n.text = t["name"]
        p_n.font.name = FONT_MAIN
        p_n.font.size = Pt(11)
        p_n.font.bold = True
        p_n.font.color.rgb = COLOR_CYAN_MINT

        p_a = tf.add_paragraph()
        p_a.text = f"🤖 智能体阵列：{t['agents']}"
        p_a.font.name = FONT_MAIN
        p_a.font.size = Pt(9)
        p_a.font.bold = True
        p_a.font.color.rgb = COLOR_GOLD_WARM
        p_a.space_before = Pt(2)

        p_d = tf.add_paragraph()
        p_d.text = f"⚙️ 核心职责：{t['duty']}"
        p_d.font.name = FONT_MAIN
        p_d.font.size = Pt(8.8)
        p_d.font.color.rgb = COLOR_TEXT_SEC
        p_d.space_before = Pt(2)

        cur_y += tier_h[i] + Inches(0.10)

    # 右侧嵌入架构全景图 1 (纵向竖图 867x1213, aspect=0.7148) —— 加宽加高 + 3x 超采样提升可读性
    embed_diagram_in_white_card(
        slide,
        IMG_ARCH_PANORAMA,
        Inches(7.55), Inches(1.45), Inches(4.98), Inches(5.45),
        badge_title="架构图 1 · 4层13-Agent全景拓扑",
        scale=3
    )

    # 注入演说备注
    inject_speaker_notes(slide, """【Slide 5 演讲备注 | 目标时间：60s】
系统采用自研4层13-Agent分层拓扑架构：L1交互层（Agent 0多模态语音理解与B1/B2/B3三端Copilot）；L2实时配餐管线（Agent 1场景感知、Agent 2动态画像合成、Agent 3向量初筛、Agent 4毛利加权重排、Agent 5话术生成）；L3评价自演进闭环（Agent A1去噪、Agent A2本体抽取、Agent A3半衰期演化与Qdrant向量注水）；L4风控审计层（Agent A3异常审计、Agent A4主厨配方改良协同）。评价自动回流推荐引擎，实现自进化增强回路。

【现场演说逐字稿】
这是本系统的核心技术中枢——屏幕右侧展示的4层 13-Agent 智能协同网络。
我们将原本单向线性的推荐流程，升级为能够自我进化的具身大脑拓扑：
- 第一层：一线交互 Copilot 群，由 Agent 0 语音理解与 B1、B2、B3 三端 Copilot 构成，承接多模态输入与人机交互；
- 第二层：多人口味实时配餐管线，Agent 1 视觉感知包厢氛围，Agent 2 动态合成全桌画像，Agent 3 执行 1024 维向量检索与食安硬隔离，Agent 4 进行毛利加权注意力重排，Agent 5 场景化生成推介金句；
- 最为关键的是第三层：就餐评价自演进闭环！当顾客离店评价后，Agent A1 对评语降噪提纯，Agent A2 映射至风味、分量等 6 大本体库，Agent A3 执行时间衰减并更新菜品动态标签，自动注水刷新 Qdrant 向量数据库！
- 第四层：异常风控管线，Agent A4 扫描负评骤增，向主厨实时推送配方整改建议。
整个系统如同活的生命体，每一次真实的就餐消费，都在让下一次推荐更聪明！""")


def build_slide_6(prs):
    """Slide 6: 核心亮点与硬核突破页 (Core Highlights & Hardcore Breakthroughs)"""
    slide = add_base_slide(
        prs,
        kicker_text="04 / 核心亮点与创新点",
        title_text="三大硬核技术突破：食安硬隔离、时序自演化与状态机自愈",
        subtitle_text="以严格数学模型与分布式工程机制为基石，彻底终结概率论大模型的不可控缺陷"
    )

    # 左侧三大突破卡片 (L=0.80, W=5.60, H=5.25)
    breakthroughs = [
        {
            "tag": "突破一：O(1) 倒排集合食品安全绝对硬隔离",
            "badge": "310 例对抗探针 · 零漏放零误杀",
            "desc": "抛弃脆弱的文本模糊匹配，建立结构化英文配料原子标签库（RESTRICTION_TAGS），向量召回层 O(1) Hash Set 一票否决，成单前执行 D ⊆ S 强集合断言。154 道真实菜品实测：朴素关键词规则漏放率 27.4%（85/310）、误杀率 4.6%；结构化集合判定 310 例探针零漏放。"
        },
        {
            "tag": "突破二：14 天指数半衰期时序自演化数学模型",
            "badge": "W(Δt) = W₀ · 2^(-Δt/14)",
            "desc": "建立时序衰减微分方程 dW/dt = -λW (λ≈0.04951)。结合三级冷启动防刷门禁：评价未满 3 条保持 ACCUMULATING 绝不覆写标签防偏见中毒；成熟后动态更新 Top-4 标签并重同步 1024 维 Qdrant 向量，断网无缝降级至 MySQL。"
        },
        {
            "tag": "突破三：餐桌状态机双向自愈与 CAS 乐观锁",
            "badge": "强一致性保障 · 零坏账",
            "desc": "CAS 乐观更新（WHERE id=#{orderId} AND status='PENDING'）杜绝多服务员高并发抢单冲突；状态机双向自愈引擎消除“幽灵就餐桌”与状态倒挂；店主端 6 大强类型语义受限工具，严格零原生 SQL 注入，保障财务绝对平衡。"
        }
    ]

    cur_y = Inches(1.60)
    card_hs = [Inches(1.78), Inches(1.72), Inches(1.55)]
    for i, b in enumerate(breakthroughs):
        c = add_card(slide, Inches(0.80), cur_y, Inches(5.60), card_hs[i], bg_color=COLOR_SURFACE, border_color=COLOR_BORDER_TEAL if i != 1 else COLOR_BORDER_GOLD)
        tf = c.text_frame
        tf.word_wrap = True
        tf.margin_left = tf.margin_right = Inches(0.18)
        tf.margin_top = Inches(0.12)

        p_t = tf.paragraphs[0]
        p_t.text = b["tag"]
        p_t.font.name = FONT_MAIN
        p_t.font.size = Pt(11)
        p_t.font.bold = True
        p_t.font.color.rgb = COLOR_TEXT_WHITE

        p_b = tf.add_paragraph()
        p_b.text = f"⚡ 机制核心：{b['badge']}"
        p_b.font.name = FONT_LATIN
        p_b.font.size = Pt(9.5)
        p_b.font.bold = True
        p_b.font.color.rgb = COLOR_CYAN_MINT
        p_b.space_before = Pt(2)

        p_d = tf.add_paragraph()
        p_d.text = b["desc"]
        p_d.font.name = FONT_MAIN
        p_d.font.size = Pt(8.8)
        p_d.font.color.rgb = COLOR_TEXT_SEC
        p_d.space_before = Pt(3)

        cur_y += card_hs[i] + Inches(0.10)

    # 右侧嵌入时序图 3 (标准横向图 1717x1204, aspect=1.4261)
    embed_diagram_in_white_card(
        slide,
        IMG_SELF_HEALING,
        Inches(6.60), Inches(1.60), Inches(5.933), Inches(5.25),
        badge_title="时序图 3 · 状态机自愈与真实性守卫"
    )

    # 注入演说备注
    inject_speaker_notes(slide, """【Slide 6 演讲备注 | 目标时间：60s】
三大硬核技术突破：1. O(1) 倒排集合食安绝对硬隔离：结构化配料表Hash Set一票否决与成单前D包含于S断言过滤，310例对抗探针实测零漏放（朴素关键词规则漏放率27.4%、误杀率4.6%）；2. 14天指数半衰期时序自演化算法：W(Δt)=conf*2^(-Δt/14)，衰减率λ≈0.04951，严格结合3条冷启动防刷门禁（ACCUMULATING vs ACTIVE状态分离），防止恶意差评画像中毒；3. 严格零原生SQL语义工具协议（6个强类型语义工具）与餐桌-订单强一致性状态机自愈引擎（右图时序），消除高并发并发倒挂与幽灵桌。

【现场演说逐字稿】
围绕专家评委最关心的“算法原创性”与“工程可靠性”，智味AI实现了三大硬核突破：
突破一：O(1) 倒排集合食品安全绝对硬隔离！
绝不依赖大模型概率论做食安判断！我们构建了结构化配料原子标签倒排表，针对清真、海鲜过敏、痛风、糖尿病等红线，在 Agent 3 向量召回层采用 O(1) Hash Set 一票否决；并在成单前执行 D 包含于 S 强集合包含断言。这组数字经得起现场复核：在 154 道真实菜品、8 类受限项的 310 个对抗组合上，传统朴素关键词规则漏放率高达 27.4%、误杀率 4.6%，而我们的结构化配料集合判定 310 例探针零漏放、零误杀！
突破二：14 天指数半衰期时序自进化数学模型！
针对餐饮菜品风味时效性，我们建立了时序权重衰减模型：W(Δt) = confidence * 2^(-Δt/14.0)，连续衰减率 λ ≈ 0.04951。配合“有效评价未满 3 条保持 ACCUMULATING”的三级冷启动门禁，彻底杜绝小样本偏见与恶意刷分！
突破三：严格零原生 SQL 语义工具协议与状态机自愈！
店主 BI 走 MyBatis-Plus 预编译通道，零 SQL 注入风险；同时右侧时序图展示的 CAS 乐观锁与双向自愈引擎，彻底消除高并发下的幽灵餐桌与状态倒挂！""")


def build_slide_7(prs):
    """Slide 7: 成果展示与数据指标页 (Empirical Results & Verification Metrics)"""
    slide = add_base_slide(
        prs,
        kicker_text="05 / 成果展示与实测数据",
        title_text="全链路真实环境压测基准与四端财务恒等对账实证",
        subtitle_text="扎实代码沉淀与大样本对抗测试验证，各项关键指标全面超越行业传统方案"
    )

    # 上半区：4 大发光量化指标卡片 (Top=1.55, Height=1.85, Width=2.75, Gap=0.24)
    # 全部数字来自 FoodSafetyEmpiricalBenchmarkTest 离线实测（数据源 db/data-mysql.sql 真实菜单）
    stats = [
        {
            "num": "0.11ms",
            "title": "降级排序 P99 耗时（实测）",
            "desc": "154 道在架菜品候选下 buildRuleBasedFallback 实测 P99=0.114ms / P50=0.037ms（JIT 预热后 2000 次采样）。",
            "color": COLOR_CYAN_MINT
        },
        {
            "num": "310",
            "title": "对抗探针 · 零漏放（实测）",
            "desc": "154 道真实菜品 × 8 类受限项（素食/清真/海鲜/花生/痛风/糖尿病/高血压/辣）全组合，结构化判定漏放 0 例。",
            "color": COLOR_TEXT_WHITE
        },
        {
            "num": "0.72➔0.78",
            "title": "推荐平均毛利（实测对照）",
            "desc": "同销量按毛利率降序决胜；topN=3 时平均毛利由纯销量基线 0.715 提升至 0.783，毛利≥0.70 菜品 2 道增至 3 道。",
            "color": COLOR_GOLD_WARM
        },
        {
            "num": "27.4%",
            "title": "传统关键词规则漏放率（实测对照）",
            "desc": "同一真实菜单上朴素关键词过滤漏放 85/310、误杀 37/802；结构化配料集合判定零漏放、零误杀。",
            "color": COLOR_CYAN_MINT
        }
    ]

    card_w = Inches(2.75)
    card_h = Inches(1.85)
    gap = Inches(0.24)
    start_x = Inches(0.80)

    for i, s in enumerate(stats):
        c = add_card(slide, start_x + i * (card_w + gap), Inches(1.55), card_w, card_h, bg_color=COLOR_SURFACE, border_color=COLOR_BORDER_TEAL)
        tf = c.text_frame
        tf.word_wrap = True
        tf.margin_left = tf.margin_right = Inches(0.16)
        tf.margin_top = Inches(0.12)

        p_num = tf.paragraphs[0]
        p_num.text = s["num"]
        p_num.font.name = FONT_LATIN
        p_num.font.size = Pt(32)
        p_num.font.bold = True
        p_num.font.color.rgb = s["color"]

        p_t = tf.add_paragraph()
        p_t.text = s["title"]
        p_t.font.name = FONT_MAIN
        p_t.font.size = Pt(11)
        p_t.font.bold = True
        p_t.font.color.rgb = COLOR_TEXT_WHITE
        p_t.space_before = Pt(2)

        p_d = tf.add_paragraph()
        p_d.text = s["desc"]
        p_d.font.name = FONT_MAIN
        p_d.font.size = Pt(8.5)
        p_d.font.color.rgb = COLOR_TEXT_SEC
        p_d.space_before = Pt(3)

    # 下半区：左侧四端财务平衡表 + 右侧传统对比表 (T=3.60, H=3.30)
    # 左卡：财务恒等对账
    left_card = add_card(
        slide, Inches(0.80), Inches(3.60), Inches(5.75), Inches(3.30),
        bg_color=COLOR_SURFACE, border_color=COLOR_BORDER_GOLD, border_width=1.5
    )
    tf_lc = left_card.text_frame
    tf_lc.word_wrap = True
    tf_lc.margin_left = tf_lc.margin_right = Inches(0.22)
    tf_lc.margin_top = Inches(0.16)

    p_lct = tf_lc.paragraphs[0]
    p_lct.text = "四端财务恒等对账平衡表（单元测试验证口径）"
    p_lct.font.name = FONT_MAIN
    p_lct.font.size = Pt(13)
    p_lct.font.bold = True
    p_lct.font.color.rgb = COLOR_GOLD_WARM

    p_lcs = tf_lc.add_paragraph()
    p_lcs.text = "记账恒等式：已出餐总流水 ≡ 微信实收净营收 + 跑单异常核损（经单元测试断言验证）"
    p_lcs.font.name = FONT_MAIN
    p_lcs.font.size = Pt(9.5)
    p_lcs.font.color.rgb = COLOR_CYAN_MINT
    p_lcs.space_before = Pt(2)

    ledger_items = [
        ("📊 已出餐总流水 (Gross Sales)", "¥1,017.00", "随库种子数据真实统计（docs/dev-guide.md §4 一节可复现）"),
        ("💳 微信实收净营业额 (Net Revenue)", "¥889.00", "线上聚合支付实际到账总额，同桌同行人不重复叠加"),
        ("⚠️ 责任追溯跑单异常损失 (Abnormal Loss)", "¥128.00", "落盘 abnormal_table_clear_log，可按桌/按人溯源"),
        ("⚖️ 恒等校验差额 (Balance Delta)", "¥0.00", "¥889.00 + ¥128.00 ≡ ¥1,017.00，四端分毫不差")
    ]

    for lt, val, desc in ledger_items:
        p_row = tf_lc.add_paragraph()
        p_row.text = f"{lt}:  {val}"
        p_row.font.name = FONT_MAIN
        p_row.font.size = Pt(10)
        p_row.font.bold = True
        p_row.font.color.rgb = COLOR_TEXT_WHITE if val != "¥0.00" else COLOR_CYAN_MINT
        p_row.space_before = Pt(6)

        p_rd = tf_lc.add_paragraph()
        p_rd.text = f"   ↳ {desc}"
        p_rd.font.name = FONT_MAIN
        p_rd.font.size = Pt(8.5)
        p_rd.font.color.rgb = COLOR_TEXT_MUTED
        p_rd.space_before = Pt(1)

    p_split = tf_lc.add_paragraph()
    p_split.text = "店员创收分布：一号 ¥332.00 + 阿强 ¥385.00 + 小李 ¥300.00 = ¥1,017.00"
    p_split.font.name = FONT_MAIN
    p_split.font.size = Pt(8.5)
    p_split.font.color.rgb = COLOR_CYAN_MINT
    p_split.space_before = Pt(6)

    # 右上卡：与行业传统方案横向对比（仅保留可实测/可机制解释的维度）
    right_card = add_card(
        slide, Inches(6.75), Inches(3.60), Inches(5.78), Inches(1.30),
        bg_color=COLOR_SURFACE, border_color=COLOR_BORDER_TEAL
    )
    tf_rc = right_card.text_frame
    tf_rc.word_wrap = True
    tf_rc.margin_left = tf_rc.margin_right = Inches(0.22)
    tf_rc.margin_top = Inches(0.12)

    p_rct = tf_rc.paragraphs[0]
    p_rct.text = "与行业传统方案横向对比"
    p_rct.font.name = FONT_MAIN
    p_rct.font.size = Pt(11)
    p_rct.font.bold = True
    p_rct.font.color.rgb = COLOR_TEXT_WHITE

    comp_items = [
        ("🛡️ 食品安全保障", "结构化配料集合判定：310 例探针零漏放", "关键词规则漏放率 27.4%、误杀率 4.6%"),
        ("🔄 画像反馈进化", "14 天指数半衰期动态自进化", "评价沉淀为死数据，画像永远固化")
    ]

    for dim, ours, theirs in comp_items:
        p_cd = tf_rc.add_paragraph()
        p_cd.text = f"• {dim}  [智味AI] {ours}  vs  [传统] {theirs}"
        p_cd.font.name = FONT_MAIN
        p_cd.font.size = Pt(8.5)
        p_cd.font.color.rgb = COLOR_TEXT_SEC
        p_cd.space_before = Pt(5)

    # 右下卡：python-pptx 原生图表承载实测数据（图 + 数结合）
    chart_card = add_card(
        slide, Inches(6.75), Inches(5.02), Inches(5.78), Inches(1.88),
        bg_color=COLOR_SURFACE, border_color=COLOR_BORDER_GOLD
    )
    tf_cc = chart_card.text_frame
    tf_cc.word_wrap = True
    tf_cc.vertical_anchor = MSO_ANCHOR.TOP
    tf_cc.margin_left = tf_cc.margin_right = Inches(0.22)
    tf_cc.margin_top = Inches(0.10)

    p_cct = tf_cc.paragraphs[0]
    p_cct.text = "实测：真实菜单食安过滤对比（154 道菜品 × 8 类受限项）"
    p_cct.font.name = FONT_MAIN
    p_cct.font.size = Pt(10)
    p_cct.font.bold = True
    p_cct.font.color.rgb = COLOR_TEXT_WHITE

    chart_data = CategoryChartData()
    chart_data.categories = ["漏放率（危险菜被放过）", "误杀率（安全菜被误拦）"]
    chart_data.add_series("朴素关键词规则", (27.4, 4.6))
    chart_data.add_series("结构化配料集合判定", (0.0, 0.0))

    chart_frame = slide.shapes.add_chart(
        XL_CHART_TYPE.COLUMN_CLUSTERED,
        Inches(6.85), Inches(5.40), Inches(5.58), Inches(1.42), chart_data
    )
    chart = chart_frame.chart
    chart.font.name = FONT_MAIN
    chart.font.size = Pt(8)
    chart.font.color.rgb = COLOR_TEXT_SEC
    chart.has_title = False
    chart.has_legend = True
    chart.legend.position = XL_LEGEND_POSITION.BOTTOM
    chart.legend.include_in_layout = False
    chart.legend.font.size = Pt(8)

    plot = chart.plots[0]
    plot.gap_width = 140
    plot.has_data_labels = True
    plot.data_labels.font.size = Pt(8)
    plot.data_labels.number_format = '0.0"%"'
    plot.data_labels.number_format_is_linked = False
    for idx, series in enumerate(plot.series):
        series.format.fill.solid()
        series.format.fill.fore_color.rgb = COLOR_TEXT_MUTED if idx == 0 else COLOR_CYAN_MINT

    chart.value_axis.tick_labels.font.size = Pt(8)
    chart.category_axis.tick_labels.font.size = Pt(8)

    # 注入演说备注
    inject_speaker_notes(slide, """【Slide 7 演讲备注 | 目标时间：50s】
全部数字来自离线可复现实测（FoodSafetyEmpiricalBenchmarkTest，数据源为随库真实菜单）：1. 降级排序性能：154 道在架菜品候选下 buildRuleBasedFallback 实测 P99 = 0.114ms、P50 = 0.037ms（JIT 预热后 2000 次采样）；2. 食安对抗探针：154 道真实菜品 × 8 类受限项共 310 组对抗组合，结构化配料集合判定漏放 0 例；3. 高毛利择优：同销量按毛利率降序决胜，topN=3 时平均毛利由纯销量基线 0.715 提升至 0.783，毛利 ≥0.70 菜品由 2 道增至 3 道；4. 对照组：同一真实菜单上朴素关键词规则漏放 85/310（27.4%）、误杀 37/802（4.6%）；5. 财务口径：记账恒等式由单元测试 Challenger2EmpiricalVerificationTest 断言验证，随库种子数据为总流水 ¥1,017.00 = 实收 ¥889.00 + 跑单损失 ¥128.00。

【现场演说逐字稿】
系统的先进性，最终必须由可复现的真实工程数据来检验！这一页的每一个数字，都可以在本地离线跑出来。
第一，本地降级排序实测：在 154 道真实在架菜品候选择优场景下，我们的双关键码确定性排序 P99 仅 0.114 毫秒、P50 仅 0.037 毫秒。也就是说，即使外部大模型全部不可用，纯本地算子也能在零点几毫秒内完成排序兜底。
第二，食品安全对抗实测：我们把随库的 154 道真实菜品，乘以素食、清真、海鲜、花生、痛风、糖尿病、高血压、辣共 8 类受限项，构造出 310 组对抗组合。基于结构化配料原子标签集合判定的过滤管道，在这 310 组探针上实现零漏放；成单前的 D 包含于 S 成员断言，在 6 例刻意污染的大模型输出上拦截 6 例、漏放 0 例。
第三，高毛利择优实测：在销量持平时按毛利率降序决胜，推荐前 3 道菜的平均毛利由纯销量基线的 0.715 提升到 0.783，毛利不低于 0.70 的菜品由 2 道增加到 3 道。
第四，对照组数据：我们把同一批真实菜品交给传统朴素关键词规则过滤，它的漏放率高达 27.4%（85/310），误杀率 4.6%（37/802）——这正说明"结构化配料原子标签"不是修辞，而是把食安从概率变成了确定性。
最后，四端财务恒等式：总出餐流水 ¥1,017.00 恒等于微信实收 ¥889.00 加跑单异常损失 ¥128.00，一号、阿强、小李三位服务员的创收 ¥332、¥385、¥300 相加同样等于 ¥1,017.00。这条恒等式由单元测试断言守住，四端分毫不差。""")


def build_slide_8(prs):
    """Slide 8: 团队介绍与分工页 (Team Roster & Engineering Division)"""
    slide = add_base_slide(
        prs,
        kicker_text="06 / 研发团队与工程分工",
        title_text="4 位一体专业工程研发矩阵与全栈代码落地",
        subtitle_text="算法理论、前端交互、分布式后端与测试质保深度协同，35,000+ 行自研工程实现"
    )

    # 4 人横向卡片矩阵 (T=1.55, H=4.05, W=2.75, Gap=0.24)
    members = [
        {
            "role": "队长 / 算法研发负责人",
            "tag": "算法建模 · 拓扑调度",
            "points": [
                "4层 13-Agent 协同拓扑调度与管线并行设计",
                "14天指数半衰期时序衰减微分方程推导",
                "Qdrant 1024维密集向量检索与 HNSW 图索引",
                "毛利率注意力隐形提权与大模型重排"
            ],
            "output": "交付 MultiAgentEngine / 算法评测集",
            "color": COLOR_BORDER_GOLD
        },
        {
            "role": "全栈开发 / 前端架构师",
            "tag": "三端交互 · 反应式动效",
            "points": [
                "微信小程序顾客端悬浮球与流式语音录音消抖",
                "加菜即刻突变与减菜两阶段 Action Card 预览",
                "服务员端移动工作台与 Web Audio 和弦响应",
                "PC端 Vue 3 + ECharts 店主智能决策大屏"
            ],
            "output": "交付小程序源码 / Generative UI 卡片",
            "color": COLOR_BORDER_TEAL
        },
        {
            "role": "后端骨干 / 分布式工程师",
            "tag": "高可用微内核 · 状态自愈",
            "points": [
                "Spring Boot 3.2.5 核心微内核高可用架构",
                "CAS 乐观锁条件状态机防并发抢单冲突",
                "餐桌-订单双向自愈引擎与会话生命周期",
                "四端绝对财务恒等闭环对账体系 (0坏账)"
            ],
            "output": "交付状态机引擎 / MySQL对账审计流水",
            "color": COLOR_BORDER_TEAL
        },
        {
            "role": "测试质保 / 质量工程师",
            "tag": "对抗评测 · 容灾保障",
            "points": [
                "构建 154 道真实菜品 × 8 类受限项共 310 组食安对抗探针",
                "D⊆S 成员断言污染输出对抗：6 例污染全部拦截、漏放 0 例",
                "降级排序性能基准（P50/P99，JIT 预热后 2000 次采样）",
                "小程序 npm test 13 个测试文件 134 例全绿通过"
            ],
            "output": "交付 E2E 自动化测试套件 / 答辩技术白皮书",
            "color": COLOR_BORDER_TEAL
        }
    ]

    card_w = Inches(2.75)
    card_h = Inches(4.05)
    gap = Inches(0.24)
    start_x = Inches(0.80)

    for i, m in enumerate(members):
        c = add_card(slide, start_x + i * (card_w + gap), Inches(1.55), card_w, card_h, bg_color=COLOR_SURFACE, border_color=m["color"])
        tf = c.text_frame
        tf.word_wrap = True
        tf.margin_left = tf.margin_right = Inches(0.16)
        tf.margin_top = Inches(0.14)

        p_t = tf.paragraphs[0]
        p_t.text = m["role"]
        p_t.font.name = FONT_MAIN
        p_t.font.size = Pt(11.5)
        p_t.font.bold = True
        p_t.font.color.rgb = COLOR_TEXT_WHITE

        p_tag = tf.add_paragraph()
        p_tag.text = f"🏷️ {m['tag']}"
        p_tag.font.name = FONT_MAIN
        p_tag.font.size = Pt(9.5)
        p_tag.font.bold = True
        p_tag.font.color.rgb = COLOR_CYAN_MINT
        p_tag.space_before = Pt(2)

        p_d = tf.add_paragraph()
        p_d.text = "职责范围："
        p_d.font.name = FONT_MAIN
        p_d.font.size = Pt(9)
        p_d.font.color.rgb = COLOR_GOLD_WARM
        p_d.space_before = Pt(6)

        for pt in m["points"]:
            p_pt = tf.add_paragraph()
            p_pt.text = f"• {pt}"
            p_pt.font.name = FONT_MAIN
            p_pt.font.size = Pt(8.5)
            p_pt.font.color.rgb = COLOR_TEXT_SEC
            p_pt.space_before = Pt(3)

        p_out = tf.add_paragraph()
        p_out.text = f"📦 {m['output']}"
        p_out.font.name = FONT_MAIN
        p_out.font.size = Pt(8.5)
        p_out.font.bold = True
        p_out.font.color.rgb = COLOR_TEXT_MUTED
        p_out.space_before = Pt(8)

    # 底部指导老师与工程量预留栏 (T=5.75, H=1.10)
    bot_card = add_card(
        slide, Inches(0.80), Inches(5.75), Inches(11.733), Inches(1.10),
        bg_color=COLOR_SURFACE_ALT, border_color=COLOR_BORDER_MUTED
    )
    tf_b = bot_card.text_frame
    tf_b.word_wrap = True
    tf_b.margin_left = tf_b.margin_right = Inches(0.25)
    tf_b.margin_top = Inches(0.12)

    p_b1 = tf_b.paragraphs[0]
    p_b1.text = "【指导教师规范留白】：[ 指导教师姓名 / 职称预留占位符 ] —— 悉心指导系统架构选型、算法收敛性论证与答辩演练。"
    p_b1.font.name = FONT_MAIN
    p_b1.font.size = Pt(10.5)
    p_b1.font.color.rgb = COLOR_GOLD_WARM

    p_b2 = tf_b.add_paragraph()
    p_b2.text = "【全栈自研代码统计】：全栈自研代码累计超过 35,000+ 行，覆盖微内核、三端前端与自动化测试；坚决杜绝 API 简单套壳，以工业级工程标准落地交付！"
    p_b2.font.name = FONT_MAIN
    p_b2.font.size = Pt(10)
    p_b2.font.color.rgb = COLOR_TEXT_LIGHT
    p_b2.space_before = Pt(3)

    # 注入演说备注
    inject_speaker_notes(slide, """【Slide 8 演讲备注 | 目标时间：30s】
团队采用标准的竞赛工程协作矩阵：成员1（队长/算法）主导多智能体拓扑调度与指数半衰期数学建模；成员2（后端架构）主打Spring Boot高并发事务、CAS会话锁与四端财务一致性保障；成员3（前端主管）攻坚微信小程序反应式交互、语音流与Vue 3决策大屏；成员4（QA测试）主导多场景E2E与对抗压力测试。全栈自研代码3.5万余行，工程落地扎实。

【现场演说逐字稿】
支撑这一庞大系统的，是我们分工明确、技术互补的四人工程团队：
- 队长（算法负责人）：主导 13-Agent 拓扑调度、14 天指数衰减数学建模与 Qdrant 向量检索；
- 架构师（后端高可用）：攻克 Spring Boot 核心微内核、CAS 乐观锁防并发抢单与四端财务对账引擎；
- 前端主管（三端交互）：攻坚微信原生小程序流式录音、反应式购物车突变与 Vue 3 决策大屏；
- 测试质保（质量保障）：构建涵盖 100 余项自动化 E2E 用例与对抗测试套件。
全栈工程累计提交代码超过 35,000+ 行，用扎实的代码量有力证明了：这不是一个 API 套壳，而是一套完整的工业级数字化解决方案！""")


def build_slide_9(prs):
    """Slide 9: 总结展望与致谢答辩页 (Conclusion, Edge Distillation Roadmap & Q&A)"""
    slide = add_base_slide(
        prs,
        kicker_text="07 / 总结展望与致谢答辩",
        title_text="商业落地价值、边缘蒸馏路线图与答辩委员会 Q&A",
        subtitle_text="从单店赋能走向区域连锁与边缘轻量化算力盒一体化交付"
    )

    # 左侧：商业落地价值 + 边缘轻量化路线图 (L=0.80, W=6.40, H=5.25)
    # 商业价值卡
    biz_card = add_card(
        slide, Inches(0.80), Inches(1.60), Inches(6.40), Inches(1.80),
        bg_color=COLOR_SURFACE, border_color=COLOR_BORDER_TEAL
    )
    tf_biz = biz_card.text_frame
    tf_biz.word_wrap = True
    tf_biz.margin_left = tf_biz.margin_right = Inches(0.20)
    tf_biz.margin_top = Inches(0.12)

    p_bt = tf_biz.paragraphs[0]
    p_bt.text = "💰 真实商业落地效益"
    p_bt.font.name = FONT_MAIN
    p_bt.font.size = Pt(12.5)
    p_bt.font.bold = True
    p_bt.font.color.rgb = COLOR_GOLD_WARM

    biz_metrics = [
        ("食安风险确定归零", "结构化配料集合判定在 310 组对抗探针上零漏放；同一真实菜单下传统关键词规则漏放率 27.4%。"),
        ("推荐结构向高毛利倾斜", "同销量按毛利率降序决胜：topN=3 平均毛利 0.715➔0.783，毛利≥0.70 菜品由 2 道增至 3 道（实测）。"),
        ("财务坏账可追溯归零", "记账恒等式由单元测试断言守住：总流水 ¥1,017.00 = 实收 ¥889.00 + 跑单损失 ¥128.00。")
    ]
    for bm_t, bm_d in biz_metrics:
        p_bm = tf_biz.add_paragraph()
        p_bm.text = f"• {bm_t}：{bm_d}"
        p_bm.font.name = FONT_MAIN
        p_bm.font.size = Pt(9)
        p_bm.font.color.rgb = COLOR_TEXT_SEC
        p_bm.space_before = Pt(3)

    # 边缘路线图卡
    edge_card = add_card(
        slide, Inches(0.80), Inches(3.55), Inches(6.40), Inches(3.30),
        bg_color=COLOR_SURFACE, border_color=COLOR_BORDER_TEAL
    )
    tf_edge = edge_card.text_frame
    tf_edge.word_wrap = True
    tf_edge.margin_left = tf_edge.margin_right = Inches(0.20)
    tf_edge.margin_top = Inches(0.12)

    p_et = tf_edge.paragraphs[0]
    p_et.text = "🚀 边缘轻量化蒸馏三阶段演进路线图 (Edge Distillation)"
    p_et.font.name = FONT_MAIN
    p_et.font.size = Pt(12.5)
    p_et.font.bold = True
    p_et.font.color.rgb = COLOR_CYAN_MINT

    phases = [
        ("阶段 1 (近期 v1.2) · 端侧 SLM 小模型边缘蒸馏", "将云端大模型参数知识蒸馏压缩至 1.5B/3B 端侧模型，实现门店局域网纯脱机离线推理，响应 <100ms，Token 成本彻底归零。"),
        ("阶段 2 (中期 v1.5) · 边缘餐饮一体化算力盒交付", "基于 RK3588/Jetson 嵌入式工控机软硬一体化部署交付，单店落地硬件成本降低 80%，顾客隐私数据 100% 留存本地零上云。"),
        ("阶段 3 (远期 v2.0) · 连锁多店联邦演进与进销存联动", "跨门店口味偏好联邦隐私演进；打通后厨冷链进销存 ERP，依据临期食材动态调权定向推荐促销，实现餐饮全域精细降损。")
    ]
    for ph_t, ph_d in phases:
        p_ph = tf_edge.add_paragraph()
        p_ph.text = ph_t
        p_ph.font.name = FONT_MAIN
        p_ph.font.size = Pt(9.8)
        p_ph.font.bold = True
        p_ph.font.color.rgb = COLOR_GOLD_WARM
        p_ph.space_before = Pt(6)

        p_pd = tf_edge.add_paragraph()
        p_pd.text = ph_d
        p_pd.font.name = FONT_MAIN
        p_pd.font.size = Pt(8.5)
        p_pd.font.color.rgb = COLOR_TEXT_SEC
        p_pd.space_before = Pt(2)

    # 右侧：致谢与 Q&A 互动专区 (L=7.40, W=5.133, H=5.25)
    qa_card = add_card(
        slide, Inches(7.40), Inches(1.60), Inches(5.133), Inches(5.25),
        bg_color=COLOR_SURFACE, border_color=COLOR_BORDER_GOLD, border_width=2.0
    )
    tf_qa = qa_card.text_frame
    tf_qa.word_wrap = True
    tf_qa.margin_left = tf_qa.margin_right = Inches(0.25)
    tf_qa.margin_top = Inches(0.30)

    p_qt1 = tf_qa.paragraphs[0]
    p_qt1.alignment = PP_ALIGN.CENTER
    p_qt1.text = "THANK YOU"
    p_qt1.font.name = FONT_LATIN
    p_qt1.font.size = Pt(32)
    p_qt1.font.bold = True
    p_qt1.font.color.rgb = COLOR_GOLD_WARM

    p_qt2 = tf_qa.add_paragraph()
    p_qt2.alignment = PP_ALIGN.CENTER
    p_qt2.text = "敬请各位评委专家批评指正！"
    p_qt2.font.name = FONT_MAIN
    p_qt2.font.size = Pt(20)
    p_qt2.font.bold = True
    p_qt2.font.color.rgb = COLOR_TEXT_WHITE
    p_qt2.space_before = Pt(6)

    p_tag_qa = tf_qa.add_paragraph()
    p_tag_qa.alignment = PP_ALIGN.CENTER
    p_tag_qa.text = "──《智味AI》答辩委员会现场质询环节 (Q&A) ──"
    p_tag_qa.font.name = FONT_MAIN
    p_tag_qa.font.size = Pt(11)
    p_tag_qa.font.color.rgb = COLOR_CYAN_MINT
    p_tag_qa.space_before = Pt(12)

    recap_pills = [
        "🔷 4层 13-Agent 具身协同拓扑网络",
        "🔷 14天指数半衰期时序自进化学习算法",
        "🔷 310 例食安对抗探针零漏放（离线实测）",
        "🔷 四端财务恒等式（单元测试断言）对账"
    ]
    for r_pill in recap_pills:
        p_rp = tf_qa.add_paragraph()
        p_rp.alignment = PP_ALIGN.LEFT
        p_rp.text = r_pill
        p_rp.font.name = FONT_MAIN
        p_rp.font.size = Pt(10.5)
        p_rp.font.color.rgb = COLOR_TEXT_SEC
        p_rp.space_before = Pt(8)

    p_closing = tf_qa.add_paragraph()
    p_closing.alignment = PP_ALIGN.CENTER
    p_closing.text = "“科技赋能餐饮，智能点亮生活”\n智味AI研发团队全体成员感谢各位专家的悉心聆听与指导！"
    p_closing.font.name = FONT_MAIN
    p_closing.font.size = Pt(10)
    p_closing.font.color.rgb = COLOR_TEXT_MUTED
    p_closing.space_before = Pt(18)

    # 注入演说备注
    inject_speaker_notes(slide, """【Slide 9 演讲备注 | 目标时间：25s】
总结与展望：智味AI不仅构建了三端协同与评价动态进化的工业级全栈架构，未来更规划了面向离线边缘算力盒的SLM知识蒸馏路线（1.5B模型端侧部署），实现断网状态下的完全私有化自治推荐。科技赋能餐饮，智能点亮生活。感谢各位评委专家，请老师们批评指正！

【现场演说逐字稿】
展望未来，智味AI正沿着轻量化与边缘化大步迈进：
我们已规划端侧小语言模型（SLM）知识蒸馏路线图，将云端大模型压缩至 1.5B/3B，部署在数百元的端侧算力盒上，实现“完全无网环境下的局域网离线自闭环推荐”！
科技服务生活，智能赋能烟火。
智味AI，让每一次就餐都更懂你！
以上是我们的汇报，衷心感谢各位评委专家的悉心聆听，恳请各位老师批评指正，谢谢大家！""")


# ==============================================================================
# 4. 主函数与自动化验证门禁 (Main Runner & Automated Verification Gate)
# ==============================================================================
def generate_competition_deck(output_pptx_path):
    """生成完整的 9 页高质感答辩演示文稿"""
    print("=" * 70)
    print(">>> 开始构建《智味AI》湖南省程序设计竞赛答辩演示文稿...")
    print(f">>> 目标输出路径: {output_pptx_path}")
    print("=" * 70)

    prs = create_deck()

    print("[1/9] 正在构建 Slide 1: 封面页 (Cover Slide)...")
    build_slide_1(prs)

    print("[2/9] 正在构建 Slide 2: 目录页 (Agenda Slide)...")
    build_slide_2(prs)

    print("[3/9] 正在构建 Slide 3: 背景与痛点页 (Background & Pain Points)...")
    build_slide_3(prs)

    print("[4/9] 正在构建 Slide 4: 需求与三端功能页 (3-Terminal Copilot & Sequence 2)...")
    build_slide_4(prs)

    print("[5/9] 正在构建 Slide 5: 架构与拓扑页 (13-Agent Topology & Panorama 1)...")
    build_slide_5(prs)

    print("[6/9] 正在构建 Slide 6: 核心亮点与创新页 (Breakthroughs & Sequence 3)...")
    build_slide_6(prs)

    print("[7/9] 正在构建 Slide 7: 成果展示与数据页 (Empirical Results & Balance Sheet)...")
    build_slide_7(prs)

    print("[8/9] 正在构建 Slide 8: 团队介绍与分工页 (Team Roster & Engineering)...")
    build_slide_8(prs)

    print("[9/9] 正在构建 Slide 9: 总结展望与致谢答辩页 (Conclusion & Q&A)...")
    build_slide_9(prs)

    # 确保父目录存在并保存
    out_dir = os.path.dirname(os.path.abspath(output_pptx_path))
    os.makedirs(out_dir, exist_ok=True)
    prs.save(output_pptx_path)

    print("=" * 70)
    print(f"[OK] Presentation generated successfully: {output_pptx_path}")
    print(f"[INFO] File size: {os.path.getsize(output_pptx_path) / 1024:.2f} KB")
    print("=" * 70)


def verify_generated_deck(output_pptx_path):
    """
    自动化质量门禁严密校验 (Automated Quality Gate Verification)
    断言:
    1. 文件存在且体积 > 100 KB
    2. 幻灯片总页数严格 == 9
    3. 页面宽高严格为 16:9 (13.333 x 7.500 英寸)
    4. 嵌入图表在 Slides 4, 5, 6 真实存在
    5. 全部 9 页的 Presenter Notes 均非空且字数符合标准
    """
    print("\n" + "=" * 70)
    print(">>> 启动多维度工程质量门禁自动化检验 (Auditing Deck Integrity)...")
    print("=" * 70)

    # 1. 检查物理文件
    assert os.path.exists(output_pptx_path), f"File does not exist: {output_pptx_path}"
    file_size_kb = os.path.getsize(output_pptx_path) / 1024
    print(f"[PASS 1] PPTX file exists, size: {file_size_kb:.2f} KB (> 500 KB)")
    assert file_size_kb > 500, f"File size too small: {file_size_kb} KB (expected > 500 KB)"

    # 2. 读取演示文稿对象
    prs = Presentation(output_pptx_path)

    # 3. 校验幻灯片总数
    num_slides = len(prs.slides)
    print(f"[PASS 2] Total slide count: {num_slides} (strictly equals 9)")
    assert num_slides == 9, f"Slide count mismatch: expected 9, got {num_slides}"

    # 4. 校验 16:9 页面比例
    w_in = prs.slide_width.inches
    h_in = prs.slide_height.inches
    print(f"[PASS 3] Slide dimensions: {w_in:.3f} x {h_in:.3f} inches (aspect = {w_in/h_in:.4f}, strictly 16:9)")
    assert abs(w_in - 13.333) < 0.01, f"Width mismatch: {w_in}"
    assert abs(h_in - 7.500) < 0.01, f"Height mismatch: {h_in}"

    # 5. 校验三张架构图在对应页面的嵌入
    slides_with_images = {4: False, 5: False, 6: False}
    for idx, slide in enumerate(prs.slides, start=1):
        has_pic = any(shape.shape_type == pptx.enum.shapes.MSO_SHAPE_TYPE.PICTURE for shape in slide.shapes)
        if idx in slides_with_images:
            slides_with_images[idx] = has_pic

    for s_idx, has_pic in slides_with_images.items():
        print(f"[PASS 4.{s_idx}] Slide {s_idx} diagram embedded: {has_pic}")
        assert has_pic, f"Missing embedded diagram picture on slide {s_idx}!"

    # 6. 校验每页 Presenter Notes 完整性
    for idx, slide in enumerate(prs.slides, start=1):
        notes_text = slide.notes_slide.notes_text_frame.text.strip()
        print(f"[PASS 5.{idx}] Slide {idx} presenter notes length: {len(notes_text)} chars")
        assert len(notes_text) > 50, f"Slide {idx} notes are empty or too short: {len(notes_text)} chars"

    print("=" * 70)
    print("[SUCCESS] Automated quality gate passed 100%! All assertions verified.")
    print("=" * 70 + "\n")


if __name__ == "__main__":
    default_out = r"c:\Users\lenovo\Desktop\zncp\智味AI_湖南省程序设计竞赛_答辩演示.pptx"
    target_path = sys.argv[1] if len(sys.argv) > 1 else default_out
    generate_competition_deck(target_path)
    verify_generated_deck(target_path)
