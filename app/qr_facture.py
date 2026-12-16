"""Lecture du QR-facture suisse, par une librairie, sans IA.

Librairies : pypdfium2 (rendu de la page PDF en image) + zxing-cpp (décodage du QR code).
Le contenu du QR suit la norme Swiss Payments Code (SPC, version 0200), une donnée par ligne :
ligne 4 = IBAN, ligne 19 = montant, ligne 29 = référence.
"""
from dataclasses import dataclass, asdict

import pypdfium2 as pdfium
import zxingcpp

ECHELLE_RENDU = 3  # ~216 dpi : suffisant pour décoder le QR de façon fiable


@dataclass
class QRFacture:
    iban: str
    montant: float | None      # None si le montant n'est pas imprimé dans le QR
    reference: str

    def as_dict(self):
        return asdict(self)


def parser_spc(texte: str) -> QRFacture | None:
    lignes = texte.replace("\r\n", "\n").replace("\r", "\n").split("\n")
    if len(lignes) < 29 or lignes[0] != "SPC":
        return None
    montant = lignes[18].strip()
    return QRFacture(
        iban=lignes[3].strip(),
        montant=float(montant) if montant else None,
        reference=lignes[28].strip(),
    )


def lire_qr(pdf_bytes: bytes) -> QRFacture | None:
    """Cherche un QR-facture sur les pages du PDF (de la dernière à la première)."""
    pdf = pdfium.PdfDocument(pdf_bytes)
    try:
        for i in reversed(range(len(pdf))):
            image = pdf[i].render(scale=ECHELLE_RENDU).to_pil()
            for code in zxingcpp.read_barcodes(image, formats=zxingcpp.BarcodeFormat.QRCode):
                qr = parser_spc(code.text)
                if qr:
                    return qr
    finally:
        pdf.close()
    return None
