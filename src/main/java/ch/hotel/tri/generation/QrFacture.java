package ch.hotel.tri.generation;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;

/** Contenu d'un QR-facture suisse (Swiss Payments Code, version 0200) et son code QR. */
final class QrFacture {
    private QrFacture() {}

    record Adresse(String nom, String rue, String numero, String npa, String localite) {}

    static final Adresse HOTEL = new Adresse("Hôtel Les Mélèzes SA", "Route des Mélèzes", "12", "1874", "Champéry");

    /** Texte du QR. montant null = QR sans montant (le payeur le saisit). */
    static String contenu(String iban, Adresse creancier, BigDecimal montant, String reference, String message) {
        List<String> l = new java.util.ArrayList<>(List.of("SPC", "0200", "1", iban));
        l.addAll(adresse(creancier));
        l.addAll(List.of("", "", "", "", "", "", ""));           // créancier final (inutilisé)
        l.add(montant == null ? "" : montant.setScale(2).toPlainString());
        l.add("CHF");
        l.addAll(adresse(HOTEL));
        l.add("SCOR");
        l.add(reference);
        l.add(message);
        l.add("EPD");
        return String.join("\n", l);
    }

    private static List<String> adresse(Adresse a) {
        return List.of("S", a.nom(), a.rue(), a.numero(), a.npa(), a.localite(), "CH");
    }

    static BitMatrix code(String contenu) {
        try {
            return new QRCodeWriter().encode(contenu, BarcodeFormat.QR_CODE, 0, 0,
                    Map.of(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M,
                            EncodeHintType.CHARACTER_SET, "UTF-8", EncodeHintType.MARGIN, 0));
        } catch (WriterException e) {
            throw new IllegalStateException(e);
        }
    }

    /** IBAN suisse valide (clé de contrôle modulo 97) à partir d'un clearing et d'un compte. */
    static String iban(String clearing5, String compte12) {
        String bban = clearing5 + compte12;
        int cle = 98 - mod97(bban + "CH00");
        return "CH" + String.format("%02d", cle) + bban;
    }

    /** Référence créancier ISO 11649 (RF..), acceptée par le QR-facture avec le type SCOR. */
    static String referenceRf(String base) {
        int cle = 98 - mod97(base + "RF00");
        return "RF" + String.format("%02d", cle) + base;
    }

    private static int mod97(String s) {
        StringBuilder chiffres = new StringBuilder();
        for (char c : s.toCharArray()) {
            chiffres.append(Character.isDigit(c) ? String.valueOf(c) : String.valueOf(Character.toUpperCase(c) - 'A' + 10));
        }
        return new BigInteger(chiffres.toString()).mod(BigInteger.valueOf(97)).intValue();
    }
}
