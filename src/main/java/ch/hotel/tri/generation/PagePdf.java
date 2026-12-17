package ch.hotel.tri.generation;

import com.google.zxing.common.BitMatrix;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

/** Une page A4 écrite ligne par ligne avec PDFBox (polices standard, texte extractible). */
final class PagePdf implements AutoCloseable {

    static final float MARGE = 56;
    private static final PDType1Font NORMAL = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    private static final PDType1Font GRAS = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);

    private final PDDocument doc = new PDDocument();
    private final PDPageContentStream cs;
    private float y = PDRectangle.A4.getHeight() - MARGE;

    PagePdf() throws IOException {
        PDPage page = new PDPage(PDRectangle.A4);
        doc.addPage(page);
        cs = new PDPageContentStream(doc, page);
    }

    float y() {
        return y;
    }

    void espace(float h) {
        y -= h;
    }

    void ligne(String texte) throws IOException {
        ecrire(MARGE, texte, NORMAL, 10);
        y -= 14;
    }

    void titre(String texte) throws IOException {
        ecrire(MARGE, texte, GRAS, 16);
        y -= 24;
    }

    void gras(String texte) throws IOException {
        ecrire(MARGE, texte, GRAS, 10);
        y -= 14;
    }

    /** Ligne de tableau : colonnes aux abscisses données (la dernière alignée à droite). */
    void colonnes(float[] x, String[] textes, boolean gras) throws IOException {
        PDType1Font f = gras ? GRAS : NORMAL;
        for (int i = 0; i < textes.length; i++) {
            float xi = x[i];
            if (i == textes.length - 1) {
                xi = x[i] - f.getStringWidth(propre(textes[i])) / 1000 * 10;
            }
            ecrire(xi, textes[i], f, 10);
        }
        y -= 14;
    }

    private void ecrire(float x, String texte, PDType1Font f, float taille) throws IOException {
        cs.beginText();
        cs.setFont(f, taille);
        cs.newLineAtOffset(x, y);
        cs.showText(propre(texte));
        cs.endText();
    }

    /** Les polices standard (WinAnsi) n'ont pas tous les caractères. */
    private static String propre(String t) {
        return t.replace('’', '\'').replace("≠", "<>").replace("–", "-");
    }

    void trait() throws IOException {
        cs.moveTo(MARGE, y + 10);
        cs.lineTo(PDRectangle.A4.getWidth() - MARGE, y + 10);
        cs.stroke();
        y -= 6;
    }

    /** Dessine un code QR (avec la croix suisse au centre) ; coin inférieur gauche en (x, y0). */
    void qr(BitMatrix m, float x, float y0, float taille) throws IOException {
        float module = taille / m.getWidth();
        cs.setNonStrokingColor(0f, 0f, 0f);
        for (int i = 0; i < m.getWidth(); i++) {
            for (int j = 0; j < m.getHeight(); j++) {
                if (m.get(i, j)) {
                    cs.addRect(x + i * module, y0 + taille - (j + 1) * module, module, module);
                }
            }
        }
        cs.fill();
        float c = taille * 7 / 46;           // croix suisse : 7 mm sur 46 mm
        float cx = x + (taille - c) / 2;
        float cy = y0 + (taille - c) / 2;
        cs.setNonStrokingColor(1f, 1f, 1f);
        cs.addRect(cx - module, cy - module, c + 2 * module, c + 2 * module);
        cs.fill();
        cs.setNonStrokingColor(0f, 0f, 0f);
        cs.addRect(cx, cy, c, c);
        cs.fill();
        cs.setNonStrokingColor(1f, 1f, 1f);
        float b = c / 5;
        cs.addRect(cx + 2 * b, cy + b * 0.8f, b, c - 1.6f * b);
        cs.addRect(cx + b * 0.8f, cy + 2 * b, c - 1.6f * b, b);
        cs.fill();
        cs.setNonStrokingColor(0f, 0f, 0f);
    }

    void texteA(float x, float y0, String texte, boolean gras, float taille) throws IOException {
        cs.beginText();
        cs.setFont(gras ? GRAS : NORMAL, taille);
        cs.newLineAtOffset(x, y0);
        cs.showText(propre(texte));
        cs.endText();
    }

    byte[] octets() throws IOException {
        cs.close();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc.save(out);
        return out.toByteArray();
    }

    @Override
    public void close() throws IOException {
        doc.close();
    }
}
