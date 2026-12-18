package ch.hotel.tri.facture;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Contenu utile d'un QR-facture suisse (Swiss Payments Code, SPC 0200), une donnée par ligne :
 * ligne 4 = IBAN, ligne 19 = montant (vide si non imprimé), ligne 29 = référence.
 */
public record QrFacture(String iban, BigDecimal montant, String reference) implements java.io.Serializable {

    public static Optional<QrFacture> depuisTexte(String texte) {
        String[] l = texte.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        if (l.length < 29 || !"SPC".equals(l[0].strip())) {
            return Optional.empty();
        }
        String montant = l[18].strip();
        BigDecimal m = null;
        if (!montant.isEmpty()) {
            try {
                m = new BigDecimal(montant);
            } catch (NumberFormatException e) {
                m = null;
            }
        }
        return Optional.of(new QrFacture(vide(l[3]), m, vide(l[28])));
    }

    private static String vide(String s) {
        String t = s.strip();
        return t.isEmpty() ? null : t;
    }
}
