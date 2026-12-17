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
    private final String modele;
    private final double seuil;
    private final boolean cleClaude;

    public PagesController(DocumentRepository documents,
                           @Value("${tri.claude.modele}") String modele,
                           @Value("${tri.seuil-confiance}") double seuil,
                           @Value("${ANTHROPIC_API_KEY:}") String cle) {
        this.documents = documents;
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
        return "tableau-de-bord";
    }

    @GetMapping("/boite-de-reception")
    public String boiteDeReception(Model m) {
        m.addAttribute("page", "reception");
        m.addAttribute("titre", "Boîte de réception");
        m.addAttribute("etape", "Étape 2 : déposer les PDF et les trier avec Claude.");
        return "bientot";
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
        m.addAttribute("documents", documents.historique());
        m.addAttribute("type", null);
        return "liste";
    }

    @GetMapping("/documents/{id}")
    public String fiche(@PathVariable long id, Model m) {
        Document d = documents.parId(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "document introuvable"));
        m.addAttribute("page", pagePour(d.type()));
        m.addAttribute("d", d);
        m.addAttribute("lignes", Document.OFFRE.equals(d.type()) ? documents.lignes(id) : List.of());
        return "fiche";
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
