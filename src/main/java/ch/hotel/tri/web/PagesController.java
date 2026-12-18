package ch.hotel.tri.web;

import ch.hotel.tri.document.Document;
import ch.hotel.tri.document.DocumentRepository;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;

/** Les pages du site. Chaque page correspond à une entrée du menu de gauche. */
@Controller
public class PagesController {

    private final DocumentRepository documents;
    private final ch.hotel.tri.tri.Classeur classeur;
    private final String modele;
    private final double seuil;
    private final boolean cleClaude;

    private final ch.hotel.tri.agents.AgentVerification agentVerification;
    private final ch.hotel.tri.agents.AgentCourriel agentCourriel;

    public PagesController(DocumentRepository documents, ch.hotel.tri.tri.Classeur classeur,
                           @Value("${tri.claude.modele}") String modele,
                           @Value("${tri.seuil-confiance}") double seuil,
                           @Value("${ANTHROPIC_API_KEY:}") String cle,
                           ch.hotel.tri.agents.AgentVerification agentVerification,
                           ch.hotel.tri.agents.AgentCourriel agentCourriel) {
        this.agentVerification = agentVerification;
        this.agentCourriel = agentCourriel;
        this.documents = documents;
        this.classeur = classeur;
        this.modele = modele;
        this.seuil = seuil;
        this.cleClaude = cle != null && !cle.isBlank() && !cle.startsWith("sk-ant-...");
    }

    @GetMapping("/")
    public String tableauDeBord(Model m) {
        m.addAttribute("page", "accueil");
        var compteurs = documents.compteurs();
        m.addAttribute("compteurs", compteurs);
        m.addAttribute("nbATrier", compteurs.get(ch.hotel.tri.document.Document.A_TRIER)[0]);
        m.addAttribute("aVerifier", documents.aVerifier());
        m.addAttribute("retires", documents.nombreRetires());
        m.addAttribute("montantAVerifier", documents.montantAVerifier());
        m.addAttribute("aujourdhui", java.time.LocalDate.now().format(
                java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", java.util.Locale.of("fr", "CH"))));
        m.addAttribute("offresQuiExpirent", documents.offresQuiExpirent(7));
        return "tableau-de-bord";
    }

    @GetMapping("/factures")
    public String factures(Model m) {
        return liste(m, "factures", "Factures", Document.FACTURE);
    }

    @GetMapping("/offres")
    public String offres(Model m) {
        return liste(m, "offres", "Offres", Document.OFFRE);
    }

    @GetMapping("/courrier")
    public String courrier(Model m) {
        return liste(m, "courrier", "Courrier", Document.COURRIER);
    }

    @GetMapping("/a-trier")
    public String aTrier(Model m) {
        return liste(m, "a-trier", "À trier à la main", Document.A_TRIER);
    }

    @GetMapping("/a-verifier")
    public String aVerifier(Model m) {
        m.addAttribute("page", "a-verifier");
        m.addAttribute("titre", "À vérifier");
        m.addAttribute("documents", documents.aVerifier());
        m.addAttribute("type", null);
        return "liste";
    }

    @GetMapping("/historique")
    public String historique(Model m) {
        m.addAttribute("page", "historique");
        m.addAttribute("titre", "Historique");
        m.addAttribute("journal", documents.journalRecent(300));
        m.addAttribute("retires", documents.historique().stream().filter(Document::retire).toList());
        return "historique";
    }

    @GetMapping("/documents/{id}")
    public String fiche(@PathVariable long id, Model m) {
        Document d = documents.parId(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "document introuvable"));
        m.addAttribute("page", pagePour(d.type()));
        m.addAttribute("d", d);
        documents.marquerOuvert(id);
        m.addAttribute("courriel", documents.courriel(d.courrielId()).orElse(null));
        m.addAttribute("lignes", Document.OFFRE.equals(d.type()) ? documents.lignes(id) : List.of());
        m.addAttribute("journal", documents.journal(id));
        m.addAttribute("propositions", agentVerification.propositions(id));
        m.addAttribute("agentDisponible", agentVerification.disponible());
        m.addAttribute("brouillons", agentCourriel.brouillons(id));
        return "fiche";
    }

    /** Marque comme lus tous les documents pas encore ouverts (d'un type, ou tous). */
    @org.springframework.web.bind.annotation.PostMapping("/documents/marquer-lus")
    public String marquerLus(@org.springframework.web.bind.annotation.RequestParam(required = false) String type,
                             org.springframework.web.servlet.mvc.support.RedirectAttributes r) {
        String t = type == null || type.isBlank() ? null : type;
        if (t != null && !List.of(Document.FACTURE, Document.OFFRE, Document.COURRIER, Document.A_TRIER).contains(t)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "type inconnu");
        }
        int n = documents.marquerTousOuverts(t);
        r.addFlashAttribute("message", n == 0 ? "Tout était déjà lu." : n + " document(s) marqué(s) comme lu(s).");
        return "redirect:/" + (t == null ? "" : pagePour(t));
    }

    /** Le PDF lui-même, affiché dans le navigateur. */
    @GetMapping("/documents/{id}/pdf")
    public org.springframework.http.ResponseEntity<org.springframework.core.io.Resource> pdf(@PathVariable long id)
            throws java.io.IOException {
        Document d = documents.parId(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "document introuvable"));
        java.nio.file.Path racine = classeur.racine().normalize();
        java.nio.file.Path f = racine.resolve(d.fichier()).normalize();
        if (!f.startsWith(racine) || !java.nio.file.Files.isRegularFile(f)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "PDF introuvable dans le dossier");
        }
        documents.marquerOuvert(id);
        return org.springframework.http.ResponseEntity.ok()
                .contentType(org.springframework.http.MediaType.APPLICATION_PDF)
                .header("Content-Disposition", org.springframework.http.ContentDisposition.inline()
                        .filename(f.getFileName().toString(), java.nio.charset.StandardCharsets.UTF_8).build().toString())
                .body(new org.springframework.core.io.FileSystemResource(f));
    }

    @GetMapping("/methode")
    public String methode(Model m) {
        m.addAttribute("page", "methode");
        return "methode";
    }

    @GetMapping("/brevet")
    public String brevet(Model m) {
        m.addAttribute("page", "brevet");
        return "brevet";
    }

    @GetMapping("/guide")
    public String guide(Model m, @Value("${tri.courriel.adresse}") String courriel) {
        m.addAttribute("page", "guide");
        m.addAttribute("seuil", Math.round(seuil * 100));
        m.addAttribute("courriel", courriel);
        return "guide";
    }

    @GetMapping("/parametres")
    public String parametres(Model m) {
        m.addAttribute("page", "parametres");
        m.addAttribute("modele", modele);
        m.addAttribute("seuil", seuil);
        m.addAttribute("cleClaude", cleClaude);
        return "parametres";
    }

    private String liste(Model m, String page, String titre, String type) {
        m.addAttribute("page", page);
        m.addAttribute("titre", titre);
        m.addAttribute("type", type);
        m.addAttribute("documents", documents.actuels(type));
        if (Document.FACTURE.equals(type)) {
            m.addAttribute("nonLues", documents.facturesNonLues().size());
        } else if (Document.OFFRE.equals(type)) {
            m.addAttribute("nonLues", documents.offresNonLues().size());
        }
        return "liste";
    }

    private static String pagePour(String type) {
        return switch (type) {
            case Document.FACTURE -> "factures";
            case Document.OFFRE -> "offres";
            case Document.COURRIER -> "courrier";
            default -> "a-trier";
        };
    }
}
