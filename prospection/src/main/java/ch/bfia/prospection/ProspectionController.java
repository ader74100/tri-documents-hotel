package ch.bfia.prospection;

import java.io.IOException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Les pages de l'app : la liste des hôtels, l'ajout, l'import CSV, les statuts et « ne plus contacter ». */
@Controller
public class ProspectionController {

    private final Prospects prospects;

    public ProspectionController(Prospects prospects) {
        this.prospects = prospects;
    }

    @GetMapping("/connexion")
    public String connexion() {
        return "connexion";
    }

    @GetMapping("/")
    public String liste(@RequestParam(required = false) String statut, Model m) {
        m.addAttribute("prospects", prospects.tous(statut));
        m.addAttribute("filtre", statut);
        m.addAttribute("compteurs", prospects.compteurs());
        m.addAttribute("statuts", Prospects.STATUTS);
        m.addAttribute("langues", Prospects.LANGUES);
        m.addAttribute("bloques", prospects.nePlusContacter());
        return "prospects";
    }

    @PostMapping("/prospects")
    public String ajouter(@RequestParam String nom, @RequestParam(required = false) String ville,
                          @RequestParam(required = false) String canton, @RequestParam(required = false) String langue,
                          @RequestParam(required = false) String site, @RequestParam(required = false) String courriel,
                          @RequestParam(required = false) Integer chambres, @RequestParam(required = false) String restaurant,
                          @RequestParam(required = false) String note, RedirectAttributes r) {
        try {
            Boolean resto = restaurant == null || restaurant.isBlank() ? null : "oui".equals(restaurant);
            prospects.ajouter(new Prospects.Saisie(nom, ville, canton, langue, site, courriel, chambres, resto, note));
            r.addFlashAttribute("message", "Hôtel ajouté, au statut « à étudier ».");
        } catch (IllegalArgumentException e) {
            r.addFlashAttribute("erreur", e.getMessage());
        }
        return "redirect:/";
    }

    @PostMapping("/import")
    public String importer(@RequestParam("fichier") MultipartFile fichier, RedirectAttributes r) {
        try {
            Prospects.Bilan b = prospects.importer(fichier.getInputStream());
            r.addFlashAttribute("message", b.ajoutes() + " hôtel(s) ajouté(s), " + b.ignores().size() + " ignoré(s), "
                    + b.erreurs().size() + " en erreur.");
            r.addFlashAttribute("details", java.util.stream.Stream.concat(b.ignores().stream(), b.erreurs().stream()).toList());
        } catch (IllegalArgumentException | IOException e) {
            r.addFlashAttribute("erreur", "Import impossible : " + e.getMessage());
        }
        return "redirect:/";
    }

    @PostMapping("/prospects/{id}/statut")
    public String statut(@PathVariable long id, @RequestParam String statut, RedirectAttributes r) {
        try {
            r.addFlashAttribute("message", prospects.changerStatut(id, statut) ? "Statut changé." : "Hôtel introuvable.");
        } catch (IllegalArgumentException e) {
            r.addFlashAttribute("erreur", e.getMessage());
        }
        return "redirect:/";
    }

    @PostMapping("/prospects/{id}/ne-plus-contacter")
    public String stop(@PathVariable long id, @RequestParam(defaultValue = Prospects.STOP) String motif, RedirectAttributes r) {
        r.addFlashAttribute("message", prospects.nePlusContacter(id, motif)
                ? "Fiche effacée. L'hôtel est dans « ne plus contacter », pour toujours."
                : "Hôtel introuvable.");
        return "redirect:/";
    }

    @PostMapping("/ne-plus-contacter")
    public String bloquer(@RequestParam(required = false) String domaine, @RequestParam(required = false) String courriel,
                          RedirectAttributes r) {
        try {
            prospects.bloquer(Prospects.domaine(domaine, null), courriel, Prospects.STOP);
            r.addFlashAttribute("message", "Ajouté à « ne plus contacter ».");
        } catch (IllegalArgumentException e) {
            r.addFlashAttribute("erreur", e.getMessage());
        }
        return "redirect:/";
    }
}
