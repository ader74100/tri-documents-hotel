package ch.hotel.tri.connaissance;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * La mémoire de l'application : les factures et offres déjà validées (statut « ok »),
 * retrouvées pour un nouveau document du même fournisseur et montrées à Claude en exemple.
 * Factures : on reconnaît le fournisseur par l'IBAN du QR-facture (lu sans IA), sinon par son nom
 * dans le texte du PDF. Offres : par le nom dans le texte. Rien n'est envoyé ailleurs qu'à Claude.
 */
@Service
public class MemoireFournisseurs {

    /** Nombre d'exemples montrés à Claude au plus. */
    public static final int EXEMPLES = 3;

    private static final DateTimeFormatter JJ_MM_AAAA = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    public record Exemple(String fournisseur, String numero, LocalDate date, LocalDate validite,
                          BigDecimal montantHt, BigDecimal montantTva, BigDecimal montantTtc,
                          String iban, LocalDateTime verifieLe) {
    }

    /** Une ligne de la page Règles : ce que l'application sait d'un fournisseur. */
    public record Fournisseur(String nom, String type, long documents, long verifies, String iban,
                              LocalDate dernier) {
    }

    private final JdbcClient jdbc;

    public MemoireFournisseurs(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static final String VALIDES = """
            FROM documents WHERE type = :type AND statut = 'ok' AND retire_le IS NULL AND fournisseur IS NOT NULL""";

    private static final String ORDRE = " ORDER BY CASE WHEN verifie_le IS NULL THEN 1 ELSE 0 END, mis_a_jour_le DESC, id DESC";

    /** Exemples validés du même fournisseur : par IBAN d'abord, sinon par nom trouvé dans le texte. */
    public List<Exemple> exemples(String type, String iban, String textePdf) {
        if (iban != null && !iban.isBlank()) {
            List<Exemple> parIban = jdbc.sql("SELECT fournisseur, numero, date_document AS date, validite, montant_ht, "
                            + "montant_tva, montant_ttc, iban, verifie_le " + VALIDES + " AND iban = :iban" + ORDRE)
                    .param("type", type).param("iban", iban.replace(" ", "")).query(Exemple.class).list();
            if (!parIban.isEmpty()) {
                return parIban.subList(0, Math.min(EXEMPLES, parIban.size()));
            }
        }
        String nom = nomDansLeTexte(type, textePdf);
        if (nom == null) {
            return List.of();
        }
        List<Exemple> parNom = jdbc.sql("SELECT fournisseur, numero, date_document AS date, validite, montant_ht, "
                        + "montant_tva, montant_ttc, iban, verifie_le " + VALIDES + " AND fournisseur = :f" + ORDRE)
                .param("type", type).param("f", nom).query(Exemple.class).list();
        return parNom.subList(0, Math.min(EXEMPLES, parNom.size()));
    }

    /** Le plus long nom de fournisseur connu qui apparaît dans le texte du PDF, ou null. */
    String nomDansLeTexte(String type, String textePdf) {
        if (textePdf == null || textePdf.isBlank()) {
            return null;
        }
        String texte = simplifier(textePdf);
        return jdbc.sql("SELECT DISTINCT fournisseur " + VALIDES).param("type", type).query(String.class).list()
                .stream().filter(n -> simplifier(n).length() >= 4 && texte.contains(simplifier(n)))
                .max(Comparator.comparingInt(String::length)).orElse(null);
    }

    static String simplifier(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").strip();
    }

    /** Texte ajouté aux consignes de Claude, vide s'il n'y a pas d'exemple. */
    public static String consigne(String type, List<Exemple> exemples) {
        if (exemples.isEmpty()) {
            return "";
        }
        boolean facture = Connaissance.FACTURE.equals(type);
        StringBuilder s = new StringBuilder("\n\nMémoire : ")
                .append(facture ? "factures" : "offres")
                .append(" de ce fournisseur déjà validées à l'hôtel. Sers-t'en pour écrire le nom du fournisseur ")
                .append("exactement de la même façon et pour savoir où trouver les informations dans ce modèle de ")
                .append("document. Les valeurs à rendre viennent uniquement du document joint : ne recopie jamais ")
                .append("un numéro, une date ou un montant de ces exemples.\n");
        for (Exemple e : exemples) {
            s.append("- fournisseur « ").append(e.fournisseur()).append(" »");
            if (facture) {
                s.append(", numéro « ").append(val(e.numero())).append(" »")
                        .append(", date ").append(date(e.date()))
                        .append(", HT ").append(val(e.montantHt()))
                        .append(", TVA ").append(val(e.montantTva()))
                        .append(", TTC ").append(val(e.montantTtc()));
            } else {
                s.append(", date ").append(date(e.date()))
                        .append(", validité ").append(date(e.validite()))
                        .append(", total HT ").append(val(e.montantHt()));
            }
            s.append(e.verifieLe() != null ? " (vérifié à la main)" : "").append('\n');
        }
        return s.toString();
    }

    private static String date(LocalDate d) {
        return d == null ? "absente" : d.format(JJ_MM_AAAA);
    }

    private static String val(Object v) {
        return v == null ? "absent" : v.toString();
    }

    /** Ce que l'application a appris : fournisseurs des documents validés. */
    public List<Fournisseur> fournisseurs() {
        List<Fournisseur> r = new ArrayList<>();
        for (String type : List.of(Connaissance.FACTURE, Connaissance.OFFRE)) {
            r.addAll(jdbc.sql("SELECT fournisseur AS nom, type, COUNT(*) AS documents, "
                            + "SUM(CASE WHEN verifie_le IS NULL THEN 0 ELSE 1 END) AS verifies, MAX(iban) AS iban, "
                            + "MAX(date_document) AS dernier " + VALIDES + " GROUP BY fournisseur, type ORDER BY fournisseur")
                    .param("type", type).query(Fournisseur.class).list());
        }
        return r;
    }
}
