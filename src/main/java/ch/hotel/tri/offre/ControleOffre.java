package ch.hotel.tri.offre;

import ch.hotel.tri.document.DocumentRepository;
import ch.hotel.tri.facture.ControleFacture;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Contrôles d'une offre lue (sans IA) : la liste des motifs ; vide = ok. */
public final class ControleOffre {
    private ControleOffre() {}

    static final BigDecimal TOLERANCE = new BigDecimal("0.05");

    public static List<String> motifs(LectureOffre l, LocalDate aujourdhui) {
        List<String> m = new ArrayList<>(l.erreurs());
        var e = l.extraction();
        if (e == null) {
            return m;
        }
        if (e.fournisseur() == null) {
            m.add("fournisseur manquant");
        }
        if (e.date() == null) {
            m.add("date manquant");
        }
        if (e.validite() == null) {
            m.add("validité manquant");
        }
        if (e.totalHt() == null) {
            m.add("total HT manquant");
        }
        if (e.lignes().isEmpty()) {
            m.add("aucune ligne lue");
        }
        BigDecimal somme = BigDecimal.ZERO;
        for (int i = 0; i < e.lignes().size(); i++) {
            var li = e.lignes().get(i);
            if (li.quantite() == null || li.prix() == null) {
                m.add("ligne " + (i + 1) + " incomplète");
            }
            if (li.prix() != null) {
                somme = somme.add(li.prix());
            }
        }
        if (e.totalHt() != null && !e.lignes().isEmpty() && somme.subtract(e.totalHt()).abs().compareTo(TOLERANCE) > 0) {
            m.add("somme des lignes (" + ControleFacture.chf(somme) + ") ≠ total HT (" + ControleFacture.chf(e.totalHt()) + ")");
        }
        if (e.validite() != null) {
            LocalDate v = DocumentRepository.dateSuisse(e.validite());
            if (v == null) {
                m.add("date de validité illisible : " + e.validite());
            } else if (v.isBefore(aujourdhui)) {
                m.add("offre expirée le " + e.validite());
            }
        }
        return m;
    }
}
