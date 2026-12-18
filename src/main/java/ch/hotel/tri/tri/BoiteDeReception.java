package ch.hotel.tri.tri;

import ch.hotel.tri.courriel.Messagerie;
import ch.hotel.tri.courriel.Messagerie.Courriel;
import ch.hotel.tri.courriel.Messagerie.PieceJointe;
import ch.hotel.tri.document.Document;
import ch.hotel.tri.document.DocumentRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * La boîte de réception : relever les e-mails de la boîte générique (les PDF joints sont déposés
 * dans documents/), puis trier les PDF, les ranger et les enregistrer.
 */
@Service
public class BoiteDeReception {

    /** Bilan d'une relève : nombre d'e-mails, nombre de PDF, ou erreur. */
    public record Releve(int courriels, int pdfs, String erreur) {}

    private final Classeur classeur;
    private final Trieur trieur;
    private final DocumentRepository documents;
    private final Messagerie messagerie;
    private final JdbcClient jdbc;

    private final ch.hotel.tri.suivi.Suivi suivi;

    public BoiteDeReception(Classeur classeur, Trieur trieur, DocumentRepository documents,
                            Messagerie messagerie, JdbcClient jdbc, ch.hotel.tri.suivi.Suivi suivi) {
        this.suivi = suivi;
        this.classeur = classeur;
        this.trieur = trieur;
        this.documents = documents;
        this.messagerie = messagerie;
        this.jdbc = jdbc;
    }

    /** Relève les e-mails non lus ; une erreur de connexion est rapportée, sans bloquer le tri. */
    public synchronized Releve relever() {
        int[] pdfs = {0};
        try {
            int n = messagerie.relever(c -> pdfs[0] += enregistrer(c));
            return new Releve(n, pdfs[0], null);
        } catch (Exception e) {
            return new Releve(0, pdfs[0], "boîte mail injoignable : " + e.getMessage());
        }
    }

    private int enregistrer(Courriel c) throws IOException {
        var cle = new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO courriels (message_id, expediteur, sujet, envoye_le, releve_le, pieces_jointes)
                VALUES (:id, :de, :sujet, :envoye, :releve, '')""")
                .param("id", c.messageId()).param("de", tronquer(c.expediteur(), 255))
                .param("sujet", tronquer(c.sujet(), 500))
                .param("envoye", c.envoyeLe() == null ? null : new Timestamp(c.envoyeLe().getTime()))
                .param("releve", LocalDateTime.now())
                .update(cle, "id");
        long courrielId = cle.getKey().longValue();
        List<String> noms = new ArrayList<>();
        for (PieceJointe pj : c.pdfs()) {
            if (!Classeur.estUnPdf(pj.contenu())) {
                noms.add(pj.nom() + " (ignoré : pas un PDF)");
                continue;
            }
            noms.add(classeur.deposer(pj.nom(), pj.contenu(), new Provenance(Provenance.EMAIL, courrielId))
                    .getFileName().toString());
        }
        jdbc.sql("UPDATE courriels SET pieces_jointes = :pj WHERE id = :id")
                .param("pj", tronquer(String.join(", ", noms), 2000)).param("id", courrielId).update();
        return noms.size();
    }

    private static String tronquer(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }

    /** Les derniers e-mails relevés, pour la page. */
    public List<Map<String, Object>> derniersCourriels(int n) {
        return jdbc.sql("SELECT expediteur, sujet, releve_le, pieces_jointes FROM courriels ORDER BY id DESC LIMIT " + n)
                .query().listOfRows();
    }

    public synchronized List<ResultatTri> trierTout() throws IOException {
        List<ResultatTri> resultats = new ArrayList<>();
        for (Path pdf : classeur.enAttente()) {
            resultats.add(trier(pdf));
        }
        return resultats;
    }

    /** Trie un seul PDF en attente (utilisé par n8n, document par document). Vide s'il n'est plus là. */
    public synchronized java.util.Optional<Trie> trierUn(String nom) throws IOException {
        for (Path pdf : classeur.enAttente()) {
            if (pdf.getFileName().toString().equals(nom)) {
                ResultatTri r = trier(pdf);
                long id = documents.idParFichier(r.rangeDans()).orElse(-1L);
                return java.util.Optional.of(new Trie(id, r));
            }
        }
        return java.util.Optional.empty();
    }

    /** Un PDF trié et l'id du document créé en base. */
    public record Trie(long documentId, ResultatTri tri) {}

    private ResultatTri trier(Path pdf) throws IOException {
        return suivi.suivre(pdf.getFileName().toString(), "tri par Claude", () -> trierSansSuivi(pdf),
                r -> r.categorie() + (r.confiance() == null ? "" : " (" + Math.round(r.confiance() * 100) + " %)")
                        + (r.rangeDans() == null || !r.rangeDans().contains("/") ? ""
                        : " → dossier " + r.rangeDans().substring(0, r.rangeDans().lastIndexOf('/'))));
    }

    private ResultatTri trierSansSuivi(Path pdf) throws IOException {
        ResultatTri r = trieur.trier(pdf.getFileName().toString(), Files.readAllBytes(pdf));
        r = classeur.ranger(r, pdf);
        Provenance p = r.provenance();
        long id = documents.enregistrerTri(r.rangeDans(), r.categorie(), statut(r), motifs(r),
                LocalDate.now(), Map.of("tri", r), p.origine(), p.courrielId());
        documents.noter(id, "reçu", "système", "provenance : " + (p.origine() == null ? "inconnue" : p.origine()));
        documents.noter(id, "trié", "Claude", r.categorie()
                + (r.confiance() == null ? "" : ", confiance " + Math.round(r.confiance() * 100) + " %")
                + (Document.A_TRIER.equals(r.categorie()) && r.motif() != null ? " : " + r.motif() : ""));
        return r;
    }

    /** Statut provisoire : les factures et les offres seront lues aux étapes 3 et 4. */
    static String statut(ResultatTri r) {
        return Document.COURRIER.equals(r.categorie()) ? Document.OK : Document.A_VERIFIER;
    }

    static List<String> motifs(ResultatTri r) {
        return switch (r.categorie()) {
            case Document.FACTURE -> List.of("facture pas encore lue : montants et QR-facture pas encore contrôlés");
            case Document.OFFRE -> List.of("offre pas encore lue : lignes et validité pas encore contrôlées");
            case Document.COURRIER -> List.of();
            default -> List.of("à classer à la main : " + r.motif()
                    + (r.raison() == null || r.raison().isBlank() ? "" : " (Claude : « " + r.raison().strip() + " »)"));
        };
    }
}
