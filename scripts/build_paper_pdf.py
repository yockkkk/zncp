from pathlib import Path
from xml.sax.saxutils import escape
from reportlab.lib.colors import HexColor
from reportlab.lib.enums import TA_CENTER, TA_JUSTIFY
from reportlab.lib.pagesizes import A4
from reportlab.lib.styles import ParagraphStyle, getSampleStyleSheet
from reportlab.lib.units import cm
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.platypus import SimpleDocTemplate, Paragraph, Spacer, Table, TableStyle, PageBreak, Flowable, Image

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "论文-基于多模态大模型与多智能体协同的智能餐饮推荐系统.md"
OUT = ROOT / "output" / "pdf" / "基于多模态大模型与多智能体协同的智能餐饮推荐系统_V3.pdf"
ASSETS = {
    "waiter": ROOT / "tmp" / "ppt_assets" / "image4.png",
    "dashboard": ROOT / "tmp" / "ppt_assets" / "image5.png",
}

FONT_CANDIDATES = [
    Path(r"C:\Windows\Fonts\msyh.ttc"),
    Path(r"C:\Windows\Fonts\simhei.ttf"),
]

def register_font():
    for path in FONT_CANDIDATES:
        if path.exists():
            pdfmetrics.registerFont(TTFont("CN", str(path), subfontIndex=0))
            return "CN"
    raise RuntimeError("Chinese font not found")

def footer(canvas, doc):
    canvas.saveState()
    canvas.setFont("CN", 8)
    canvas.setFillColor(HexColor("#666666"))
    canvas.drawCentredString(A4[0] / 2, 1.2 * cm, f"智能餐饮推荐系统设计与实现  |  {doc.page}")
    canvas.restoreState()

def is_table_sep(line):
    cells = [x.strip().replace("-", "") for x in line.strip().strip("|").split("|")]
    return all(not x for x in cells)

class PaperFigure(Flowable):
    """Simple vector diagrams designed for legible print output."""
    def __init__(self, kind, font):
        super().__init__()
        self.kind, self.font = kind, font
        self.width, self.height = 15.8 * cm, 7.2 * cm
        if kind == "feedback":
            self.height = 5.2 * cm

    def box(self, c, x, y, w, h, label, fill="#EAF2F8"):
        c.setStrokeColor(HexColor("#5B7C99")); c.setFillColor(HexColor(fill)); c.roundRect(x, y, w, h, 5, stroke=1, fill=1)
        c.setFillColor(HexColor("#1F2933")); c.setFont(self.font, 8.3)
        lines = label.split("\n")
        for idx, line in enumerate(lines):
            c.drawCentredString(x + w / 2, y + h / 2 + (len(lines) - 1) * 5 - idx * 11, line)

    def arrow(self, c, x1, y1, x2, y2, label=None):
        c.setStrokeColor(HexColor("#506B82")); c.setFillColor(HexColor("#506B82")); c.setLineWidth(1)
        c.line(x1, y1, x2, y2)
        if abs(x2 - x1) >= abs(y2 - y1):
            direction = 1 if x2 > x1 else -1
            c.line(x2, y2, x2 - direction * 5, y2 + 3); c.line(x2, y2, x2 - direction * 5, y2 - 3)
        else:
            direction = 1 if y2 > y1 else -1
            c.line(x2, y2, x2 + 3, y2 - direction * 5); c.line(x2, y2, x2 - 3, y2 - direction * 5)
        if label:
            c.setFillColor(HexColor("#506B82")); c.setFont(self.font, 7.2); c.drawCentredString((x1+x2)/2, (y1+y2)/2+4, label)

    def draw(self):
        c = self.canv; w, h = self.width, self.height
        c.saveState(); c.setFillColor(HexColor("#FFFFFF")); c.rect(0, 0, w, h, stroke=0, fill=1)
        if self.kind == "architecture":
            self.box(c, 6, h-58, 90, 34, "店主 Web\n菜品 / 看板")
            self.box(c, 6, h-108, 90, 34, "服务员 Web\n标签推荐 / 反馈")
            self.box(c, 6, h-158, 90, 34, "微信小程序\n语音 / 历史")
            self.box(c, 150, h-108, 125, 48, "Spring Boot 推荐服务\n认证、编排、规则、记录", "#DCEEF9")
            self.box(c, 330, h-58, 100, 34, "大模型服务\n视觉 / 语音 / 重排")
            self.box(c, 330, h-108, 100, 34, "MySQL\n菜品、记录、反馈", "#E9F5E9")
            self.box(c, 330, h-158, 100, 34, "Qdrant\n菜品语义向量", "#FDF1DD")
            for yy in (h-41, h-91, h-141): self.arrow(c, 96, yy, 150, h-84)
            self.arrow(c, 275, h-84, 330, h-41, "模型调用")
            self.arrow(c, 275, h-84, 330, h-91, "业务读写")
            self.arrow(c, 275, h-84, 330, h-141, "向量检索")
        elif self.kind == "pipeline":
            labels = ["标签输入\n或语音转写", "Agent 0\n语音理解", "Agent 1\n场景感知", "Agent 2\n画像构建", "Agent 3\n召回与过滤", "Agent 4/5\n重排与话术", "服务员确认\n保存记录"]
            xs = [5, 70, 135, 200, 265, 330, 395]
            for idx, (x, label) in enumerate(zip(xs, labels)):
                fill = "#FFF3D9" if idx in (1, 2, 5) else "#EAF2F8"
                self.box(c, x, h-92, 55, 43, label, fill)
                if idx: self.arrow(c, x-10, h-70, x, h-70)
            self.box(c, 132, h-154, 95, 28, "无图片：跳过 Agent 1\n以空场景继续", "#F3F4F6")
            self.arrow(c, 162, h-92, 162, h-126, "降级")
            self.box(c, 258, h-154, 108, 28, "规则：上架、库存、价格、\n忌口、过敏、饮食习惯", "#FDECEC")
            self.arrow(c, 292, h-92, 292, h-126, "硬约束")
        else:
            labels = ["推荐结果", "服务员确认\n采纳 / 不采纳", "写入反馈\n库存与流水", "异步索引\n历史向量", "相似历史\n有限增益"]
            xs = [8, 92, 190, 290, 390]
            for idx, (x, label) in enumerate(zip(xs, labels)):
                self.box(c, x, h-70, 66, 38, label, "#EAF2F8" if idx != 3 else "#FFF3D9")
                if idx: self.arrow(c, x-18, h-51, x, h-51)
            self.arrow(c, 423, h-32, 42, h-32, "下一次相似请求")
            c.setFillColor(HexColor("#5A5A5A")); c.setFont(self.font, 7.4)
            c.drawString(8, 8, "保护条件：反馈索引失败不阻断采纳；样本不足时回退到基础排序；历史增益不能绕过规则过滤。")
        c.restoreState()

