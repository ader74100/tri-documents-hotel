package ch.hotel.tri.web;

import ch.hotel.tri.facture.LectureFactures;
import java.io.IOException;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Étape 3 : lire les factures depuis le site. */
@Controller
public class FacturesController {

    private final LectureFactures lecture;

    public FacturesController(LectureFactures lecture) {
        this.lecture = lecture;
    }

    @PostMapping("/factures/lire")
    public String lireNonLues(RedirectAttributes r) throws IOException {
        var resultats = lecture.lireNonLues();
        long ok = resultats.stream().filter(x -> "ok".equals(x.statut())).count();
        r.addFlashAttribute("message", resultats.isEmpty() ? "Aucune facture à lire."
                : resultats.size() + " facture(s) lue(s) : " + ok + " ok, " + (resultats.size() - ok) + " à vérifier.");
        r.addFlashAttribute("lues", resultats);
        return "redirect:/factures";
    }

    @PostMapping("/documents/{id}/lire")
    public String relire(@PathVariable long id, RedirectAttributes r) throws IOException {
        var res = lecture.lire(id);
        r.addFlashAttribute("message", res.isEmpty() ? "Ce document n'est pas une facture."
                : "Facture relue : " + res.get().statut() + ".");
        return "redirect:/documents/" + id;
    }
}
