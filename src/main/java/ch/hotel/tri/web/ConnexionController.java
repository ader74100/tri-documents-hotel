package ch.hotel.tri.web;

import ch.hotel.tri.securite.Utilisateurs;
import java.security.Principal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Connexion, création du premier compte (installation) et changement de mot de passe. */
@Controller
public class ConnexionController {

    private final Utilisateurs utilisateurs;

    public ConnexionController(Utilisateurs utilisateurs) {
        this.utilisateurs = utilisateurs;
    }

    @GetMapping("/connexion")
    public String connexion() {
        return utilisateurs.auMoinsUn() ? "connexion" : "redirect:/installation";
    }

    @GetMapping("/installation")
    public String installation(Model m) {
        if (utilisateurs.auMoinsUn()) {
            return "redirect:/connexion";
        }
        m.addAttribute("longueur", Utilisateurs.LONGUEUR_MINIMALE);
        return "installation";
    }

    @PostMapping("/installation")
    public String creer(@RequestParam String identifiant, @RequestParam String motDePasse,
                        @RequestParam String confirmation, Model m, RedirectAttributes r) {
        var erreur = utilisateurs.creerPremier(identifiant, motDePasse, confirmation);
        if (erreur.isPresent()) {
            m.addAttribute("erreur", erreur.get());
            m.addAttribute("identifiant", identifiant);
            m.addAttribute("longueur", Utilisateurs.LONGUEUR_MINIMALE);
            return utilisateurs.auMoinsUn() ? "redirect:/connexion" : "installation";
        }
        r.addFlashAttribute("message", "Compte créé : connectez-vous.");
        return "redirect:/connexion";
    }

    @PostMapping("/parametres/mot-de-passe")
    public String changer(Principal moi, @RequestParam String ancien, @RequestParam String nouveau,
                          @RequestParam String confirmation, RedirectAttributes r) {
        var erreur = utilisateurs.changer(moi.getName(), ancien, nouveau, confirmation);
        r.addFlashAttribute("message", erreur.orElse("Mot de passe changé."));
        return "redirect:/parametres";
    }
}