def main():
    font = register_font()
    OUT.parent.mkdir(parents=True, exist_ok=True)
    styles = getSampleStyleSheet()
    body = ParagraphStyle("BodyCN", parent=styles["BodyText"], fontName=font, fontSize=10.2,
                          leading=18, alignment=TA_JUSTIFY, firstLineIndent=20.4,
                          spaceAfter=7, textColor=HexColor("#202020"))
    title = ParagraphStyle("TitleCN", parent=styles["Title"], fontName=font, fontSize=19,
                           leading=28, alignment=TA_CENTER, spaceAfter=20, textColor=HexColor("#111111"))
    h1 = ParagraphStyle("H1CN", parent=styles["Heading1"], fontName=font, fontSize=14,
                        leading=22, spaceBefore=15, spaceAfter=10, textColor=HexColor("#17365D"))
    h2 = ParagraphStyle("H2CN", parent=styles["Heading2"], fontName=font, fontSize=11.5,
                        leading=19, spaceBefore=10, spaceAfter=6, textColor=HexColor("#1F4E79"))
    ref = ParagraphStyle("RefCN", parent=body, fontSize=8.7, leading=14, firstLineIndent=0, leftIndent=0, spaceAfter=4)
    data = SOURCE.read_text(encoding="utf-8").splitlines()
    story, i = [], 0
    while i < len(data):
        line = data[i].strip()
        if not line or line == "---":
            i += 1; continue
        if line.startswith("# "):
            story.append(Paragraph(escape(line[2:]), title)); i += 1; continue
        if line.startswith("## "):
            if line[3:] == "参考文献": story.append(PageBreak())
            story.append(Paragraph(escape(line[3:]), h1)); i += 1; continue
        if line.startswith("### "):
            story.append(Paragraph(escape(line[4:]), h2)); i += 1; continue
        if line.startswith("<!-- FIGURE:"):
            kind = line.split(":", 1)[1].replace("-->", "").strip()
            story += [Spacer(1, 5), PaperFigure(kind, font), Spacer(1, 5)]
            i += 1; continue
        if line.startswith("<!-- IMAGE:"):
            kind = line.split(":", 1)[1].replace("-->", "").strip()
            path = ASSETS.get(kind)
            if path and path.exists():
                image = Image(str(path))
                image._restrictSize(15.8 * cm, 12.3 * cm)
                story += [Spacer(1, 5), image, Spacer(1, 5)]
            i += 1; continue
        if line.startswith("|") and i + 1 < len(data) and is_table_sep(data[i + 1]):
            rows = []
            while i < len(data) and data[i].strip().startswith("|"):
                if not is_table_sep(data[i]):
                    rows.append([Paragraph(escape(c.strip()), body) for c in data[i].strip().strip("|").split("|")])
                i += 1
            widths = [15.8 * cm / len(rows[0])] * len(rows[0])
            table = Table(rows, colWidths=widths, repeatRows=1, hAlign="LEFT")
            table.setStyle(TableStyle([
                ("FONTNAME", (0, 0), (-1, -1), font), ("FONTSIZE", (0, 0), (-1, -1), 8.5),
                ("LEADING", (0, 0), (-1, -1), 13), ("BACKGROUND", (0, 0), (-1, 0), HexColor("#D9EAF7")),
                ("GRID", (0, 0), (-1, -1), 0.35, HexColor("#A6A6A6")),
                ("VALIGN", (0, 0), (-1, -1), "MIDDLE"), ("LEFTPADDING", (0, 0), (-1, -1), 6),
                ("RIGHTPADDING", (0, 0), (-1, -1), 6), ("TOPPADDING", (0, 0), (-1, -1), 5),
                ("BOTTOMPADDING", (0, 0), (-1, -1), 5),
            ]))
            story += [Spacer(1, 4), table, Spacer(1, 7)]; continue
        style = ref if line.startswith("[") else body
        line = line.replace("**", "")
        story.append(Paragraph(escape(line), style))
        i += 1
    doc = SimpleDocTemplate(str(OUT), pagesize=A4, leftMargin=2.5*cm, rightMargin=2.5*cm,
                            topMargin=2.2*cm, bottomMargin=2.0*cm, title="智能餐饮推荐系统设计与实现")
    doc.build(story, onFirstPage=footer, onLaterPages=footer)
    print(OUT)

if __name__ == "__main__":
    main()
