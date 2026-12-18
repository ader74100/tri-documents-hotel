package ch.hotel.tri.web;

import ch.hotel.tri.facture.LectureFactures;
import java.io.IOException;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Étapes 3 et 4 : lire les factures et les offres depuis le site. */
@Controller
public class FacturesController {

    private final LectureFactures lecture;
    private final ch.hotel.tri.offre.LectureOffres offres;

    public FacturesController(LectureFactures lecture, ch.hotel.tri.offre.LectureOffres offres) {
        this.lecture = lecture;
        this.offres = offres;
    }

    @PostMapping("/offres/lire")
    public String lireOffres(RedirectAttributes r) throws IOException {
        var resultats = offres.lireNonLues();
        long ok = resultats.stream().filter(x -> "ok".equals(x.statut())).count();
        r.addFlashAttribute("message", resultats.isEmpty() ? "Aucune offre à lire."
                : resultats.size() + " offre(s) lue(s) : " + ok + " ok, " + (resultats.size() - ok) + " à vérifier.");
        return "redirect:/offres";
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
        if (res.isPresent()) {
            r.addFlashAttribute("message", "Facture relue : " + res.get().statut() + ".");
        } else {
            var o = offres.lire(id);
            r.addFlashAttribute("message", o.isEmpty() ? "Ce document n'est ni une facture ni une offre."
                    : "Offre relue : " + o.get().statut() + ".");
        }
        return "redirect:/documents/" + id;
    }
}
