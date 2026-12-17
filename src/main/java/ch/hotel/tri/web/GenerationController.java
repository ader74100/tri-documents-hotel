package ch.hotel.tri.web;

import ch.hotel.tri.generation.Generateur;
import ch.hotel.tri.generation.Generateur.DocumentGenere;
import ch.hotel.tri.tri.Classeur;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Générer des documents : une vingtaine de PDF au hasard, déposés dans la boîte de réception. */
@Controller
public class GenerationController {

    private final Generateur generateur;
    private final Classeur classeur;

    public GenerationController(Generateur generateur, Classeur classeur) {
        this.generateur = generateur;
        this.classeur = classeur;
    }

    @GetMapping("/generer")
    public String page(Model m) throws IOException {
        m.addAttribute("page", "generer");
        m.addAttribute("enAttente", classeur.nomsEnAttente().size());
        return "generer";
    }

    @PostMapping("/generer")
    public String generer(@RequestParam(defaultValue = "20") int nombre, RedirectAttributes r) throws IOException {
        int n = Math.max(1, Math.min(nombre, 100));
        List<Map<String, String>> lot = new ArrayList<>();
        Map<String, Integer> parType = new LinkedHashMap<>(Map.of("facture", 0, "offre", 0, "courrier", 0));
        for (DocumentGenere d : generateur.generer(n, LocalDate.now())) {
            Path p = classeur.deposer(d.nom(), d.pdf());
            lot.add(Map.of("nom", p.getFileName().toString(), "type", d.typeAttendu(), "description", d.description()));
            parType.merge(d.typeAttendu(), 1, Integer::sum);
        }
        r.addFlashAttribute("lot", lot);
        r.addFlashAttribute("message", n + " documents générés et déposés dans la boîte de réception : "
                + parType.get("facture") + " factures, " + parType.get("offre") + " offres, "
                + parType.get("courrier") + " courriers.");
        return "redirect:/generer";
    }
}
