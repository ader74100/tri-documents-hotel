package ch.hotel.tri.web;

import ch.hotel.tri.suivi.Suivi;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseBody;

/** Automatisation > Suivi en direct : le nom du fichier en cours de traitement et les derniers terminés. */
@Controller
public class SuiviController {

    private final Suivi suivi;
    private final Formats formats;

    public SuiviController(Suivi suivi, Formats formats) {
        this.suivi = suivi;
        this.formats = formats;
    }

    @GetMapping("/suivi")
    public String page(Model m) {
        m.addAttribute("page", "suivi");
        m.addAttribute("enCours", suivi.enCours());
        m.addAttribute("termines", suivi.termines());
        return "suivi";
    }

    /** Lu toutes les 2 secondes par la page (js/suivi.js). */
    @GetMapping("/suivi/etat")
    @ResponseBody
    public Map<String, Object> etat() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("enCours", suivi.enCours().stream().map(e -> Map.<String, Object>of(
                "fichier", e.fichier(), "etape", e.etape(), "depuis", formats.heure(e.depuis()),
                "secondes", e.secondes())).toList());
        r.put("termines", suivi.termines().stream().map(t -> Map.<String, Object>of(
                "fichier", t.fichier(), "etape", t.etape(), "debut", formats.horodatageSecondes(t.debut()),
                "secondes", t.secondes(), "resultat", t.resultat(), "erreur", t.erreur())).toList());
        return r;
    }
}
