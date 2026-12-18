package ch.hotel.tri.agents;

import ch.hotel.tri.claude.Claude;
import ch.hotel.tri.claude.ClaudeException;
import ch.hotel.tri.claude.OutilAgent;
import ch.hotel.tri.claude.ResultatAgent;
import ch.hotel.tri.document.Document;
import ch.hotel.tri.document.DocumentRepository;
import ch.hotel.tri.facture.ControleFacture;
import ch.hotel.tri.facture.LectureFacture;
import ch.hotel.tri.facture.QrFacture;
import ch.hotel.tri.mcp.OutilsDocuments;
import ch.hotel.tri.offre.ControleOffre;
import ch.hotel.tri.offre.LectureOffre;
import ch.hotel.tri.tri.Classeur;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Agent « À vérifier » : pour un document signalé, Claude consulte lui-même le PDF, la fiche, les documents
 * déjà vérifiés du même fournisseur et les règles (outils en lecture seule), puis propose une correction.
 * Rien n'est modifié tant que l'utilisateur n'a pas cliqué « Appliquer ».
 */
@Service
public class AgentVerification {

    public static final String NOM = "verification";
    public static final String PROPOSEE = "proposée";
    public static final String APPLIQUEE = "appliquée";
    public static final String REFUSEE = "refusée";
    static final int TOURS_MAX = 8;

    /** Champs que l'agent peut proposer de corriger, avec leur colonne en base. */
    static final Map<String, String> CHAMPS = new LinkedHashMap<>();
    static {
        CHAMPS.put("fournisseur", "fournisseur");
        CHAMPS.put("date", "date_document");
        CHAMPS.put("numero", "numero");
        CHAMPS.put("montant_ht", "montant_ht");
        CHAMPS.put("montant_tva", "montant_tva");
        CHAMPS.put("montant_ttc", "montant_ttc");
        CHAMPS.put("montant_qr", "montant_qr");
        CHAMPS.put("iban", "iban");
        CHAMPS.put("reference", "reference");
        CHAMPS.put("validite", "validite");
    }
    static final List<String> ACTIONS = List.of("corriger", "valider_tel_quel", "contacter_fournisseur", "examiner_a_la_main");

    public record Correction(String champ, String valeur, String justification) {}

    public record Proposition(long id, long documentId, LocalDateTime creeLe, String diagnostic,
                              List<Correction> corrections, String action, double confiance, List<String> etapes,
                              String statut, LocalDateTime decideLe, long jetonsEntree, long jetonsSortie) {
        public String actionLisible() {
            return switch (action) {
                case "corriger" -> "appliquer les corrections";
                case "valider_tel_quel" -> "valider tel quel";
                case "contacter_fournisseur" -> "contacter le fournisseur";
                default -> "examiner à la main";
            };
        }
    }

    private final Claude claude;
    private final OutilsDocuments outils;
    private final DocumentRepository documents;
    private final Classeur classeur;
    private final JdbcClient jdbc;
    private final ObjectMapper json = new ObjectMapper();

    public AgentVerification(Claude claude, OutilsDocuments outils, DocumentRepository documents,
                             Classeur classeur, JdbcClient jdbc) {
        this.claude = claude;
        this.outils = outils;
        this.documents = documents;
        this.classeur = classeur;
        this.jdbc = jdbc;
    }

    public boolean disponible() {
        return claude.configure();
    }

