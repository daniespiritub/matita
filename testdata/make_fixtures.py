"""Generates the OOXML fixtures used by the engine proof-of-concept tests.

Run: python testdata/make_fixtures.py   (needs python-docx, openpyxl, python-pptx)
The files exercise formatting, tables, headers/footers, formulas across sheets
and multi-slide presentations, so the round-trip tests catch real data loss.
"""
from pathlib import Path
from docx import Document
from docx.shared import Pt, RGBColor
from docx.enum.text import WD_ALIGN_PARAGRAPH
from openpyxl import Workbook
from openpyxl.styles import Font
from pptx import Presentation
from pptx.util import Inches
from pptx.enum.shapes import MSO_SHAPE

out = Path(__file__).parent / "fixtures"
out.mkdir(exist_ok=True)

d = Document()
d.add_heading("Informe de prueba", level=1)
p = d.add_paragraph()
p.add_run("Texto en negrita. ").bold = True
p.add_run("Texto en cursiva. ").italic = True
r = p.add_run("Texto rojo.")
r.font.color.rgb = RGBColor(0xC0, 0x00, 0x00)
r.font.size = Pt(14)
c = d.add_paragraph("Segundo párrafo centrado con acentos: canción, añil, perché.")
c.alignment = WD_ALIGN_PARAGRAPH.CENTER
d.add_paragraph("Elemento de lista uno", style="List Bullet")
d.add_paragraph("Elemento de lista dos", style="List Bullet")
t = d.add_table(rows=2, cols=3)
t.style = "Table Grid"
t.cell(0, 0).text, t.cell(0, 1).text, t.cell(1, 2).text = "A1", "B1", "C2"
d.sections[0].header.paragraphs[0].text = "Encabezado de prueba"
d.sections[0].footer.paragraphs[0].text = "Pie de página de prueba"
d.save(out / "prueba.docx")

wb = Workbook()
ws = wb.active
ws.title = "Datos"
ws.append(["Producto", "Cantidad", "Precio", "Total"])
for i, (n, q, pr) in enumerate([("Lápiz", 10, 0.5), ("Cuaderno", 3, 2.25), ("Regla", 2, 1.1)], start=2):
    ws.append([n, q, pr, f"=B{i}*C{i}"])
ws["D5"] = "=SUM(D2:D4)"
for cell in ws[1]:
    cell.font = Font(bold=True)
ws2 = wb.create_sheet("Resumen")
ws2["A1"] = "=Datos!D5*2"
ws2["A2"] = '=IF(A1>20,"alto","bajo")'
wb.save(out / "prueba.xlsx")

prs = Presentation()
s1 = prs.slides.add_slide(prs.slide_layouts[0])
s1.shapes.title.text = "Presentación de prueba"
s1.placeholders[1].text = "Subtítulo original"
s2 = prs.slides.add_slide(prs.slide_layouts[1])
s2.shapes.title.text = "Segunda diapositiva"
s2.placeholders[1].text_frame.text = "Punto uno"
s2.placeholders[1].text_frame.add_paragraph().text = "Punto dos"
s2.shapes.add_shape(MSO_SHAPE.ROUNDED_RECTANGLE, Inches(6), Inches(5), Inches(2), Inches(1)).text = "Forma"
prs.save(out / "prueba.pptx")
print(sorted(p.name for p in out.iterdir()))
