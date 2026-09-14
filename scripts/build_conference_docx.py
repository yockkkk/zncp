"""Word (.docx) build of the conference manuscript.

The PDF build is authoritative for layout; this writer mirrors its style
hierarchy, page geometry and figures so the two artifacts are the same
manuscript in two containers. Figures are not redrawn here: the PDF builder's
vector code renders each one, and the result is rasterised at 400 dpi and
embedded, so every diagram keeps a single definition that cannot drift.
"""
import re
import sys
from pathlib import Path

import fitz
from docx import Document
from docx.enum.text import WD_ALIGN_PARAGRAPH
from docx.oxml import OxmlElement
from docx.oxml.ns import qn
from docx.shared import Cm, Pt

from reportlab.pdfgen import canvas as rl_canvas

sys.path.insert(0, str(Path(__file__).resolve().parent))
from build_conference_paper import BOTTOM, COLUMN_W, EnglishFigure, MARGIN_X, TOP, is_sep

ROOT = Path(__file__).resolve().parents[1]
SOURCE = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / 'paper_zhiwei_ai_v4_en.md'
OUT = ROOT / 'output' / 'docx' / (SOURCE.stem + '.docx')
ASSETS = ROOT / 'tmp' / 'docx_figures'
SERIF, MONO, EAST, SANS = 'Times New Roman', 'Courier New', 'SimSun', 'Arial'
FIG_DPI = 400
AUTHOR = ['Jun Yang', 'Hengyang Normal University, Hengyang, China',
          'yock0710@gmail.com']
# (size, leading, space_after, alignment, bold), mirroring the PDF stylesheet.
S = {
    'title':    (15.0, 18.0, 5.0, 'center', True),
    'author':   (8.6, 11.0, 1.0, 'center', False),
    'abstract': (8.2, 10.5, 6.0, 'justify', False),
    'body':     (8.0, 10.15, 3.4, 'justify', False),
    'section':  (9.2, 12.0, 4.0, 'center', True),
    'subsec':   (8.5, 11.0, 3.0, 'left', True),
    'caption':  (7.2, 8.7, 5.0, 'center', False),
    'ref':      (7.25, 8.85, 1.5, 'left', False),
    'algo':     (7.4, 9.0, 1.0, 'left', True),
    'mono':     (6.2, 7.5, 0.0, 'left', False),
    'cell':     (6.6, 8.0, 0.0, 'left', False),
    'eq':       (8.0, 10.15, 3.4, 'left', False),
}
ALIGN = {'center': WD_ALIGN_PARAGRAPH.CENTER, 'left': WD_ALIGN_PARAGRAPH.LEFT,
         'justify': WD_ALIGN_PARAGRAPH.JUSTIFY, 'right': WD_ALIGN_PARAGRAPH.RIGHT}
# **bold**, *italic* and `code` are the only inline forms the manuscript uses.
TOKEN = re.compile(r'\*\*(.+?)\*\*|(?<!\*)\*([^*]+?)\*(?!\*)|`([^`]+)`')
# Display equations are indented with &nbsp;, which reportlab resolves as an
# entity. Word has no such layer, so decode to a real non-breaking space here
# or the markers print literally in the body text.
NBSP = ' '
# A caption is "Fig. 1. ..."; a body sentence is "Fig. 2 shows ...". Matching on
# the bare prefix styled the cross-reference sentences as captions.
CAPTION = re.compile(r'^Fig\. \d+\.')


def run(p, text, key, bold=False, italic=False, mono=False):
    """Add one run, pinning the East Asian font so CJK dish names have glyphs."""
    size, _, _, _, base_bold = S[key]
    r = p.add_run(text)
    r.font.name = MONO if mono else SERIF
    # python-docx only writes w:ascii/w:hAnsi; w:eastAsia must be set directly,
    # otherwise Word falls back to a theme font for the Chinese dish names.
    r._element.rPr.rFonts.set(qn('w:eastAsia'), EAST)
    r.font.size = Pt(size - 0.4 if mono and key != 'mono' else size)
    r.bold = base_bold or bold
    r.italic = italic
    if text != text.strip():
        r._element.findall(qn('w:t'))[0].set(qn('xml:space'), 'preserve')
    return r


