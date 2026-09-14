import re
import sys
from pathlib import Path
from xml.sax.saxutils import escape
from reportlab.lib.colors import HexColor
from reportlab.lib.enums import TA_CENTER, TA_JUSTIFY, TA_LEFT
from reportlab.lib.pagesizes import A4
from reportlab.lib.styles import ParagraphStyle, getSampleStyleSheet
from reportlab.lib.units import cm
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.cidfonts import UnicodeCIDFont
from reportlab.pdfbase.pdfmetrics import stringWidth
from reportlab.platypus import BaseDocTemplate, Frame, PageTemplate, Paragraph, Spacer, Table, TableStyle, Flowable, PageBreak, KeepTogether, NextPageTemplate, XPreformatted

ROOT = Path(__file__).resolve().parents[1]
# The revised (v4) manuscript is the default; pass a path to build an older one.
SOURCE = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / 'paper_zhiwei_ai_v4_en.md'
OUT = ROOT / 'output' / 'pdf' / (SOURCE.stem + '.pdf')
CJK_FONT = 'STSong-Light'
# Dish names in the case study and ablation tables are Chinese; Times-Roman has no
# glyphs for them, so CJK runs are switched to a CID font inline.
CJK_RUN = re.compile(r'[⺀-鿿　-〿＀-￯]+')
# Codepoints that render as black boxes: reportlab substitutes the Symbol font for
# most math operators (→ ∀ ∃ ∅ ∈ ∩ ∪ ≈ ≠ ≤ ⊆ Π κ σ all render), but not for these,
# and STSong-Light draws them blank. Verified by rasterising a probe PDF. Use the
# ASCII forms instead: d_1, A_4, L, ceil(x).
UNRENDERABLE = {'₁': 'd_1 style', '₄': 'A_4 style', 'ℓ': 'L',
                '⌈': 'ceil(', '⌉': ')'}
# A caption is "Fig. 1. ..."; a body sentence is "Fig. 2 shows ...". Matching on
# the bare prefix styled the cross-reference sentences as centred captions.
CAPTION = re.compile(r'^Fig\. \d+\.')
PAGE_W, PAGE_H = A4
MARGIN_X, TOP, BOTTOM, GAP = 2.15 * cm, 1.65 * cm, 1.55 * cm, 0.52 * cm
COLUMN_W = PAGE_W - 2 * MARGIN_X

def draw_header_footer(canvas, doc):
    canvas.saveState()
    canvas.setStrokeColor(HexColor('#B8B8B8')); canvas.setLineWidth(0.35)
    canvas.line(MARGIN_X, PAGE_H - 1.05 * cm, PAGE_W - MARGIN_X, PAGE_H - 1.05 * cm)
    canvas.setFont('Helvetica', 7.4); canvas.setFillColor(HexColor('#555555'))
    canvas.drawRightString(PAGE_W - MARGIN_X, 0.78 * cm, str(doc.page))
    canvas.restoreState()

FIG_EDGE = HexColor('#4A6B8A')
FIG_LINE = HexColor('#3F5568')
FIG_TEXT = HexColor('#16202A')
FIG_NOTE = HexColor('#4A4A4A')