    /** Lance l'agent sur un document « à vérifier » et enregistre sa proposition (rien n'est appliqué). */
    public Proposition proposer(long documentId) {
        Document d = documents.parId(documentId).orElseThrow(() -> new IllegalArgumentException("document introuvable"));
        if (!Document.A_VERIFIER.equals(d.statut())) {
            throw new IllegalStateException("ce document n'est pas « à vérifier »");
        }
        byte[] pdf = lirePdf(d).orElse(null);
        String consigne = """
                Tu es l'agent « À vérifier » de l'hôtel. Le document n° %d (%s, fichier %s) a été signalé « à vérifier »
                par les contrôles automatiques, pour ces raisons : %s.
                %s
                Utilise les outils pour comprendre le problème : lis la fiche du document, compare avec les documents
                déjà vérifiés (statut ok) du même fournisseur, et tiens compte des règles actives.
                Ne propose une correction que si tu peux la justifier par le PDF ou par l'historique du fournisseur ;
                n'invente jamais un montant. Si une information manque vraiment, conseille de contacter le fournisseur.
                Termine en appelant l'outil proposer_correction. Écris en français, simplement.
                Formats : dates en JJ.MM.AAAA, montants en CHF avec un point décimal (ex. 1234.50).
                """.formatted(d.id(), d.type(), d.fichier(), String.join(" ; ", d.motifs()),
                pdf == null ? "Le PDF n'est pas disponible." : "Le PDF du document est joint.");
        ResultatAgent r = claude.agent(consigne, pdf, outilsLecture(), outilFinal(), "medium", TOURS_MAX);
        Map<String, Object> p = lire(r.reponse());
        String diagnostic = texte(p.get("diagnostic"));
        String action = ACTIONS.contains(texte(p.get("action"))) ? texte(p.get("action")) : "examiner_a_la_main";
        double confiance = p.get("confiance") instanceof Number n ? Math.max(0, Math.min(1, n.doubleValue())) : 0;
        List<Correction> corrections = new ArrayList<>();
        if (p.get("corrections") instanceof List<?> liste) {
            for (Object o : liste) {
                if (o instanceof Map<?, ?> c && CHAMPS.containsKey(texte(c.get("champ")))) {
                    corrections.add(new Correction(texte(c.get("champ")), texte(c.get("valeur")), texte(c.get("justification"))));
                }
            }
        }
        LocalDateTime maintenant = LocalDateTime.now();
        jdbc.sql("""
                INSERT INTO propositions_agent (document_id, agent, cree_le, diagnostic, corrections, action_conseillee,
                  confiance, etapes, statut, jetons_entree, jetons_sortie)
                VALUES (:d, :a, :c, :diag, :corr, :act, :conf, :et, :s, :je, :js)""")
                .param("d", documentId).param("a", NOM).param("c", maintenant).param("diag", tronquer(diagnostic, 2000))
                .param("corr", ecrire(corrections)).param("act", action).param("conf", confiance)
                .param("et", ecrire(r.etapes())).param("s", PROPOSEE)
                .param("je", r.jetonsEntree()).param("js", r.jetonsSortie()).update();
        documents.noter(documentId, "proposition de l'agent", "agent", tronquer(diagnostic, 900));
        return propositions(documentId).get(0);
    }

    public List<Proposition> propositions(long documentId) {
        return jdbc.sql("SELECT * FROM propositions_agent WHERE document_id = :d AND agent = :a ORDER BY id DESC")
                .param("d", documentId).param("a", NOM)
                .query((rs, n) -> new Proposition(rs.getLong("id"), rs.getLong("document_id"),
                        rs.getTimestamp("cree_le").toLocalDateTime(), rs.getString("diagnostic"),
                        lireListe(rs.getString("corrections"), new TypeReference<List<Correction>>() {}),
                        rs.getString("action_conseillee"), rs.getDouble("confiance"),
                        lireListe(rs.getString("etapes"), new TypeReference<List<String>>() {}),
                        rs.getString("statut"),
                        rs.getTimestamp("decide_le") == null ? null : rs.getTimestamp("decide_le").toLocalDateTime(),
                        rs.getLong("jetons_entree"), rs.getLong("jetons_sortie")))
                .list();
    }

    Optional<Proposition> proposition(long id) {
        Long doc = jdbc.sql("SELECT document_id FROM propositions_agent WHERE id = :id").param("id", id)
                .query(Long.class).optional().orElse(null);
        return doc == null ? Optional.empty() : propositions(doc).stream().filter(p -> p.id() == id).findFirst();
    }