def para(doc, key, space_before=0.0):
    size, leading, after, align, _ = S[key]
    p = doc.add_paragraph()
    f = p.paragraph_format
    f.alignment = ALIGN[align]
    f.space_before = Pt(space_before)
    f.space_after = Pt(after)
    f.line_spacing = Pt(leading)
    f.widow_control = True
    return p


def rich(p, text, key):
    """Emit inline markup as runs instead of literal asterisks and backticks."""
    text = text.replace('&nbsp;', NBSP)
    pos = 0
    for m in TOKEN.finditer(text):
        if m.start() > pos:
            run(p, text[pos:m.start()], key)
        b, i, c = m.groups()
        if b is not None:
            run(p, b, key, bold=True)
        elif i is not None:
            run(p, i, key, italic=True)
        else:
            run(p, c, key, mono=True)
        pos = m.end()
    if pos < len(text):
        run(p, text[pos:], key)
    return p


def figure_png(kind):
    """Render one PDF-builder figure to PNG so both artifacts share its source."""
    ASSETS.mkdir(parents=True, exist_ok=True)
    pdf, png = ASSETS / (kind + '.pdf'), ASSETS / (kind + '.png')
    fig = EnglishFigure(kind)
    c = rl_canvas.Canvas(str(pdf), pagesize=(COLUMN_W, fig.height))
    fig.canv = c
    fig.draw()
    c.showPage()
    c.save()
    page = fitz.open(str(pdf))[0]
    page.get_pixmap(dpi=FIG_DPI).save(str(png))
    return png, fig.height


def add_figure(doc, kind):
    png, h = figure_png(kind)
    p = para(doc, 'caption')
    p.paragraph_format.space_after = Pt(2)
    # Exact line spacing clips an inline image to the line height in Word, which
    # silently truncates the diagram; single spacing lets the line grow to fit.
    p.paragraph_format.line_spacing = None
    # The caption follows as its own paragraph, so bind the two: an edit upstream
    # must not leave the figure on one page and its caption on the next.
    p.paragraph_format.keep_with_next = True
    p.add_run().add_picture(str(png), width=Cm(COLUMN_W / 28.3465), height=Cm(h / 28.3465))


def shade(cell, hexcolor):
    el = OxmlElement('w:shd')
    el.set(qn('w:val'), 'clear')
    el.set(qn('w:fill'), hexcolor)
    cell._tc.get_or_add_tcPr().append(el)


def add_table(doc, rows):
    t = doc.add_table(rows=len(rows), cols=len(rows[0]))
    t.style = 'Table Grid'
    t.autofit = True
    for r, cells in enumerate(rows):
        for j, text in enumerate(cells):
            cell = t.cell(r, j)
            cell.text = ''
            p = cell.paragraphs[0]
            f = p.paragraph_format
            f.space_before = Pt(1)
            f.space_after = Pt(1)
            f.line_spacing = Pt(S['cell'][1])
            rich(p, text, 'cell')
            if r == 0:
                for x in p.runs:
                    x.bold = True
                shade(cell, 'E4EDF5')
    # The header row repeats when a table spans a page, matching repeatRows=1.
    tr = t.rows[0]._tr
    pr = tr.get_or_add_trPr()
    hdr = OxmlElement('w:tblHeader')
    hdr.set(qn('w:val'), 'true')
    pr.append(hdr)
    doc.add_paragraph().paragraph_format.space_after = Pt(2)
    return t


def page_furniture(doc):
    """Header rule and right-aligned page number, as in the PDF."""
    sec = doc.sections[0]
    sec.page_height, sec.page_width = Cm(29.7), Cm(21.0)
    sec.left_margin = sec.right_margin = Cm(MARGIN_X / 28.3465)
    sec.top_margin, sec.bottom_margin = Cm(TOP / 28.3465), Cm(BOTTOM / 28.3465)
    sec.header_distance, sec.footer_distance = Cm(1.05), Cm(0.78)

    h = sec.header.paragraphs[0]
    h.paragraph_format.space_after = Pt(0)
    borders = OxmlElement('w:pBdr')
    bottom = OxmlElement('w:bottom')
    for k, v in (('w:val', 'single'), ('w:sz', '4'), ('w:space', '1'), ('w:color', 'B8B8B8')):
        bottom.set(qn(k), v)
    borders.append(bottom)
    h._p.get_or_add_pPr().append(borders)

    f = sec.footer.paragraphs[0]
    f.alignment = WD_ALIGN_PARAGRAPH.RIGHT
    r = f.add_run()
    r.font.name, r.font.size = SANS, Pt(7.4)
    # PAGE is a field, not literal text, so numbering follows Word's pagination
    # rather than this script's guess at where the page breaks fall.
    for tag, attrs, text in (('w:fldChar', {'w:fldCharType': 'begin'}, None),
                             ('w:instrText', {'xml:space': 'preserve'}, ' PAGE '),
                             ('w:fldChar', {'w:fldCharType': 'end'}, None)):
        el = OxmlElement(tag)
        for k, v in attrs.items():
            el.set(qn(k), v)
        if text:
            el.text = text
        r._element.append(el)


