package ch.hotel.tri.web;

import ch.hotel.tri.verification.Verification;
import java.io.IOException;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Étape 5 : vérifier à la main, classer un document à trier. */
@Controller
public class VerificationController {

    private final Verification verification;

    public VerificationController(Verification verification) {
        this.verification = verification;
    }

    @PostMapping("/documents/{id}/verifier")
    public String verifier(@PathVariable long id, @RequestParam(required = false) String commentaire, RedirectAttributes r) {
        r.addFlashAttribute("message", verification.verifier(id, commentaire)
                ? "Document marqué comme vérifié." : "Ce document n'était pas à vérifier.");
        return "redirect:/documents/" + id;
    }

    @PostMapping("/a-verifier/tout-verifier")
    public String toutVerifier(RedirectAttributes r) {
        int n = verification.toutVerifier();
        r.addFlashAttribute("message", n == 0 ? "Aucun document à vérifier." : n + " document(s) marqué(s) comme vérifié(s).");
        return "redirect:/a-verifier";
    }

    @PostMapping("/documents/{id}/classer")
    public String classer(@PathVariable long id, @RequestParam String categorie, RedirectAttributes r) throws IOException {
        try {
            String statut = verification.classer(id, categorie);
            r.addFlashAttribute("message", "Classé comme " + categorie + (Verification.CATEGORIES.indexOf(categorie) < 2
                    ? " et lu par Claude : " + statut + "." : "."));
        } catch (IllegalArgumentException | IllegalStateException e) {
            r.addFlashAttribute("message", e.getMessage());
        }
        return "redirect:/documents/" + id;
    }
}
