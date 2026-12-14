"""Generates the Google Play / F-Droid store listing (fastlane layout) in es, it, en.

usage: python tools/make_store_listing.py   (needs Pillow; screenshots from testdata/screens/v4)
Texts respect Play limits: title <= 30, short <= 80, full <= 4000 characters.
"""
import os, shutil
from PIL import Image, ImageDraw, ImageFont

L = {
 "es-ES": ("Matita: documentos y PDF", "Documentos, hojas, PDF y escáner. Gratis, sin anuncios ni cuentas, offline.",
   "Escribir, leer, firmar y escanear documentos, para cualquier edad."),
 "it-IT": ("Matita: documenti e PDF", "Documenti, fogli, PDF e scanner. Gratis, senza pubblicità né account, offline.",
   "Scrivere, leggere, firmare e scansionare documenti, a ogni età."),
 "en-US": ("Matita: documents & PDF", "Documents, sheets, PDF and scanner. Free, no ads, no accounts, works offline.",
   "Write, read, sign and scan documents, at any age."),
}
SECTIONS = {
 "es-ES": ["Matita es una suite ofimática completa y gratuita para Android: sin anuncios, sin suscripciones, sin cuentas y sin funciones de pago. Funciona sin internet y tus documentos nunca salen del teléfono.",
   ("DOCUMENTOS DE TEXTO", ["Abre, edita y guarda DOCX y TXT conservando el formato original del archivo", "Negrita, cursiva, colores, tamaños, listas, títulos, tablas, encabezado, pie y números de página", "Buscar y reemplazar, recuento de palabras, dictado por voz y lectura en voz alta", "Guardado automático y recuperación tras un cierre inesperado"]),
   ("HOJAS DE CÁLCULO", ["XLSX, XLS y CSV con fórmulas, formatos, ordenación, filtros, varias hojas y gráficos"]),
   ("PRESENTACIONES", ["PPTX: textos, diapositivas, formas, imágenes, fondos y modo presentación"]),
   ("PDF", ["Leer, buscar, resaltar, comentar, añadir texto y rellenar formularios", "Firma manuscrita con el dedo", "Unir, separar, ordenar, girar, comprimir y proteger con contraseña", "Convertir documentos y fotos a PDF"]),
   ("ESCÁNER Y TEXTO DE FOTOS", ["Detección automática de bordes, corrección de perspectiva y filtros", "Reconocimiento de texto (OCR) sin internet: PDF con texto buscable", "Extrae el texto de cualquier foto de un papel"]),
   ("PARA TODAS LAS EDADES", ["Tres modos: sencillo (botones grandes y frases claras), equilibrado y avanzado", "Ayuda paso a paso: firmar y enviar por WhatsApp, escanear, unir PDF, imprimir", "Texto grande, alto contraste, tema oscuro y compatibilidad con TalkBack"]),
   ("PRIVACIDAD", ["Esta versión no tiene permiso de internet", "Sin anuncios, sin rastreadores, sin estadísticas", "El perfil (opcional) se guarda solo en el teléfono"]),
   "Software libre bajo licencia GPL-3.0. Código fuente: https://github.com/daniespiritub/matita"],
 "it-IT": ["Matita è una suite da ufficio completa e gratuita per Android: senza pubblicità, senza abbonamenti, senza account e senza funzioni a pagamento. Funziona senza internet e i tuoi documenti non lasciano mai il telefono.",
   ("DOCUMENTI DI TESTO", ["Apri, modifica e salva DOCX e TXT mantenendo la formattazione originale", "Grassetto, corsivo, colori, dimensioni, elenchi, titoli, tabelle, intestazione, piè di pagina e numeri di pagina", "Trova e sostituisci, conteggio parole, dettatura e lettura ad alta voce", "Salvataggio automatico e recupero dopo una chiusura imprevista"]),
   ("FOGLI DI CALCOLO", ["XLSX, XLS e CSV con formule, formati, ordinamento, filtri, più fogli e grafici"]),
   ("PRESENTAZIONI", ["PPTX: testi, diapositive, forme, immagini, sfondi e modalità presentazione"]),
   ("PDF", ["Leggi, cerca, evidenzia, commenta, aggiungi testo e compila moduli", "Firma autografa con il dito", "Unisci, dividi, riordina, ruota, comprimi e proteggi con password", "Converti documenti e foto in PDF"]),
   ("SCANNER E TESTO DALLE FOTO", ["Rilevamento automatico dei bordi, correzione prospettica e filtri", "Riconoscimento del testo (OCR) senza internet: PDF con testo ricercabile", "Estrai il testo da qualsiasi foto di un foglio"]),
   ("PER TUTTE LE ETÀ", ["Tre modalità: semplice (pulsanti grandi e frasi chiare), equilibrata e avanzata", "Aiuto passo passo: firmare e inviare con WhatsApp, scansionare, unire PDF, stampare", "Testo grande, contrasto elevato, tema scuro e compatibilità con TalkBack"]),
   ("PRIVACY", ["Questa versione non ha il permesso di accedere a internet", "Niente pubblicità, niente tracciamento, niente statistiche", "Il profilo (facoltativo) resta solo sul telefono"]),
   "Software libero con licenza GPL-3.0. Codice sorgente: https://github.com/daniespiritub/matita"],
 "en-US": ["Matita is a complete, free office suite for Android: no ads, no subscriptions, no accounts and no paid features. It works offline and your documents never leave your phone.",
   ("TEXT DOCUMENTS", ["Open, edit and save DOCX and TXT, keeping the file's original formatting", "Bold, italic, colours, sizes, lists, headings, tables, header, footer and page numbers", "Find and replace, word count, voice dictation and read aloud", "Autosave and recovery after an unexpected close"]),
   ("SPREADSHEETS", ["XLSX, XLS and CSV with formulas, formats, sorting, filters, several sheets and charts"]),
   ("PRESENTATIONS", ["PPTX: text, slides, shapes, images, backgrounds and slideshow"]),
   ("PDF", ["Read, search, highlight, comment, add text and fill in forms", "Handwritten signature with your finger", "Merge, split, reorder, rotate, compress and password-protect", "Convert documents and photos to PDF"]),
   ("SCANNER AND TEXT FROM PHOTOS", ["Automatic edge detection, perspective correction and filters", "Offline text recognition (OCR): PDFs with searchable text", "Extract the text from any photo of a paper"]),
   ("FOR ALL AGES", ["Three modes: simple (large buttons, plain words), balanced and advanced", "Step-by-step help: sign and send by WhatsApp, scan, merge PDFs, print", "Large text, high contrast, dark theme and TalkBack support"]),
   ("PRIVACY", ["This version has no internet permission", "No ads, no trackers, no statistics", "The (optional) profile stays on your phone"]),
   "Free software under the GPL-3.0 licence. Source code: https://github.com/daniespiritub/matita"],
}
CHANGE = {"es-ES": "Primera versión: documentos, hojas, presentaciones, PDF, escáner con OCR y tres modos de interfaz.",
          "it-IT": "Prima versione: documenti, fogli, presentazioni, PDF, scanner con OCR e tre modalità di interfaccia.",
          "en-US": "First release: documents, spreadsheets, presentations, PDF, scanner with OCR and three interface modes."}
