package ch.hotel.tri.offre;

import java.math.BigDecimal;
import java.util.List;

/** Résultat de la lecture d'une offre par Claude, et les erreurs éventuelles. */
public record LectureOffre(Extraction extraction, List<String> erreurs, String connaissance) implements java.io.Serializable {

    /** Sans règle ni mémoire. */
    public LectureOffre(Extraction extraction, List<String> erreurs) {
        this(extraction, erreurs, null);
    }

    /** Dates au format JJ.MM.AAAA ; prix = montant de la ligne (négatif pour une reprise). */
    public record Extraction(String fournisseur, String date, String validite, BigDecimal totalHt, List<Ligne> lignes) implements java.io.Serializable {}

    public record Ligne(String designation, BigDecimal quantite, BigDecimal prix) implements java.io.Serializable {}
}
