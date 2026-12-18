package ch.hotel.tri.web;

import ch.hotel.tri.connaissance.MemoireFournisseurs;
import ch.hotel.tri.connaissance.Regles;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Administration > Règles : règles de la maison données à Claude, et mémoire des fournisseurs. */
@Controller
public class ReglesController {

    private final Regles regles;
    private final MemoireFournisseurs memoire;

    public ReglesController(Regles regles, MemoireFournisseurs memoire) {
        this.regles = regles;
        this.memoire = memoire;
    }

    @GetMapping("/regles")
    public String page(Model m) {
        m.addAttribute("page", "regles");
        m.addAttribute("regles", regles.toutes());
        m.addAttribute("portees", Regles.PORTEES);
        m.addAttribute("fournisseurs", memoire.fournisseurs());
        m.addAttribute("longueurMax", Regles.LONGUEUR_MAX);
        return "regles";
    }

    @PostMapping("/regles")
    public String ajouter(@RequestParam String texte, @RequestParam String portee, RedirectAttributes r) {
        try {
            regles.ajouter(texte, portee);
            r.addFlashAttribute("message", "Règle ajoutée. Elle servira dès le prochain document traité.");
        } catch (IllegalArgumentException e) {
            r.addFlashAttribute("erreur", e.getMessage());
        }
        return "redirect:/regles";
    }

    @PostMapping("/regles/{id}/retirer")
    public String retirer(@PathVariable long id, RedirectAttributes r) {
        r.addFlashAttribute("message", regles.activer(id, false) ? "Règle retirée (elle reste dans la liste)." : "Règle introuvable.");
        return "redirect:/regles";
    }

    @PostMapping("/regles/{id}/remettre")
    public String remettre(@PathVariable long id, RedirectAttributes r) {
        r.addFlashAttribute("message", regles.activer(id, true) ? "Règle remise en service." : "Règle introuvable.");
        return "redirect:/regles";
    }
}
