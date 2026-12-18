package ch.hotel.tri.web;

import ch.hotel.tri.agents.AgentVerification;
import ch.hotel.tri.claude.ClaudeException;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Boutons des agents sur la fiche d'un document. L'agent est lancé seulement quand l'utilisateur clique. */
@Controller
public class AgentsController {

    private final AgentVerification verification;

    public AgentsController(AgentVerification verification) {
        this.verification = verification;
    }

    @PostMapping("/documents/{id}/agent-verification")
    public String proposer(@PathVariable long id, RedirectAttributes r) {
        try {
            var p = verification.proposer(id);
            r.addFlashAttribute("message", "L'agent a fait une proposition (" + p.etapes().size() + " étapes). Rien n'est modifié tant que vous ne l'appliquez pas.");
        } catch (ClaudeException | IllegalStateException | IllegalArgumentException e) {
            r.addFlashAttribute("erreur", "Agent : " + e.getMessage());
        }
        return "redirect:/documents/" + id + "#agent";
    }

    @PostMapping("/propositions/{id}/appliquer")
    public String appliquer(@PathVariable long id, @RequestParam long document, RedirectAttributes r) {
        try {
            String statut = verification.appliquer(id);
            r.addFlashAttribute("message", "Corrections appliquées ; contrôles refaits : statut « " + statut + " ».");
        } catch (IllegalStateException | IllegalArgumentException e) {
            r.addFlashAttribute("erreur", e.getMessage());
        }
        return "redirect:/documents/" + document + "#agent";
    }

    @PostMapping("/propositions/{id}/refuser")
    public String refuser(@PathVariable long id, @RequestParam long document, RedirectAttributes r) {
        try {
            verification.refuser(id);
            r.addFlashAttribute("message", "Proposition refusée.");
        } catch (IllegalStateException | IllegalArgumentException e) {
            r.addFlashAttribute("erreur", e.getMessage());
        }
        return "redirect:/documents/" + document + "#agent";
    }
}
