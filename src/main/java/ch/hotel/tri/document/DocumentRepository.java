package ch.hotel.tri.document;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Lecture des tables « documents » et « lignes_offre » dans MySQL. */
@Repository
public class DocumentRepository {

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public DocumentRepository(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Documents encore présents dans le dossier, d'un type donné (null = tous). */
    public List<Document> actuels(String type) {
        String sql = "SELECT * FROM documents WHERE retire_le IS NULL"
                + (type == null ? "" : " AND type = :type")
                + " ORDER BY date_document DESC, fichier";
        var requete = jdbc.sql(sql);
        if (type != null) {
            requete = requete.param("type", type);
        }
        return requete.query(this::document).list();
    }

    /** Documents à vérifier (encore présents). */
    public List<Document> aVerifier() {
        return jdbc.sql("SELECT * FROM documents WHERE retire_le IS NULL AND statut = :s ORDER BY type, fichier")
                .param("s", Document.A_VERIFIER).query(this::document).list();
    }

    /** Historique : tous les documents, y compris ceux retirés du dossier. */
    public List<Document> historique() {
        return jdbc.sql("SELECT * FROM documents ORDER BY COALESCE(retire_le, mis_a_jour_le) DESC, fichier")
                .query(this::document).list();
    }

    public Optional<Document> parId(long id) {
        return jdbc.sql("SELECT * FROM documents WHERE id = :id").param("id", id)
                .query(this::document).optional();
    }

    public List<LigneOffre> lignes(long documentId) {
        return jdbc.sql("SELECT * FROM lignes_offre WHERE document_id = :id ORDER BY position")
                .param("id", documentId)
                .query((rs, n) -> new LigneOffre(rs.getInt("position"), rs.getString("designation"),
                        rs.getBigDecimal("quantite"), rs.getBigDecimal("prix")))
                .list();
    }

    /** Nombre de documents actuels par type, et nombre à vérifier par type. */
    public Map<String, long[]> compteurs() {
        Map<String, long[]> c = new LinkedHashMap<>();
        for (String t : List.of(Document.FACTURE, Document.OFFRE, Document.COURRIER, Document.A_TRIER)) {
            c.put(t, new long[] {0, 0});
        }
        jdbc.sql("SELECT type, statut, COUNT(*) AS n FROM documents WHERE retire_le IS NULL GROUP BY type, statut")
                .query(rs -> {
                    long[] v = c.computeIfAbsent(rs.getString("type"), k -> new long[] {0, 0});
                    v[0] += rs.getLong("n");
                    if (Document.A_VERIFIER.equals(rs.getString("statut"))) {
                        v[1] += rs.getLong("n");
                    }
                });
        return c;
    }

    public long nombreRetires() {
        return jdbc.sql("SELECT COUNT(*) FROM documents WHERE retire_le IS NOT NULL").query(Long.class).single();
    }

    private Document document(ResultSet rs, int n) throws SQLException {
        return new Document(
                rs.getLong("id"), rs.getString("fichier"), rs.getString("type"), rs.getString("statut"),
                motifs(rs.getString("motifs")), rs.getString("fournisseur"),
                date(rs, "date_document"), rs.getString("numero"),
                rs.getBigDecimal("montant_ht"), rs.getBigDecimal("montant_tva"), rs.getBigDecimal("montant_ttc"),
                rs.getString("iban"), rs.getBigDecimal("montant_qr"), rs.getString("reference"),
                date(rs, "validite"), date(rs, "date_reception"), rs.getString("fiche"),
                horodatage(rs, "cree_le"), horodatage(rs, "mis_a_jour_le"), horodatage(rs, "retire_le"));
    }

    private List<String> motifs(String texte) {
        if (texte == null || texte.isBlank()) {
            return List.of();
        }
        try {
            String t = texte.strip();
            if (t.startsWith("\"")) {          // JSON encodé deux fois (selon le pilote)
                t = json.readValue(t, String.class);
            }
            return json.readValue(t, new TypeReference<List<String>>() { });
        } catch (Exception e) {
            return List.of(texte);
        }
    }

    private static java.time.LocalDate date(ResultSet rs, String col) throws SQLException {
        var d = rs.getDate(col);
        return d == null ? null : d.toLocalDate();
    }

    private static LocalDateTime horodatage(ResultSet rs, String col) throws SQLException {
        Timestamp t = rs.getTimestamp(col);
        return t == null ? null : t.toLocalDateTime();
    }
}