class EnglishFigure(Flowable):
    """Vector figures drawn directly on the canvas.

    Two rules keep them legible at print size: text is fitted to its box rather
    than allowed to overflow, and connectors are routed orthogonally through
    reserved horizontal channels so no line crosses a label.
    """
    # Layout is declared in points from the top of the figure, so the flowable
    # height is derived from the content instead of guessed.
    PLAN = {
        'architecture': dict(rows=[(4, 34), (66, 38), (132, 34)], notes=0, tail=4),
        'pipeline':     dict(rows=[(4, 34), (70, 34), (122, 30)], notes=2, tail=4),
        'feedback':     dict(rows=[(4, 34), (64, 34)], notes=2, tail=4),
    }
    def __init__(self, kind):
        super().__init__()
        self.kind = kind
        self.width = COLUMN_W
        p = self.PLAN[kind]
        last = p['rows'][-1][0] + p['rows'][-1][1]
        self.height = last + (8 + 8.2 * p['notes'] if p['notes'] else 0) + p['tail']
        # Three equal columns with even gutters; every figure snaps to this grid.
        self.cw = (COLUMN_W - 2 * 14.7) / 3.0
        self.cx = [i * (self.cw + 14.7) for i in range(3)]

    def _fit(self, lines, w, base, floor=6.0):
        f = base
        while f > floor and any(stringWidth(t, 'Helvetica-Bold' if i == 0 else 'Helvetica', f) > w - 9
                                for i, t in enumerate(lines)):
            f -= 0.2
        return f

    def box(self, x, top, w, h, text, fill, base=8.5):
        """Draw a rounded box; the first line is bold, the rest are captions."""
        c, y = self.canv, self.height - top - h
        c.setStrokeColor(FIG_EDGE); c.setLineWidth(0.6)
        c.setFillColor(HexColor(fill)); c.roundRect(x, y, w, h, 3.2, stroke=1, fill=1)
        ls = text.split('\n')
        f = self._fit(ls, w, base)
        lead = f * 1.24
        c.setFillColor(FIG_TEXT)
        y0 = y + h / 2 + (len(ls) - 1) * lead / 2 - f * 0.36
        for i, line in enumerate(ls):
            c.setFont('Helvetica-Bold' if i == 0 else 'Helvetica', f if i == 0 else f - 0.5)
            c.drawCentredString(x + w / 2, y0 - i * lead, line)

    def _head(self, x, y, dx, dy):
        c = self.canv
        n = max((dx * dx + dy * dy) ** 0.5, 1e-6)
        ux, uy = dx / n, dy / n
        px, py = -uy, ux
        c.setFillColor(FIG_LINE)
        p = c.beginPath(); p.moveTo(x, y)
        p.lineTo(x - 4.6 * ux + 2.1 * px, y - 4.6 * uy + 2.1 * py)
        p.lineTo(x - 4.6 * ux - 2.1 * px, y - 4.6 * uy - 2.1 * py)
        p.close(); c.drawPath(p, stroke=0, fill=1)

    def route(self, pts, label='', dashed=False, lx=None, ly=None):
        """Polyline connector in top-origin coordinates, arrowhead at the last point."""
        c = self.canv
        q = [(x, self.height - t) for x, t in pts]
        c.setStrokeColor(FIG_LINE); c.setLineWidth(0.65)
        if dashed: c.setDash(2.4, 2.0)
        p = c.beginPath(); p.moveTo(*q[0])
        for pt in q[1:]: p.lineTo(*pt)
        c.drawPath(p, stroke=1, fill=0)
        c.setDash()
        (x1, y1), (x2, y2) = q[-2], q[-1]
        self._head(x2, y2, x2 - x1, y2 - y1)
        if label:
            mx = lx if lx is not None else (x1 + x2) / 2
            my = (self.height - ly) if ly is not None else (y1 + y2) / 2 + 3.2
            self.label(mx, my, label)

    def label(self, mx, my, text, size=5.9):
        """Edge label with a white knockout, so a connector never strikes it through."""
        c = self.canv
        tw = stringWidth(text, 'Helvetica', size)
        c.setFillColor(HexColor('#FFFFFF'))
        c.rect(mx - tw / 2 - 1.6, my - 1.5, tw + 3.2, size + 0.9, stroke=0, fill=1)
        c.setFont('Helvetica', size); c.setFillColor(FIG_NOTE)
        c.drawCentredString(mx, my, text)

    def note(self, top, lines, size=6.5):
        c = self.canv
        c.setFont('Helvetica-Oblique', size); c.setFillColor(FIG_NOTE)
        for i, t in enumerate(lines):
            c.drawCentredString(self.width / 2, self.height - top - i * 8.2, t)

    def draw(self):
        c = self.canv; c.saveState()
        cw, cx = self.cw, self.cx
        mid = [x + cw / 2 for x in cx]
        if self.kind == 'architecture':
            self.box(cx[0], 4, cw, 34, 'Owner Web\nMenu management, analytics', '#E8F1F8')
            self.box(cx[1], 4, cw, 34, 'Waiter Web\nRecommendation, feedback', '#E8F1F8')
            self.box(cx[2], 4, cw, 34, 'Mini Program\nVoice input, dining session', '#E8F1F8')
            bw = 306.0; bx = (COLUMN_W - bw) / 2
            self.box(bx, 66, bw, 38,
                     'Spring Boot Backend\nAuthorization  |  Orchestration  |  Constraint rules  |  Records', '#DCEEF9')
            # Clients drop to a shared bus, which enters the backend once.
            for m in mid: self.route([(m, 38), (m, 52)])
            c.setStrokeColor(FIG_LINE); c.setLineWidth(0.65)
            c.line(mid[0], self.height - 52, mid[2], self.height - 52)
            self.route([(mid[1], 52), (mid[1], 66)])
            self.box(cx[0], 132, cw, 34, 'Model Services\nSpeech  |  Vision  |  LLM', '#FFF1D8')
            self.box(cx[1], 132, cw, 34, 'MySQL\nMenu, orders, transactions', '#E8F5E9')
            self.box(cx[2], 132, cw, 34, 'Qdrant\nDish embeddings (1024-d)', '#FDF1DD')
            self.route([(mid[1], 104), (mid[1], 118)])
            c.line(mid[0], self.height - 118, mid[2], self.height - 118)
            for m, lab in zip(mid, ('inference call', 'authoritative read/write', 'vector search')):
                self.route([(m, 118), (m, 132)], lab, lx=m, ly=123.5)
        elif self.kind == 'pipeline':
            self.box(cx[0], 4, cw, 34, 'Input\nTags, or speech-derived text', '#E8F1F8')
            self.box(cx[1], 4, cw, 34, 'Agent 0\nSpeech understanding', '#FFF1D8')
            self.box(cx[2], 4, cw, 34, 'Agent 1\nScene context (optional)', '#FFF1D8')
            self.route([(cx[0] + cw, 21), (cx[1], 21)])
            self.route([(cx[1] + cw, 21), (cx[2], 21)])
            self.box(cx[0], 70, cw, 34, 'Agent 2\nProfile construction', '#E8F1F8')
            self.box(cx[1], 70, cw, 34, 'Agent 3\nRetrieval + hard filtering', '#FDECEC')
            self.box(cx[2], 70, cw, 34, 'Agents 4/5\nReranking, service script', '#FFF1D8')
            # Upper channel carries the no-image bypass, lower channel the main path;
            # the two enter Agent 2 at different points so no segment crosses another.
            self.route([(mid[1], 38), (mid[1], 49), (mid[0] - 26, 49), (mid[0] - 26, 70)],
                       'no image: Agent 1 bypassed', dashed=True, lx=mid[0] + 34, ly=46.5)
            self.route([(mid[2], 38), (mid[2], 59), (mid[0] + 26, 59), (mid[0] + 26, 70)])
            self.route([(cx[0] + cw, 87), (cx[1], 87)])
            # The gutter is narrower than any phrase naming the set, so the edge carries
            # the symbol and the note below the figure carries its meaning.
            self.route([(cx[1] + cw, 87), (cx[2], 87)], 'S', ly=81.5)
            self.box(cx[1], 122, cw, 30, 'Waiter review, record saved', '#E8F1F8')
            self.route([(mid[2], 104), (mid[2], 113), (mid[1], 113), (mid[1], 122)])
            self.note(162, ['S is the certified candidate set: every dish in it has already passed operational, budget',
                            'and safety filtering, so Agents 4/5 may reorder and describe S but can never add to it.'])
        else:
            self.box(cx[0], 4, cw, 34, 'Recommendation Result\nReturned to the waiter', '#E8F1F8')
            self.box(cx[1], 4, cw, 34, 'Waiter Adoption\nAccepted or rejected', '#E8F1F8')
            self.box(cx[2], 4, cw, 34, 'Feedback + Inventory\nOrder written, stock updated', '#E8F1F8')
            self.route([(cx[0] + cw, 21), (cx[1], 21)])
            self.route([(cx[1] + cw, 21), (cx[2], 21)])
            self.box(cx[2], 64, cw, 34, 'History Index\nWritten asynchronously', '#FFF1D8')
            self.box(cx[0], 64, cw, 34, 'Bounded Boost\nw = 0.15, cap = 5', '#E8F5E9')
            self.route([(mid[2], 38), (mid[2], 64)], 'logged', lx=mid[2] + 30, ly=48)
            self.route([(cx[2], 81), (cx[0] + cw, 81)], 'adoption counts, min 3 samples')
            self.route([(mid[0], 64), (mid[0], 38)], 'reorders eligible dishes only', lx=mid[0] + 46, ly=48)
            self.note(114, ['Index failure does not block adoption; the boost can reorder eligible dishes,',
                            'but never reintroduces a dish that Agent 3 filtered out.'])
        c.restoreState()

