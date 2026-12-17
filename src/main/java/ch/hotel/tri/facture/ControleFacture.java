package ch.hotel.tri.facture;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** Contrôles d'une facture lue (sans IA) : la liste des motifs ; vide = ok. */
public final class ControleFacture {
    private ControleFacture() {}

    static final BigDecimal TOLERANCE = new BigDecimal("0.05");   // arrondi suisse aux 5 centimes

    public static List<String> motifs(LectureFacture l) {
        List<String> m = new ArrayList<>(l.erreurs());
        var e = l.extraction();
        var q = l.qr();
        if (e != null) {
            manquant(m, e.fournisseur(), "fournisseur");
            manquant(m, e.date(), "date");
            manquant(m, e.numero(), "numéro");
            manquant(m, e.montantHt(), "montant HT");
            manquant(m, e.montantTva(), "TVA");
            manquant(m, e.montantTtc(), "TTC");
        }
        if (q != null) {
            if (q.iban() == null) {
                m.add("IBAN absent du QR");
            }
            if (q.reference() == null) {
                m.add("référence absente du QR");
            }
            if (q.montant() == null) {
                m.add("montant absent du QR-facture : reporter le total à la main");
            }
        }
        BigDecimal ttc = e == null ? null : e.montantTtc();
        if (q != null && q.montant() != null && ttc != null && q.montant().compareTo(ttc) != 0) {
            m.add("montant du QR (" + chf(q.montant()) + ") ≠ total de la facture (" + chf(ttc) + ")");
        }
        if (e != null && e.montantHt() != null && e.montantTva() != null && ttc != null) {
            BigDecimal somme = e.montantHt().add(e.montantTva());
            if (somme.subtract(ttc).abs().compareTo(TOLERANCE) > 0) {
                m.add("HT + TVA (" + chf(somme) + ") ≠ TTC (" + chf(ttc) + ")");
            }
        }
        return m;
    }

    private static void manquant(List<String> m, Object v, String libelle) {
        if (v == null) {
            m.add(libelle + " manquant");
        }
    }

    public static String chf(BigDecimal v) {
        var s = new java.text.DecimalFormatSymbols();
        s.setGroupingSeparator('\'');
        s.setDecimalSeparator('.');
        return new java.text.DecimalFormat("#,##0.00", s).format(v);
    }
}
