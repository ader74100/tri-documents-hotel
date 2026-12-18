package ch.hotel.tri.agents;

import ch.hotel.tri.claude.Claude;
import ch.hotel.tri.claude.ClaudeException;
import ch.hotel.tri.claude.OutilAgent;
import ch.hotel.tri.claude.ResultatAgent;
import ch.hotel.tri.courriel.Messagerie;
import ch.hotel.tri.document.Document;
import ch.hotel.tri.document.DocumentRepository;
import ch.hotel.tri.mcp.OutilsDocuments;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Agent courriel : prépare un e-mail au fournisseur quand une information manque ou ne colle pas
 * (QR sans montant, montants différents…). Le brouillon est enregistré ; il n'est envoyé que lorsque
 * l'utilisateur l'a relu, éventuellement modifié, et a cliqué « Envoyer ».
 */
@Service
public class AgentCourriel {

    public static final String NOM = "courriel";
    public static final String BROUILLON = "brouillon";
    public static final String ENVOYE = "envoyé";
    public static final String ABANDONNE = "abandonné";
    static final int TOURS_MAX = 6;

    public record Brouillon(long id, long documentId, LocalDateTime creeLe, String destinataire, String objet,
                            String corps, List<String> etapes, String statut, LocalDateTime envoyeLe,
                            long jetonsEntree, long jetonsSortie) {}

    private final Claude claude;
    private final OutilsDocuments outils;
    private final DocumentRepository documents;
    private final Messagerie messagerie;
    private final JdbcClient jdbc;
    private final ObjectMapper json = new ObjectMapper();

    public AgentCourriel(Claude claude, OutilsDocuments outils, DocumentRepository documents,
                         Messagerie messagerie, JdbcClient jdbc) {
        this.claude = claude;
        this.outils = outils;
        this.documents = documents;
        this.messagerie = messagerie;
        this.jdbc = jdbc;
    }

    /** Adresse de l'expéditeur de l'e-mail d'origine du document, si le document est arrivé par e-mail. */
    Optional<String> adresseConnue(Document d) {
        return documents.courriel(d.courrielId())
                .map(c -> (String) c.get("expediteur"))
                .flatMap(AgentCourriel::adresseValide);
    }

    static Optional<String> adresseValide(String texte) {
        if (texte == null || texte.isBlank()) {
            return Optional.empty();
        }
        try {
            InternetAddress[] a = InternetAddress.parse(texte.strip(), true);
            return a.length == 1 ? Optional.of(a[0].getAddress()) : Optional.empty();
        } catch (jakarta.mail.internet.AddressException e) {
            return Optional.empty();
        }
    }

    /** Fait rédiger un brouillon par l'agent (rien n'est envoyé). */
    public Brouillon rediger(long documentId) {
        Document d = documents.parId(documentId).orElseThrow(() -> new IllegalArgumentException("document introuvable"));
        String adresse = adresseConnue(d).orElse(null);
        String consigne = """
                Tu es l'agent courriel de l'hôtel BF IA Les Creas. Rédige un e-mail au fournisseur du document n° %d
                (%s, fichier %s), signalé pour ces raisons : %s.
                Utilise les outils pour lire la fiche du document et, si utile, ses autres documents ou la dernière
                proposition de l'agent « À vérifier ». Demande poliment l'information qui manque ou la correction
                nécessaire, en citant le numéro, la date et le montant du document. Ne promets aucun paiement,
                n'invente aucun chiffre et ne donne aucune coordonnée bancaire de l'hôtel.
                Langue : celle du document (français par défaut ; allemand si la facture est en allemand).
                Signe « Comptabilité – BF IA Les Creas ». Termine en appelant l'outil rediger_courriel.
                """.formatted(d.id(), d.type(), d.fichier(), String.join(" ; ", d.motifs()));
        ResultatAgent r = claude.agent(consigne, null, outilsLecture(), outilFinal(), "low", TOURS_MAX);
        Map<String, Object> p = lire(r.reponse());
        String objet = tronquer(texte(p.get("objet")), 500);
        String corps = tronquer(texte(p.get("corps")), 8000);
        if (objet == null || corps == null) {
            throw new ClaudeException("l'agent n'a pas rédigé d'e-mail complet");
        }
        jdbc.sql("""
                INSERT INTO propositions_agent (document_id, agent, cree_le, diagnostic, etapes, statut,
                  jetons_entree, jetons_sortie, destinataire, objet, corps)
                VALUES (:d, :a, :c, :diag, :et, :s, :je, :js, :dest, :o, :corps)""")
                .param("d", documentId).param("a", NOM).param("c", LocalDateTime.now())
                .param("diag", "brouillon d'e-mail au fournisseur").param("et", ecrire(r.etapes())).param("s", BROUILLON)
                .param("je", r.jetonsEntree()).param("js", r.jetonsSortie())
                // seule une adresse déjà connue (l'expéditeur de l'e-mail d'origine) est pré-remplie
                .param("dest", adresse).param("o", objet).param("corps", corps).update();
        documents.noter(documentId, "brouillon d'e-mail préparé", "agent", objet);
        return brouillons(documentId).get(0);
    }