def is_sep(line):
    return all(not x.strip().replace('-','') for x in line.strip().strip('|').split('|'))

def cjk(text):
    """Escape for reportlab markup, wrapping CJK runs in a CID font tag."""
    return CJK_RUN.sub(lambda m: '<font name="%s">%s</font>' % (CJK_FONT, m.group(0)), escape(text))

def pre(text):
    """Like cjk(), but for preformatted blocks: protect indentation as &nbsp;
    before inserting font tags, so the space inside <font name="..."> survives."""
    out = escape(text).replace(' ', '&nbsp;')
    return CJK_RUN.sub(lambda m: '<font name="%s">%s</font>' % (CJK_FONT, m.group(0)), out)

def rich(text):
    """Escape, then honour **bold** / *italic* / `code` instead of stripping them."""
    out = cjk(text)
    out = re.sub(r'\*\*(.+?)\*\*', r'<b>\1</b>', out)
    out = re.sub(r'(?<!\*)\*([^*]+?)\*(?!\*)', r'<i>\1</i>', out)
    # Identifiers and route names are code spans in the source; without this they
    # printed with their literal backticks in the body text.
    out = re.sub(r'`([^`]+)`', r'<font name="Courier" size="7.2">\1</font>', out)
    return out.replace('&amp;nbsp;', '&nbsp;')