    /** Applique les corrections proposées, puis refait les contrôles. Renvoie le nouveau statut du document. */
    @Transactional
    public String appliquer(long propositionId) {
        Proposition p = proposition(propositionId).orElseThrow(() -> new IllegalArgumentException("proposition introuvable"));
        if (!PROPOSEE.equals(p.statut())) {
            throw new IllegalStateException("proposition déjà " + p.statut());
        }
        List<String> faits = new ArrayList<>();
        for (Correction c : p.corrections()) {
            String colonne = CHAMPS.get(c.champ());
            Object valeur = valeur(c.champ(), c.valeur());
            jdbc.sql("UPDATE documents SET " + colonne + " = :v WHERE id = :id")
                    .param("v", valeur).param("id", p.documentId()).update();
            faits.add(c.champ() + " = " + c.valeur());
        }
        String statut = recontroler(p.documentId());
        decider(propositionId, APPLIQUEE);
        documents.noter(p.documentId(), "correction de l'agent appliquée", "vous",
                (faits.isEmpty() ? "aucune valeur changée" : String.join(", ", faits)) + " ; statut : " + statut);
        return statut;
    }

    public void refuser(long propositionId) {
        Proposition p = proposition(propositionId).orElseThrow(() -> new IllegalArgumentException("proposition introuvable"));
        if (!PROPOSEE.equals(p.statut())) {
            throw new IllegalStateException("proposition déjà " + p.statut());
        }
        decider(propositionId, REFUSEE);
        documents.noter(p.documentId(), "proposition de l'agent refusée", "vous", null);
    }

    private void decider(long id, String statut) {
        jdbc.sql("UPDATE propositions_agent SET statut = :s, decide_le = :d WHERE id = :id")
                .param("s", statut).param("d", LocalDateTime.now()).param("id", id).update();
    }

    /** Refait les contrôles sans IA sur les valeurs en base, et met à jour statut et motifs. */
    String recontroler(long documentId) {
        Document d = documents.parId(documentId).orElseThrow();
        List<String> motifs;
        if (Document.FACTURE.equals(d.type())) {
            String date = d.dateDocument() == null ? null : d.dateDocument().format(DateTimeFormatter.ofPattern("dd.MM.yyyy"));
            QrFacture qr = d.iban() == null && d.reference() == null && d.montantQr() == null ? null
                    : new QrFacture(d.iban(), d.montantQr(), d.reference());
            motifs = ControleFacture.motifs(new LectureFacture(qr, new LectureFacture.Extraction(d.fournisseur(), date,
                    d.numero(), d.montantHt(), d.montantTva(), d.montantTtc()), List.of()));
        } else if (Document.OFFRE.equals(d.type())) {
            DateTimeFormatter f = DateTimeFormatter.ofPattern("dd.MM.yyyy");
            var lignes = documents.lignes(documentId).stream()
                    .map(l -> new LectureOffre.Ligne(l.designation(), l.quantite(), l.prix())).toList();
            motifs = ControleOffre.motifs(new LectureOffre(new LectureOffre.Extraction(d.fournisseur(),
                    d.dateDocument() == null ? null : d.dateDocument().format(f),
                    d.validite() == null ? null : d.validite().format(f), d.montantHt(), lignes), List.of(), null),
                    LocalDate.now());
        } else {
            return d.statut();
        }
        String statut = motifs.isEmpty() ? Document.OK : Document.A_VERIFIER;
        jdbc.sql("UPDATE documents SET statut = :s, motifs = :m, mis_a_jour_le = :maj WHERE id = :id")
                .param("s", statut).param("m", ecrire(motifs)).param("maj", LocalDateTime.now())
                .param("id", documentId).update();
        return statut;
    }

