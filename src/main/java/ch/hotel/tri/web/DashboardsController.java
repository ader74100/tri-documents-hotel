package ch.hotel.tri.web;

import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;

/** Les tableaux de bord Grafana affichés dans le site (Vue d'ensemble > Dashboard documents / technique). */
@Controller
public class DashboardsController {

    /** nom dans l'adresse du site → uid et titre du tableau de bord Grafana */
    static final Map<String, String[]> DASHBOARDS = Map.of(
            "documents", new String[] {"hotel-documents", "Dashboard documents"},
            "technique", new String[] {"hotel-technique", "Dashboard technique"});

    private final String grafana;

    public DashboardsController(@Value("${tri.grafana.navigateur}") String grafana) {
        this.grafana = grafana.replaceAll("/+$", "");
    }

    @GetMapping("/dashboards/{nom}")
    public String dashboard(@PathVariable String nom, Model m) {
        String[] d = DASHBOARDS.get(nom);
        if (d == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "tableau de bord inconnu");
        }
        m.addAttribute("page", "dashboard-" + nom);
        m.addAttribute("titre", d[1]);
        m.addAttribute("cadre", grafana + "/d/" + d[0] + "?kiosk&theme=light");
        m.addAttribute("lien", grafana + "/d/" + d[0]);
        return "dashboard";
    }
}