def main():
    OUT.parent.mkdir(parents=True,exist_ok=True)
    pdfmetrics.registerFont(UnicodeCIDFont(CJK_FONT))
    styles=getSampleStyleSheet()
    title=ParagraphStyle('title',parent=styles['Title'],fontName='Times-Bold',fontSize=15,leading=18,alignment=TA_CENTER,spaceAfter=5)
    author=ParagraphStyle('author',parent=styles['Normal'],fontName='Times-Roman',fontSize=8.6,leading=11,alignment=TA_CENTER,spaceAfter=10)
    abstract=ParagraphStyle('abstract',parent=styles['BodyText'],fontName='Times-Roman',fontSize=8.2,leading=10.5,alignment=TA_JUSTIFY,spaceAfter=6)
    body=ParagraphStyle('body',parent=styles['BodyText'],fontName='Times-Roman',fontSize=8.0,leading=10.15,alignment=TA_JUSTIFY,spaceAfter=3.4)
    section=ParagraphStyle('section',parent=styles['Heading1'],fontName='Times-Bold',fontSize=9.2,leading=12,alignment=TA_CENTER,spaceBefore=7,spaceAfter=4)
    subsection=ParagraphStyle('subsection',parent=styles['Heading2'],fontName='Times-Bold',fontSize=8.5,leading=11,spaceBefore=5,spaceAfter=3)
    caption=ParagraphStyle('caption',parent=body,fontName='Times-Roman',fontSize=7.2,leading=8.7,alignment=TA_CENTER,spaceAfter=5)
    ref=ParagraphStyle('ref',parent=body,fontSize=7.25,leading=8.85,leftIndent=0,firstLineIndent=0,spaceAfter=1.5)
    mono=ParagraphStyle('mono',parent=styles['Code'],fontName='Courier',fontSize=6.2,leading=7.5,alignment=TA_LEFT,leftIndent=3,spaceBefore=2,spaceAfter=4,textColor=HexColor('#17212B'))
    algo=ParagraphStyle('algo',parent=caption,fontName='Times-Bold',fontSize=7.4,alignment=TA_LEFT,spaceBefore=4,spaceAfter=1)
    raw=SOURCE.read_text(encoding='utf-8')
    hits=[(n,c) for n,l in enumerate(raw.splitlines(),1) for c in UNRENDERABLE if c in l]
    if hits:
        # The Windows console is GBK here, so report the codepoint, not the character.
        for n,c in hits: print('line %d: U+%04X -> use %s' % (n,ord(c),UNRENDERABLE[c]))
        raise SystemExit('%d unrenderable character(s); these print as black boxes.' % len(hits))
    lines=raw.splitlines(); story=[]; i=0; in_abs=False
    while i<len(lines):
        s=lines[i].strip()
        if not s: i+=1; continue
        if s.startswith('# '):
            story += [
                Paragraph(escape(s[2:]), title),
                Paragraph('Jun Yang<br/>Hengyang Normal University, Hengyang, China<br/>yock0710@gmail.com', author),
                NextPageTemplate('two-column')
            ]
            i += 1
            continue
        if s=='## Abstract': in_abs=True; story.append(Paragraph('<b>Abstract—</b>',abstract)); i+=1; continue
        if s.startswith('**Index Terms'):
            story.append(Paragraph('<b>'+escape(s.replace('**',''))+'</b>',abstract)); in_abs=False; i+=1; continue
        if s.startswith('## '): story.append(Paragraph(escape(s[3:]),section)); i+=1; continue
        if s.startswith('### '): story.append(Paragraph(escape(s[4:]),subsection)); i+=1; continue
        if s.startswith('<!-- FIGURE:'):
            kind=s.split(':',1)[1].replace('-->','').strip(); story += [KeepTogether([Spacer(1,2),EnglishFigure(kind),Spacer(1,1)])]; i+=1; continue
        if s.startswith('```'):
            i+=1; block=[]
            while i<len(lines) and not lines[i].strip().startswith('```'):
                block.append(lines[i].rstrip()); i+=1
            i+=1
            # Pseudocode and JSON must keep their indentation, so use a preformatted
            # flowable rather than a justified Paragraph. XPreformatted breaks lines on
            # literal newlines only; a <br/> join would render the block as one long line.
            text='\n'.join(pre(x) for x in block)
            story += [KeepTogether([XPreformatted(text,mono)])]
            continue
        if s.startswith('|') and i+1<len(lines) and is_sep(lines[i+1]):
            rows=[]
            while i<len(lines) and lines[i].strip().startswith('|'):
                if not is_sep(lines[i]): rows.append([Paragraph(rich(x.strip()),ParagraphStyle('cell',parent=body,fontSize=6.6,leading=8,alignment=TA_LEFT)) for x in lines[i].strip().strip('|').split('|')])
                i+=1
            t=Table(rows,colWidths=[COLUMN_W/len(rows[0])]*len(rows[0]),repeatRows=1)
            t.setStyle(TableStyle([('BACKGROUND',(0,0),(-1,0),HexColor('#E4EDF5')),('GRID',(0,0),(-1,-1),.25,HexColor('#999999')),('VALIGN',(0,0),(-1,-1),'MIDDLE'),('LEFTPADDING',(0,0),(-1,-1),3),('RIGHTPADDING',(0,0),(-1,-1),3),('TOPPADDING',(0,0),(-1,-1),2),('BOTTOMPADDING',(0,0),(-1,-1),2)])); story += [t,Spacer(1,4)]; continue
        clean=rich(s)
        if CAPTION.match(s): story.append(Paragraph(clean,caption))
        elif s.startswith('TABLE '): story.append(Paragraph(clean,algo))
        elif s.startswith('['): story.append(Paragraph(clean,ref))
        else: story.append(Paragraph(clean,abstract if in_abs else body))
        i+=1
    title_h = 4.25 * cm
    title_frame=Frame(MARGIN_X,PAGE_H-TOP-title_h,PAGE_W-2*MARGIN_X,title_h,id='title',showBoundary=0)
    first_body_height = PAGE_H - TOP - BOTTOM - title_h - 0.18 * cm
    first_body_frame=Frame(MARGIN_X,BOTTOM,COLUMN_W,first_body_height,id='first_body')
    normal_frame=Frame(MARGIN_X,BOTTOM,COLUMN_W,PAGE_H-TOP-BOTTOM,id='normal')
    doc=BaseDocTemplate(str(OUT),pagesize=A4,leftMargin=MARGIN_X,rightMargin=MARGIN_X,topMargin=TOP,bottomMargin=BOTTOM)
    doc.addPageTemplates([PageTemplate(id='first',frames=[title_frame,first_body_frame],onPage=draw_header_footer),PageTemplate(id='two-column',frames=[normal_frame],onPage=draw_header_footer)])
    doc.build(story); print(OUT)

if __name__=='__main__': main()