    public List<Brouillon> brouillons(long documentId) {
        return jdbc.sql("SELECT * FROM propositions_agent WHERE document_id = :d AND agent = :a ORDER BY id DESC")
                .param("d", documentId).param("a", NOM)
                .query((rs, n) -> new Brouillon(rs.getLong("id"), rs.getLong("document_id"),
                        rs.getTimestamp("cree_le").toLocalDateTime(), rs.getString("destinataire"), rs.getString("objet"),
                        rs.getString("corps"), lireListe(rs.getString("etapes")), rs.getString("statut"),
                        rs.getTimestamp("envoye_le") == null ? null : rs.getTimestamp("envoye_le").toLocalDateTime(),
                        rs.getLong("jetons_entree"), rs.getLong("jetons_sortie")))
                .list();
    }

    private Brouillon brouillon(long id) {
        Long doc = jdbc.sql("SELECT document_id FROM propositions_agent WHERE id = :id AND agent = :a")
                .param("id", id).param("a", NOM).query(Long.class).optional()
                .orElseThrow(() -> new IllegalArgumentException("brouillon introuvable"));
        return brouillons(doc).stream().filter(b -> b.id() == id).findFirst().orElseThrow();
    }

    /** Envoie le brouillon, tel que l'utilisateur l'a relu et éventuellement modifié. */
    public void envoyer(long id, String destinataire, String objet, String corps) throws MessagingException {
        Brouillon b = brouillon(id);
        if (!BROUILLON.equals(b.statut())) {
            throw new IllegalStateException("e-mail déjà " + b.statut());
        }
        String adresse = adresseValide(destinataire).orElseThrow(() -> new IllegalArgumentException("adresse e-mail invalide"));
        if (objet == null || objet.isBlank() || corps == null || corps.isBlank()) {
            throw new IllegalArgumentException("objet et texte obligatoires");
        }
        messagerie.envoyerDepuisHotel(adresse, objet.strip(), corps.strip());
        jdbc.sql("UPDATE propositions_agent SET statut = :s, envoye_le = :e, decide_le = :e, destinataire = :d, objet = :o, corps = :c WHERE id = :id")
                .param("s", ENVOYE).param("e", LocalDateTime.now()).param("d", adresse)
                .param("o", tronquer(objet.strip(), 500)).param("c", tronquer(corps.strip(), 8000)).param("id", id).update();
        documents.noter(b.documentId(), "e-mail envoyé au fournisseur", "vous", adresse + " : " + objet.strip());
    }

    public void abandonner(long id) {
        Brouillon b = brouillon(id);
        if (!BROUILLON.equals(b.statut())) {
            throw new IllegalStateException("e-mail déjà " + b.statut());
        }
        jdbc.sql("UPDATE propositions_agent SET statut = :s, decide_le = :d WHERE id = :id")
                .param("s", ABANDONNE).param("d", LocalDateTime.now()).param("id", id).update();
        documents.noter(b.documentId(), "brouillon d'e-mail abandonné", "vous", null);
    }

    private List<OutilAgent> outilsLecture() {
        return List.of(
                new OutilAgent("lire_document", "Fiche complète d'un document : champs, raisons d'alerte, lignes d'offre, historique.",
                        Map.of("id", Map.of("type", "integer")), List.of("id"),
                        a -> ecrire(outils.lireDocument(((Number) a.get("id")).intValue()))),
                new OutilAgent("rechercher_documents", "Cherche d'autres documents du même fournisseur (lecture seule).",
                        Map.of("fournisseur", Map.of("type", "string"), "statut", Map.of("type", "string")), List.of(),
                        a -> ecrire(outils.rechercherDocuments(null, null, texte(a.get("statut")), texte(a.get("fournisseur")),
                                null, null, 10))),
                new OutilAgent("derniere_proposition", "Dernière proposition de l'agent « À vérifier » pour un document.",
                        Map.of("id", Map.of("type", "integer")), List.of("id"),
                        a -> ecrire(jdbc.sql("""
                                SELECT diagnostic, corrections, action_conseillee FROM propositions_agent
                                WHERE document_id = :d AND agent = 'verification' ORDER BY id DESC LIMIT 1""")
                                .param("d", ((Number) a.get("id")).intValue()).query().listOfRows())));
    }

    private static OutilAgent outilFinal() {
        return new OutilAgent("rediger_courriel", "Donne l'e-mail final. À appeler une seule fois, à la fin.",
                Map.of("objet", Map.of("type", "string"), "corps", Map.of("type", "string", "description", "texte complet, avec salutation et signature")),
                List.of("objet", "corps"), a -> "");
    }

    private Map<String, Object> lire(String s) {
        try {
            return json.readValue(s, new TypeReference<Map<String, Object>>() {});
        } catch (IOException e) {
            throw new ClaudeException("réponse de l'agent illisible");
        }
    }

    private List<String> lireListe(String s) {
        try {
            if (s == null) {
                return List.of();
            }
            String t = s.strip();
            if (t.startsWith("\"")) {
                t = json.readValue(t, String.class);
            }
            return json.readValue(t, new TypeReference<List<String>>() {});
        } catch (IOException e) {
            return List.of();
        }
    }

    private String ecrire(Object o) {
        try {
            return json.findAndRegisterModules().writeValueAsString(o);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String texte(Object o) {
        return o == null ? null : o.toString();
    }

    private static String tronquer(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
