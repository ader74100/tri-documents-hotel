package ch.hotel.tri.tri;

import java.io.IOException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

/** Lecture du texte d'un PDF avec Apache PDFBox (sans IA). */
public final class PdfTexte {
    private PdfTexte() {}

    public static String extraire(byte[] pdf) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(doc).strip();
        }
    }
}
