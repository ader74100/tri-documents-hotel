package ch.hotel.tri.facture;

import java.math.BigDecimal;
import java.util.List;

/** Résultat de la lecture d'une facture : QR (sans IA), extraction (Claude) et erreurs. */
public record LectureFacture(QrFacture qr, Extraction extraction, List<String> erreurs, String connaissance) implements java.io.Serializable {

    /** Sans règle ni mémoire. */
    public LectureFacture(QrFacture qr, Extraction extraction, List<String> erreurs) {
        this(qr, extraction, erreurs, null);
    }

    /** Ce que Claude a lu dans le corps de la facture (date au format JJ.MM.AAAA). */
    public record Extraction(String fournisseur, String date, String numero,
                             BigDecimal montantHt, BigDecimal montantTva, BigDecimal montantTtc) implements java.io.Serializable {}
}
