"""Lecture du QR-facture suisse, sans IA : pypdfium2 (rendu de la page) + zxing-cpp (décodage).

Format Swiss Payments Code (SPC, version 0200), une donnée par ligne :
  3 IBAN · 5 nom du créancier · 18 montant · 19 monnaie · 27 type de référence · 28 référence
  29 communication · 21 nom du débiteur
"""
from dataclasses import dataclass, asdict

import pypdfium2 as pdfium
import zxingcpp

ECHELLE_RENDU = 3  # ~216 dpi : suffisant pour décoder le QR de façon fiable


@dataclass
class QRFacture:
    iban: str
    montant: float | None      # None si le montant n'est pas imprimé dans le QR
    monnaie: str
    reference: str
    type_reference: str        # QRR, SCOR ou NON
    creancier: str
    debiteur: str
    communication: str
    page: int

    def as_dict(self):
        return asdict(self)


def parser_spc(texte: str, page: int = 1) -> QRFacture | None:
    lignes = texte.replace("\r\n", "\n").replace("\r", "\n").split("\n")
    if len(lignes) < 31 or lignes[0] != "SPC":
        return None
    lignes += [""] * 3
    montant = lignes[18].strip()
    return QRFacture(
        iban=lignes[3].strip(),
        montant=float(montant) if montant else None,
        monnaie=lignes[19].strip(),
        reference=lignes[28].strip(),
        type_reference=lignes[27].strip(),
        creancier=lignes[5].strip(),
        debiteur=lignes[21].strip(),
        communication=lignes[29].strip(),
        page=page,
    )


def lire_qr(pdf_bytes: bytes) -> QRFacture | None:
    """Cherche un QR-facture sur les pages du PDF (de la dernière à la première)."""
    pdf = pdfium.PdfDocument(pdf_bytes)
    try:
        for i in reversed(range(len(pdf))):
            image = pdf[i].render(scale=ECHELLE_RENDU).to_pil()
            for code in zxingcpp.read_barcodes(image, formats=zxingcpp.BarcodeFormat.QRCode):
                qr = parser_spc(code.text, page=i + 1)
                if qr:
                    return qr
    finally:
        pdf.close()
    return None
