package ch.hotel.tri.facture;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;

/**
 * Lit le code QR d'un PDF sans IA : la page est rendue en image (PDFBox) puis décodée (ZXing).
 * Le décodage dépend de la finesse du rendu : on essaie plusieurs résolutions et rendus.
 */
public final class LecteurQr {
    private LecteurQr() {}

    private static final Object[][] ESSAIS = {
            {200, ImageType.RGB}, {300, ImageType.GRAY}, {150, ImageType.RGB},
            {300, ImageType.RGB}, {200, ImageType.GRAY}, {150, ImageType.GRAY}, {250, ImageType.BINARY},
    };

    /** Texte du premier code QR trouvé sur une page du PDF, ou vide s'il n'y en a pas. */
    public static Optional<String> lire(byte[] pdf) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            PDFRenderer rendu = new PDFRenderer(doc);
            for (int page = 0; page < doc.getNumberOfPages(); page++) {
                for (Object[] e : ESSAIS) {
                    BufferedImage img = rendu.renderImageWithDPI(page, (Integer) e[0], (ImageType) e[1]);
                    Optional<String> texte = decoder(img);
                    if (texte.isPresent()) {
                        return texte;
                    }
                }
            }
        }
        return Optional.empty();
    }

    private static Optional<String> decoder(BufferedImage img) {
        int[] px = img.getRGB(0, 0, img.getWidth(), img.getHeight(), null, 0, img.getWidth());
        var source = new RGBLuminanceSource(img.getWidth(), img.getHeight(), px);
        try {
            return Optional.of(new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(source)),
                    Map.of(DecodeHintType.TRY_HARDER, true)).getText());
        } catch (ReaderException e) {
            return Optional.empty();
        }
    }
}