def main():
    OUT.parent.mkdir(parents=True, exist_ok=True)
    doc = Document()
    normal = doc.styles['Normal']
    normal.font.name, normal.font.size = SERIF, Pt(S['body'][0])
    normal.element.rPr.rFonts.set(qn('w:eastAsia'), EAST)
    page_furniture(doc)

    lines = SOURCE.read_text(encoding='utf-8').splitlines()
    i, in_abs, counts = 0, False, {'para': 0, 'table': 0, 'figure': 0, 'code': 0}
    while i < len(lines):
        s = lines[i].strip()
        if not s:
            i += 1
            continue
        if s.startswith('# '):
            rich(para(doc, 'title'), s[2:], 'title')
            for j, line in enumerate(AUTHOR):
                p = para(doc, 'author')
                if j == len(AUTHOR) - 1:
                    p.paragraph_format.space_after = Pt(10)
                run(p, line, 'author')
            i += 1
            continue
        if s == '## Abstract':
            in_abs = True
            run(para(doc, 'abstract', 4), 'Abstract—', 'abstract', bold=True)
            i += 1
            continue
        if s.startswith('**Index Terms'):
            run(para(doc, 'abstract'), s.replace('**', ''), 'abstract', bold=True)
            in_abs = False
            i += 1
            continue
        if s.startswith('## '):
            rich(para(doc, 'section', 7), s[3:], 'section')
            i += 1
            continue
        if s.startswith('### '):
            rich(para(doc, 'subsec', 5), s[4:], 'subsec')
            i += 1
            continue
        if s.startswith('<!-- FIGURE:'):
            add_figure(doc, s.split(':', 1)[1].replace('-->', '').strip())
            counts['figure'] += 1
            i += 1
            continue
        if s.startswith('```'):
            i += 1
            block = []
            while i < len(lines) and not lines[i].strip().startswith('```'):
                block.append(lines[i].rstrip())
                i += 1
            i += 1
            for j, line in enumerate(block):
                p = para(doc, 'mono', 2 if j == 0 else 0)
                p.paragraph_format.left_indent = Pt(3)
                if j == len(block) - 1:
                    p.paragraph_format.space_after = Pt(4)
                # Indentation carries meaning in the pseudocode, so the leading
                # spaces are emitted verbatim rather than collapsed by Word.
                run(p, line if line else ' ', 'mono', mono=True)
            counts['code'] += 1
            continue
        if s.startswith('|') and i + 1 < len(lines) and is_sep(lines[i + 1]):
            rows = []
            while i < len(lines) and lines[i].strip().startswith('|'):
                if not is_sep(lines[i]):
                    rows.append([x.strip() for x in lines[i].strip().strip('|').split('|')])
                i += 1
            add_table(doc, rows)
            counts['table'] += 1
            continue
        key = 'caption' if CAPTION.match(s) else \
              'algo' if s.startswith('TABLE ') else \
              'ref' if s.startswith('[') else \
              'abstract' if in_abs else \
              'eq' if s.startswith('&nbsp;') else 'body'
        p = rich(para(doc, key, 4 if key == 'algo' else 0), s, key)
        if key == 'algo':
            # A table title immediately precedes its table; keep them together.
            p.paragraph_format.keep_with_next = True
        counts['para'] += 1
        i += 1

    doc.save(str(OUT))
    print(OUT)
    print('paragraphs %(para)d  tables %(table)d  figures %(figure)d  code blocks %(code)d' % counts)


if __name__ == '__main__':
    main()
