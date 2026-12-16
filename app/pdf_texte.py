"""Lecture du texte d'un PDF (l'API Decisions lit du texte, pas un PDF)."""
import pypdfium2 as pdfium

MAX_CARACTERES = 20_000  # largement suffisant pour trier ; évite d'envoyer des PDF énormes


def extraire_texte(pdf_bytes: bytes) -> str:
    pdf = pdfium.PdfDocument(pdf_bytes)
    try:
        pages = []
        for page in pdf:
            textpage = page.get_textpage()
            pages.append(textpage.get_text_range())
            textpage.close()
            page.close()
    finally:
        pdf.close()
    texte = "\n".join(pages).replace("\r\n", "\n").strip()
    return texte[:MAX_CARACTERES]
