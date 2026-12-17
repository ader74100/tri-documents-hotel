package ch.hotel.tri.web;

import ch.hotel.tri.courriel.Messagerie;
import ch.hotel.tri.generation.Generateur;
import ch.hotel.tri.generation.Generateur.DocumentGenere;
import ch.hotel.tri.tri.Classeur;
import java.io.IOException;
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
    private final Messagerie messagerie;
    private final ch.hotel.tri.generation.EnvoiGeneration envoi;

    public GenerationController(Generateur generateur, Classeur classeur, Messagerie messagerie,
                                ch.hotel.tri.generation.EnvoiGeneration envoi) {
        this.envoi = envoi;
        this.generateur = generateur;
        this.classeur = classeur;
        this.messagerie = messagerie;
    }

    @GetMapping("/generer")
    public String page(Model m) throws IOException {
        m.addAttribute("page", "generer");
        m.addAttribute("enAttente", classeur.nomsEnAttente().size());
        m.addAttribute("adresse", messagerie.adresse());
        return "generer";
    }

    @PostMapping("/generer")
    public String generer(@RequestParam(defaultValue = "20") int nombre, RedirectAttributes r) throws IOException {
        var bilan = envoi.generer(nombre);
        var parType = bilan.parType();
        r.addFlashAttribute("lot", bilan.documents());
        r.addFlashAttribute("erreur", bilan.erreur() == null ? null
                : "La boîte mail ne répond pas (" + bilan.erreur() + ") : les documents ont été déposés directement dans le dossier.");
        r.addFlashAttribute("message", bilan.documents().size() + " documents générés et envoyés par e-mail à "
                + messagerie.adresse() + " : " + parType.get("facture") + " factures, " + parType.get("offre") + " offres, "
                + parType.get("courrier") + " courriers.");
        return "redirect:/generer";
    }
}