    private List<OutilAgent> outilsLecture() {
        return List.of(
                new OutilAgent("lire_document", "Fiche complète d'un document : champs, raisons d'alerte, lignes d'offre, historique.",
                        Map.of("id", Map.of("type", "integer", "description", "numéro du document")), List.of("id"),
                        a -> ecrire(outils.lireDocument(entier(a.get("id"))))),
                new OutilAgent("rechercher_documents", """
                        Cherche des documents (lecture seule). Utile pour voir les factures déjà vérifiées (statut ok)
                        d'un fournisseur : montants habituels, IBAN, référence, numérotation.""",
                        Map.of("texte", Map.of("type", "string"), "type", Map.of("type", "string", "description", "facture, offre, courrier"),
                                "statut", Map.of("type", "string", "description", "ok ou a_verifier"),
                                "fournisseur", Map.of("type", "string"), "limite", Map.of("type", "integer")), List.of(),
                        a -> ecrire(outils.rechercherDocuments(texte(a.get("texte")), texte(a.get("type")), texte(a.get("statut")),
                                texte(a.get("fournisseur")), null, null, a.get("limite") == null ? 20 : entier(a.get("limite"))))),
                new OutilAgent("regles_actives", "Règles données par l'utilisateur (à respecter).", Map.of(), List.of(),
                        a -> ecrire(outils.reglesActives())));
    }

    private static OutilAgent outilFinal() {
        Map<String, Object> correction = Map.of("type", "object", "properties", Map.of(
                        "champ", Map.of("type", "string", "enum", List.copyOf(CHAMPS.keySet())),
                        "valeur", Map.of("type", "string", "description", "nouvelle valeur (date JJ.MM.AAAA, montant 1234.50)"),
                        "justification", Map.of("type", "string")),
                "required", List.of("champ", "valeur", "justification"));
        return new OutilAgent("proposer_correction", "Donne ta conclusion finale. À appeler une seule fois, à la fin.",
                Map.of("diagnostic", Map.of("type", "string", "description", "ce qui ne va pas, en 1 à 3 phrases"),
                        "corrections", Map.of("type", "array", "items", correction),
                        "action", Map.of("type", "string", "enum", ACTIONS),
                        "confiance", Map.of("type", "number", "description", "entre 0 et 1")),
                List.of("diagnostic", "corrections", "action", "confiance"), a -> "");
    }

    /** Convertit la valeur texte proposée dans le type de la colonne (date suisse, montant). */
    static Object valeur(String champ, String v) {
        String s = v == null ? "" : v.strip();
        if (s.isEmpty()) {
            return null;
        }
        if (champ.equals("date") || champ.equals("validite")) {
            LocalDate date = DocumentRepository.dateSuisse(s);
            if (date == null) {
                throw new IllegalArgumentException("date illisible : " + s);
            }
            return date;
        }
        if (champ.startsWith("montant")) {
            return new BigDecimal(s.replace("'", "").replace(" ", "").replace(",", "."));
        }
        return s;
    }

    private Optional<byte[]> lirePdf(Document d) {
        try {
            var racine = classeur.racine().normalize();
            var f = racine.resolve(d.fichier()).normalize();
            return f.startsWith(racine) && Files.isRegularFile(f) ? Optional.of(Files.readAllBytes(f)) : Optional.empty();
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    private Map<String, Object> lire(String s) {
        try {
            return json.readValue(s, new TypeReference<Map<String, Object>>() {});
        } catch (IOException e) {
            throw new ClaudeException("réponse de l'agent illisible");
        }
    }

    private <T> List<T> lireListe(String s, TypeReference<List<T>> type) {
        try {
            if (s == null) {
                return List.of();
            }
            String t = s.strip();
            if (t.startsWith("\"")) {   // H2 range le JSON comme une chaîne JSON
                t = json.readValue(t, String.class);
            }
            return json.readValue(t, type);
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

    private static int entier(Object o) {
        return o instanceof Number n ? n.intValue() : Integer.parseInt(o.toString().strip());
    }

    private static String tronquer(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
