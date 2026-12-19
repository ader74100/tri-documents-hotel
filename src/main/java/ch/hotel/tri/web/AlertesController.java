package ch.hotel.tri.web;

import ch.hotel.tri.supervision.Alertes;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/** Alerting > Alertes : état des règles d'alerte de Prometheus (lecture seule). */
@Controller
public class AlertesController {

    private final Alertes alertes;

    public AlertesController(Alertes alertes) {
        this.alertes = alertes;
    }

    @GetMapping("/alertes")
    public String alertes(Model m) {
        m.addAttribute("page", "alertes");
        m.addAttribute("bilan", alertes.lireMaintenant());
        return "alertes";
    }
}
