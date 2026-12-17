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

    public GenerationController(Generateur generateur, Classeur classeur, Messagerie messagerie) {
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
        int n = Math.max(1, Math.min(nombre, 100));
        List<Map<String, String>> lot = new ArrayList<>();
        Map<String, Integer> parType = new LinkedHashMap<>(Map.of("facture", 0, "offre", 0, "courrier", 0));
        String erreur = null;
        for (DocumentGenere d : generateur.generer(n, LocalDate.now())) {
            String arrivee = "e-mail";
            if (erreur == null) {
                try {
                    messagerie.envoyer(d.expediteurNom(), d.expediteurAdresse(), d.sujet(),
                            "Bonjour,\n\nVeuillez trouver ci-joint le document « " + d.sujet() + " ».\n\nMeilleures salutations\n"
                                    + d.expediteurNom(), d.nom(), d.pdf());
                } catch (Exception e) {
                    erreur = e.getMessage();
                }
            }
            if (erreur != null) {             // boîte mail injoignable : dépôt direct dans le dossier
                classeur.deposer(d.nom(), d.pdf(), ch.hotel.tri.tri.Provenance.de(ch.hotel.tri.tri.Provenance.GENERATION));
                arrivee = "dépôt direct";
            }
            lot.add(Map.of("nom", d.nom(), "type", d.typeAttendu(), "description", d.description(),
                    "de", d.expediteurAdresse(), "sujet", d.sujet(), "arrivee", arrivee));
            parType.merge(d.typeAttendu(), 1, Integer::sum);
        }
        r.addFlashAttribute("lot", lot);
        r.addFlashAttribute("erreur", erreur == null ? null
                : "La boîte mail ne répond pas (" + erreur + ") : les documents ont été déposés directement dans le dossier.");
        r.addFlashAttribute("message", n + " documents générés et envoyés par e-mail à " + messagerie.adresse() + " : "
                + parType.get("facture") + " factures, " + parType.get("offre") + " offres, "
                + parType.get("courrier") + " courriers.");
        return "redirect:/generer";
    }
}