SHOTS = ["1-L-simple", "2-L-balanced", "3-L-advanced", "4-L-guides", "5-L-library", "6-D-simple", "7-D-balanced"]
FONT = "app/src/main/res/font/figtree.ttf"

def font(size, weight):
    f = ImageFont.truetype(FONT, size)
    try: f.set_variation_by_axes([weight])
    except Exception: pass
    return f

def mark(px, bg=(52, 81, 209)):
    """The launcher mark, drawn from the same geometry as ic_launcher_foreground.xml."""
    s = px / 108; im = Image.new("RGB", (px, px), bg); d = ImageDraw.Draw(im); r = 5.2 * 1.35 * s / 2
    def t(x, y): return ((41 + (x - 41) * 1.35 + 13) * s, (67 + (y - 67) * 1.35 - 14) * s)
    def bez(p0, p1, p2, p3, n=200): return [tuple((1-u)**3*a + 3*(1-u)**2*u*b + 3*(1-u)*u**2*c + u**3*e for a, b, c, e in zip(p0, p1, p2, p3)) for u in [i/n for i in range(n+1)]]
    def seg(a, b, n=200): return [(a[0] + (b[0]-a[0])*i/n, a[1] + (b[1]-a[1])*i/n) for i in range(n+1)]
    for p in seg((30,77),(30,62)) + bez((30,62),(30,54.5),(41,54.5),(41,62)) + seg((41,62),(41,77)) + bez((41,62),(41,54.5),(52,54.5),(52,62)) + seg((52,62),(52,73)):
        x, y = t(*p); d.ellipse([x-r, y-r, x+r, y+r], fill="white")
    d.polygon([t(49.4,73), t(54.6,73), t(52,79.5)], fill="white"); return im

def full_text(loc):
    out = []
    for part in SECTIONS[loc]:
        if isinstance(part, str): out.append(part)
        else: out.append(part[0] + "\n" + "\n".join("• " + x for x in part[1]))
    return "\n\n".join(out)

for loc, (title, short, tagline) in L.items():
    full = full_text(loc)
    assert len(title) <= 30 and len(short) <= 80 and len(full) <= 4000, (loc, len(title), len(short), len(full))
    p = f"fastlane/metadata/android/{loc}"
    os.makedirs(f"{p}/images/phoneScreenshots", exist_ok=True); os.makedirs(f"{p}/changelogs", exist_ok=True)
    for name, text in [("title.txt", title), ("short_description.txt", short), ("full_description.txt", full), ("changelogs/1.txt", CHANGE[loc])]:
        open(f"{p}/{name}", "w", encoding="utf-8").write(text)
    mark(512).save(f"{p}/images/icon.png")
    fg = Image.new("RGB", (1024, 500), (52, 81, 209)); fg.paste(mark(300), (70, 100)); d = ImageDraw.Draw(fg)
    d.text((420, 150), "Matita", font=font(96, 700), fill="white")
    words, cur, lines = tagline.split(), "", []
    for w in words:
        tryline = (cur + " " + w).strip()
        if d.textlength(tryline, font=font(34, 500)) > 560: lines.append(cur); cur = w
        else: cur = tryline
    lines.append(cur)
    for i, ln in enumerate(lines): d.text((424, 280 + i * 46), ln, font=font(34, 500), fill=(221, 226, 255))
    fg.save(f"{p}/images/featureGraphic.png")
    for i, s in enumerate(SHOTS, 1):
        shutil.copy(f"testdata/screens/v4/{s}.png", f"{p}/images/phoneScreenshots/{i}.png")
    print(loc, len(title), len(short), len(full))
