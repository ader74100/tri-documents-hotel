package ch.hotel.tri.web;

import ch.hotel.tri.claude.Claude;
import ch.hotel.tri.courriel.Messagerie;
import ch.hotel.tri.generation.Generateur;
import ch.hotel.tri.tri.BoiteDeReception;
import ch.hotel.tri.tri.BoiteDeReception.Releve;
import ch.hotel.tri.tri.Classeur;
import java.io.IOException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Boîte de réception : e-mails relevés, PDF déposés, puis tri avec Claude. */
@Controller
public class ReceptionController {

    private final Classeur classeur;
    private final BoiteDeReception boite;
    private final Claude claude;
    private final Generateur generateur;
    private final Messagerie messagerie;

    public ReceptionController(Classeur classeur, BoiteDeReception boite, Claude claude,
                               Generateur generateur, Messagerie messagerie) {
        this.classeur = classeur;
        this.boite = boite;
        this.claude = claude;
        this.generateur = generateur;
        this.messagerie = messagerie;
    }

    @GetMapping("/boite-de-reception")
    public String page(Model m) throws IOException {
        m.addAttribute("page", "reception");
        m.addAttribute("enAttente", classeur.nomsEnAttente());
        m.addAttribute("cleClaude", claude.configure());
        m.addAttribute("attendus", generateur.attendus());
        m.addAttribute("adresse", messagerie.adresse());
        m.addAttribute("courriels", boite.derniersCourriels(20));
        return "boite-de-reception";
    }

    @PostMapping("/boite-de-reception/relever")
    public String relever(RedirectAttributes r) {
        r.addFlashAttribute("message", texte(boite.relever()));
        return "redirect:/boite-de-reception";
    }

    @PostMapping("/boite-de-reception/deposer")
    public String deposer(@RequestParam("fichiers") MultipartFile[] fichiers, RedirectAttributes r) throws IOException {
        int n = 0;
        for (MultipartFile f : fichiers) {
            String nom = f.getOriginalFilename();
            byte[] contenu = f.getBytes();
            if (f.isEmpty() || nom == null || !nom.toLowerCase().endsWith(".pdf")
                    || !ch.hotel.tri.tri.Classeur.estUnPdf(contenu)) {
                continue;
            }
            classeur.deposer(nom, contenu, ch.hotel.tri.tri.Provenance.de(ch.hotel.tri.tri.Provenance.DEPOT));
            n++;
        }
        r.addFlashAttribute("message", n == 0 ? "Aucun PDF reçu." : n + " PDF déposé(s) dans la boîte de réception.");
        return "redirect:/boite-de-reception";
    }

    /** Relève d'abord les e-mails, puis trie tous les PDF en attente. */
    @PostMapping("/boite-de-reception/trier")
    public String trier(RedirectAttributes r) throws IOException {
        Releve releve = boite.relever();
        var resultats = boite.trierTout();
        r.addFlashAttribute("resultats", resultats);
        r.addFlashAttribute("trieLe", java.time.LocalDateTime.now());
        r.addFlashAttribute("message", texte(releve) + " "
                + (resultats.isEmpty() ? "Aucun PDF en attente." : resultats.size() + " PDF trié(s) et rangé(s)."));
        return "redirect:/boite-de-reception";
    }

    static String texte(Releve r) {
        if (r.erreur() != null) {
            return "E-mails non relevés (" + r.erreur() + ").";
        }
        return r.courriels() == 0 ? "Aucun nouvel e-mail."
                : r.courriels() + " e-mail(s) relevé(s), " + r.pdfs() + " PDF joint(s).";
    }
}
