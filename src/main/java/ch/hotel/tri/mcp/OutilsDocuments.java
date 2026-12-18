package ch.hotel.tri.mcp;

import ch.hotel.tri.document.Document;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Outils du serveur MCP : lecture seule de la base (aucune écriture, aucun appel à Claude).
 * Les documents retirés (retire_le) sont exclus. Montants en CHF.
 */
@Service
public class OutilsDocuments {

    static final int LIMITE_MAX = 200;
    private static final String COLONNES = "id, fichier, type, statut, fournisseur, date_document, numero, "
            + "montant_ht, montant_tva, montant_ttc, validite, provenance, verifie_le";

    private final JdbcClient jdbc;

    public OutilsDocuments(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Tool(name = "rechercher_documents", description = """
            Cherche des documents de l'hôtel (factures, offres, courrier, à trier) dans la base, en lecture seule.
            Tous les filtres sont facultatifs. Renvoie au plus 'limite' documents, les plus récents d'abord.""")
    public List<Map<String, Object>> rechercherDocuments(
            @ToolParam(required = false, description = "Texte cherché dans le nom du fichier, le fournisseur ou le numéro") String texte,
            @ToolParam(required = false, description = "facture, offre, courrier ou a_trier") String type,
            @ToolParam(required = false, description = "ok ou a_verifier") String statut,
            @ToolParam(required = false, description = "Nom du fournisseur (ou une partie)") String fournisseur,
            @ToolParam(required = false, description = "Date du document minimale, AAAA-MM-JJ") String depuis,
            @ToolParam(required = false, description = "Date du document maximale, AAAA-MM-JJ") String jusqua,
            @ToolParam(required = false, description = "Nombre maximal de résultats (défaut 50, max 200)") Integer limite) {
        StringBuilder sql = new StringBuilder("SELECT " + COLONNES + " FROM documents WHERE retire_le IS NULL");
        Map<String, Object> p = new LinkedHashMap<>();
        if (rempli(texte)) {
            sql.append(" AND (LOWER(fichier) LIKE :t OR LOWER(COALESCE(fournisseur,'')) LIKE :t OR LOWER(COALESCE(numero,'')) LIKE :t)");
            p.put("t", "%" + texte.strip().toLowerCase() + "%");
        }
        if (rempli(type)) { sql.append(" AND type = :type"); p.put("type", type(type)); }
        if (rempli(statut)) { sql.append(" AND statut = :statut"); p.put("statut", statut(statut)); }
        if (rempli(fournisseur)) {
            sql.append(" AND LOWER(COALESCE(fournisseur,'')) LIKE :f");
            p.put("f", "%" + fournisseur.strip().toLowerCase() + "%");
        }
        if (rempli(depuis)) { sql.append(" AND date_document >= :depuis"); p.put("depuis", LocalDate.parse(depuis.strip())); }
        if (rempli(jusqua)) { sql.append(" AND date_document <= :jusqua"); p.put("jusqua", LocalDate.parse(jusqua.strip())); }
        sql.append(" ORDER BY COALESCE(date_document, cree_le) DESC, id DESC LIMIT ").append(borne(limite, 50));
        var requete = jdbc.sql(sql.toString());
        for (var e : p.entrySet()) {
            requete = requete.param(e.getKey(), e.getValue());
        }
        return requete.query().listOfRows();
    }

    @Tool(name = "lire_document", description = """
            Détail complet d'un document par son numéro (id) : champs lus, raisons du statut « à vérifier »,
            lignes d'une offre et historique des actions.""")
    public Map<String, Object> lireDocument(@ToolParam(description = "Numéro (id) du document") int id) {
        var doc = jdbc.sql("SELECT " + COLONNES + ", motifs, iban, montant_qr, reference, date_reception, "
                        + "verifie_commentaire, cree_le, mis_a_jour_le FROM documents WHERE id = :id AND retire_le IS NULL")
                .param("id", id).query().listOfRows();
        if (doc.isEmpty()) {
            return Map.of("erreur", "Aucun document avec le numéro " + id);
        }
        Map<String, Object> r = new LinkedHashMap<>(doc.get(0));
        r.put("lignes_offre", jdbc.sql("SELECT position, designation, quantite, prix FROM lignes_offre "
                + "WHERE document_id = :id ORDER BY position").param("id", id).query().listOfRows());
        r.put("historique", jdbc.sql("SELECT le, evenement, par, detail FROM journal WHERE document_id = :id ORDER BY le, id")
                .param("id", id).query().listOfRows());
        return r;
    }

    @Tool(name = "documents_a_verifier", description = "Liste des documents au statut « à vérifier », avec la raison de chaque alerte.")
    public List<Map<String, Object>> documentsAVerifier(
            @ToolParam(required = false, description = "Nombre maximal de résultats (défaut 50, max 200)") Integer limite) {
        return jdbc.sql("SELECT id, fichier, type, fournisseur, date_document, montant_ttc, montant_qr, motifs "
                        + "FROM documents WHERE retire_le IS NULL AND statut = :s ORDER BY id DESC LIMIT " + borne(limite, 50))
                .param("s", Document.A_VERIFIER).query().listOfRows();
    }

    @Tool(name = "totaux_par_fournisseur", description = """
            Totaux par fournisseur (nombre de documents, somme HT, TVA et TTC en CHF) pour un type de document,
            par défaut les factures, sur une période facultative.""")
    public List<Map<String, Object>> totauxParFournisseur(
            @ToolParam(required = false, description = "facture (défaut) ou offre") String type,
            @ToolParam(required = false, description = "Date du document minimale, AAAA-MM-JJ") String depuis,
            @ToolParam(required = false, description = "Date du document maximale, AAAA-MM-JJ") String jusqua) {
        StringBuilder sql = new StringBuilder("SELECT COALESCE(fournisseur, '(inconnu)') AS fournisseur, COUNT(*) AS nombre, "
                + "SUM(montant_ht) AS total_ht, SUM(montant_tva) AS total_tva, SUM(montant_ttc) AS total_ttc "
                + "FROM documents WHERE retire_le IS NULL AND type = :type");
        List<Object[]> p = new ArrayList<>();
        if (rempli(depuis)) { sql.append(" AND date_document >= :depuis"); p.add(new Object[]{"depuis", LocalDate.parse(depuis.strip())}); }
        if (rempli(jusqua)) { sql.append(" AND date_document <= :jusqua"); p.add(new Object[]{"jusqua", LocalDate.parse(jusqua.strip())}); }
        sql.append(" GROUP BY COALESCE(fournisseur, '(inconnu)') ORDER BY total_ttc DESC");
        var requete = jdbc.sql(sql.toString()).param("type", rempli(type) ? type(type) : Document.FACTURE);
        for (Object[] e : p) {
            requete = requete.param((String) e[0], e[1]);
        }
        return requete.query().listOfRows();
    }

    @Tool(name = "statistiques", description = "Nombre de documents par type et par statut, et nombre de documents retirés.")
    public List<Map<String, Object>> statistiques() {
        return jdbc.sql("SELECT type, statut, COUNT(*) AS nombre, SUM(CASE WHEN retire_le IS NOT NULL THEN 1 ELSE 0 END) AS retires "
                + "FROM documents GROUP BY type, statut ORDER BY type, statut").query().listOfRows();
    }

    @Tool(name = "regles_actives", description = "Règles actives que l'utilisateur a données à Claude (page Règles et mémoire).")
    public List<Map<String, Object>> reglesActives() {
        return jdbc.sql("SELECT id, texte, portee, cree_le FROM regles WHERE desactive_le IS NULL ORDER BY id").query().listOfRows();
    }

    /** Accepte « a_trier », « à trier » ou la valeur exacte de la base. */
    static String type(String t) {
        String v = t.strip().toLowerCase();
        return v.startsWith("a_trier") || v.startsWith("à trier") || v.startsWith("a trier") ? Document.A_TRIER : v;
    }

    /** Accepte « a_verifier », « à vérifier » ou « ok ». */
    static String statut(String s) {
        String v = s.strip().toLowerCase();
        return v.equals("ok") ? Document.OK : v.replace('_', ' ').replace("a verifier", Document.A_VERIFIER);
    }

    private static boolean rempli(String s) {
        return s != null && !s.isBlank();
    }

    private static int borne(Integer limite, int defaut) {
        return limite == null || limite < 1 ? defaut : Math.min(limite, LIMITE_MAX);
    }
}
