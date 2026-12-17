package ch.hotel.tri.document;

import java.math.BigDecimal;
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

    /**
     * Enregistre le résultat du tri (insertion, ou mise à jour si le fichier est déjà connu).
     * Rien n'est effacé : un document déjà en base garde sa date de premier traitement.
     */
    public long enregistrerTri(String fichier, String type, String statut, List<String> motifs,
                               java.time.LocalDate dateReception, Object fiche, String provenance, Long courrielId) {
        LocalDateTime maintenant = LocalDateTime.now();
        String motifsJson = ecrire(motifs);
        String ficheJson = ecrire(fiche);
        Optional<Long> existant = jdbc.sql("SELECT id FROM documents WHERE fichier = :f")
                .param("f", fichier).query(Long.class).optional();
        if (existant.isPresent()) {
            jdbc.sql("""
                    UPDATE documents SET type = :t, statut = :s, motifs = :m, date_reception = :r, fiche = :fi,
                      mis_a_jour_le = :maj, retire_le = NULL, provenance = :p, courriel_id = :c WHERE id = :id""")
                    .param("p", provenance).param("c", courrielId).param("t", type).param("s", statut).param("m", motifsJson).param("r", dateReception)
                    .param("fi", ficheJson).param("maj", maintenant).param("id", existant.get()).update();
            return existant.get();
        }
        var cle = new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO documents (fichier, type, statut, motifs, date_reception, fiche, cree_le, mis_a_jour_le,
                  provenance, courriel_id)
                VALUES (:f, :t, :s, :m, :r, :fi, :maj, :maj, :p, :c)""")
                .param("p", provenance).param("c", courrielId).param("f", fichier).param("t", type).param("s", statut).param("m", motifsJson)
                .param("r", dateReception).param("fi", ficheJson).param("maj", maintenant)
                .update(cle, "id");
        return cle.getKey().longValue();
    }

    private String ecrire(Object valeur) {
        try {
            return json.writeValueAsString(valeur);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Factures encore dans le dossier et pas encore lues (étape 3). */
    public List<Document> facturesNonLues() {
        return jdbc.sql("""
                SELECT * FROM documents WHERE type = 'facture' AND retire_le IS NULL AND numero IS NULL
                  AND montant_ttc IS NULL AND (fiche IS NULL OR fiche NOT LIKE '%"lecture"%') ORDER BY id""")
                .query(this::document).list();
    }

    /** Enregistre la lecture d'une facture : champs, statut, motifs et fiche complète. */
    public void enregistrerFacture(long id, ch.hotel.tri.facture.LectureFacture l, String statut,
                                   List<String> motifs, String ficheJson) {
        var e = l.extraction();
        var q = l.qr();
        jdbc.sql("""
                UPDATE documents SET fournisseur = :fo, date_document = :d, numero = :n, montant_ht = :ht,
                  montant_tva = :tva, montant_ttc = :ttc, iban = :iban, montant_qr = :mq, reference = :ref,
                  statut = :s, motifs = :m, fiche = :fi, mis_a_jour_le = :maj,
                  verifie_le = NULL, verifie_commentaire = NULL WHERE id = :id""")
                .param("fo", e == null ? null : e.fournisseur())
                .param("d", e == null ? null : dateSuisse(e.date()))
                .param("n", e == null ? null : e.numero())
                .param("ht", e == null ? null : e.montantHt())
                .param("tva", e == null ? null : e.montantTva())
                .param("ttc", e == null ? null : e.montantTtc())
                .param("iban", q == null ? null : q.iban())
                .param("mq", q == null ? null : q.montant())
                .param("ref", q == null ? null : q.reference())
                .param("s", statut).param("m", ecrire(motifs)).param("fi", ficheJson)
                .param("maj", LocalDateTime.now()).param("id", id).update();
    }

    /** Offres encore dans le dossier et pas encore lues (étape 4). */
    public List<Document> offresNonLues() {
        return jdbc.sql("""
                SELECT * FROM documents WHERE type = 'offre' AND retire_le IS NULL AND montant_ht IS NULL
                  AND validite IS NULL AND (fiche IS NULL OR fiche NOT LIKE '%"lecture"%') ORDER BY id""")
                .query(this::document).list();
    }

    /** Enregistre la lecture d'une offre et remplace ses lignes. */
    public void enregistrerOffre(long id, ch.hotel.tri.offre.LectureOffre l, String statut,
                                 List<String> motifs, String ficheJson) {
        var e = l.extraction();
        jdbc.sql("""
                UPDATE documents SET fournisseur = :fo, date_document = :d, validite = :v, montant_ht = :ht,
                  statut = :s, motifs = :m, fiche = :fi, mis_a_jour_le = :maj,
                  verifie_le = NULL, verifie_commentaire = NULL WHERE id = :id""")
                .param("fo", e == null ? null : e.fournisseur())
                .param("d", e == null ? null : dateSuisse(e.date()))
                .param("v", e == null ? null : dateSuisse(e.validite()))
                .param("ht", e == null ? null : e.totalHt())
                .param("s", statut).param("m", ecrire(motifs)).param("fi", ficheJson)
                .param("maj", LocalDateTime.now()).param("id", id).update();
        jdbc.sql("DELETE FROM lignes_offre WHERE document_id = :id").param("id", id).update();
        if (e != null) {
            int pos = 1;
            for (var li : e.lignes()) {
                jdbc.sql("""
                        INSERT INTO lignes_offre (document_id, position, designation, quantite, prix)
                        VALUES (:id, :p, :des, :q, :prix)""")
                        .param("id", id).param("p", pos++)
                        .param("des", li.designation() == null ? "" : li.designation())
                        .param("q", li.quantite()).param("prix", li.prix()).update();
            }
        }
    }

    /** JJ.MM.AAAA → date, ou null si illisible. */
    public static java.time.LocalDate dateSuisse(String v) {
        if (v == null) {
            return null;
        }
        try {
            return java.time.LocalDate.parse(v, java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy"));
        } catch (java.time.format.DateTimeParseException ex) {
            return null;
        }
    }

    public Optional<Long> idParFichier(String fichier) {
        return jdbc.sql("SELECT id FROM documents WHERE fichier = :f").param("f", fichier).query(Long.class).optional();
    }

    /** Note qu'un document a été ouvert (la première fois seulement). */
    public void marquerOuvert(long id) {
        jdbc.sql("UPDATE documents SET ouvert_le = :t WHERE id = :id AND ouvert_le IS NULL")
                .param("t", LocalDateTime.now()).param("id", id).update();
    }

    /** Une ligne du journal d'un document. */
    public record Evenement(long id, long documentId, LocalDateTime le, String evenement, String par, String detail,
                            String fichier) {
        public String nom() {
            int i = fichier == null ? -1 : fichier.lastIndexOf('/');
            return fichier == null ? "document " + documentId : fichier.substring(i + 1);
        }
    }

    /** Note un événement dans le journal du document (jamais effacé). */
    public void noter(long documentId, String evenement, String par, String detail) {
        jdbc.sql("INSERT INTO journal (document_id, le, evenement, par, detail) VALUES (:d, :le, :e, :p, :x)")
                .param("d", documentId).param("le", LocalDateTime.now()).param("e", evenement).param("p", par)
                .param("x", detail == null ? null : detail.length() > 1000 ? detail.substring(0, 1000) : detail)
                .update();
    }

    /** Journal d'un document, du plus ancien au plus récent. */
    public List<Evenement> journal(long documentId) {
        return jdbc.sql("""
                SELECT j.*, d.fichier FROM journal j LEFT JOIN documents d ON d.id = j.document_id
                WHERE j.document_id = :d ORDER BY j.le, j.id""").param("d", documentId).query(this::evenement).list();
    }

    /** Derniers événements de tous les documents (page Historique). */
    public List<Evenement> journalRecent(int nombre) {
        return jdbc.sql("""
                SELECT j.*, d.fichier FROM journal j LEFT JOIN documents d ON d.id = j.document_id
                ORDER BY j.le DESC, j.id DESC LIMIT :n""").param("n", nombre).query(this::evenement).list();
    }

    private Evenement evenement(ResultSet rs, int n) throws SQLException {
        return new Evenement(rs.getLong("id"), rs.getLong("document_id"), horodatage(rs, "le"), rs.getString("evenement"),
                rs.getString("par"), rs.getString("detail"), rs.getString("fichier"));
    }

    /** Montant TTC des factures à vérifier (QR si le TTC manque). */
    public BigDecimal montantAVerifier() {
        return jdbc.sql("""
                SELECT COALESCE(SUM(COALESCE(montant_ttc, montant_qr)), 0) FROM documents
                WHERE retire_le IS NULL AND type = 'facture' AND statut = 'à vérifier'""").query(BigDecimal.class).single();
    }

    /** Offres encore valables qui expirent dans les n jours. */
    public List<Document> offresQuiExpirent(int jours) {
        return jdbc.sql("""
                SELECT * FROM documents WHERE retire_le IS NULL AND type = 'offre'
                  AND validite >= :auj AND validite <= :fin ORDER BY validite""")
                .param("auj", java.time.LocalDate.now()).param("fin", java.time.LocalDate.now().plusDays(jours))
                .query(this::document).list();
    }

    /** Vérifié à la main : le statut repasse à « ok », les motifs du contrôle restent visibles. */
    public boolean marquerVerifie(long id, String commentaire) {
        return jdbc.sql("""
                UPDATE documents SET statut = 'ok', verifie_le = :t, verifie_commentaire = :c, mis_a_jour_le = :t
                WHERE id = :id AND statut = 'à vérifier' AND retire_le IS NULL""")
                .param("t", LocalDateTime.now()).param("c", commentaire == null || commentaire.isBlank() ? null : commentaire.strip())
                .param("id", id).update() == 1;
    }

    /** Document « à trier à la main » classé par l'utilisateur : nouveau type et nouveau fichier. */
    public void reclasser(long id, String type, String fichier, String statut, List<String> motifs) {
        jdbc.sql("""
                UPDATE documents SET type = :t, fichier = :f, statut = :s, motifs = :m, mis_a_jour_le = :maj WHERE id = :id""")
                .param("t", type).param("f", fichier).param("s", statut).param("m", ecrire(motifs))
                .param("maj", LocalDateTime.now()).param("id", id).update();
    }

    /** Marque comme lus tous les documents pas encore ouverts (d'un type, ou tous si type null). */
    public int marquerTousOuverts(String type) {
        var requete = jdbc.sql("UPDATE documents SET ouvert_le = :t WHERE ouvert_le IS NULL AND retire_le IS NULL"
                        + (type == null ? "" : " AND type = :type"))
                .param("t", LocalDateTime.now());
        return (type == null ? requete : requete.param("type", type)).update();
    }

    /** Nombre de documents pas encore ouverts, par type (documents encore dans le dossier). */
    public Map<String, Long> nonOuverts() {
        Map<String, Long> n = new LinkedHashMap<>();
        for (String t : List.of(Document.FACTURE, Document.OFFRE, Document.COURRIER, Document.A_TRIER)) {
            n.put(t, 0L);
        }
        jdbc.sql("SELECT type, COUNT(*) AS n FROM documents WHERE retire_le IS NULL AND ouvert_le IS NULL GROUP BY type")
                .query((rs, i) -> Map.entry(rs.getString("type"), rs.getLong("n"))).list()
                .forEach(e -> n.put(e.getKey(), e.getValue()));
        return n;
    }

    /** L'e-mail d'où vient un document (expéditeur, sujet, date de relève). */
    public Optional<Map<String, Object>> courriel(Long id) {
        if (id == null) {
            return Optional.empty();
        }
        return jdbc.sql("SELECT id, expediteur, sujet, envoye_le, releve_le, pieces_jointes FROM courriels WHERE id = :id")
                .param("id", id).query().listOfRows().stream().findFirst();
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
                horodatage(rs, "cree_le"), horodatage(rs, "mis_a_jour_le"), horodatage(rs, "retire_le"),
                rs.getString("provenance"), (Long) rs.getObject("courriel_id", Long.class),
                horodatage(rs, "ouvert_le"), horodatage(rs, "verifie_le"), rs.getString("verifie_commentaire"));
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
