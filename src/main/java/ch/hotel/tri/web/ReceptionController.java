package ch.hotel.tri.web;

import ch.hotel.tri.claude.Claude;
import ch.hotel.tri.generation.Generateur;
import ch.hotel.tri.tri.BoiteDeReception;
import ch.hotel.tri.tri.Classeur;
import java.io.IOException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Boîte de réception : déposer des PDF, puis les trier avec Claude (étape 2). */
@Controller
public class ReceptionController {

    private final Classeur classeur;
    private final BoiteDeReception boite;
    private final Claude claude;
    private final Generateur generateur;

    public ReceptionController(Classeur classeur, BoiteDeReception boite, Claude claude, Generateur generateur) {
        this.generateur = generateur;
        this.classeur = classeur;
        this.boite = boite;
        this.claude = claude;
    }

    @GetMapping("/boite-de-reception")
    public String page(Model m) throws IOException {
        m.addAttribute("page", "reception");
        m.addAttribute("enAttente", classeur.nomsEnAttente());
        m.addAttribute("cleClaude", claude.configure());
        m.addAttribute("attendus", generateur.attendus());
        return "boite-de-reception";
    }

    @PostMapping("/boite-de-reception/deposer")
    public String deposer(@RequestParam("fichiers") MultipartFile[] fichiers, RedirectAttributes r) throws IOException {
        int n = 0;
        for (MultipartFile f : fichiers) {
            String nom = f.getOriginalFilename();
            if (f.isEmpty() || nom == null || !nom.toLowerCase().endsWith(".pdf")) {
                continue;
            }
            classeur.deposer(nom, f.getBytes());
            n++;
        }
        r.addFlashAttribute("message", n == 0 ? "Aucun PDF reçu." : n + " PDF déposé(s) dans la boîte de réception.");
        return "redirect:/boite-de-reception";
    }

    @PostMapping("/boite-de-reception/trier")
    public String trier(RedirectAttributes r) throws IOException {
        var resultats = boite.trierTout();
        r.addFlashAttribute("resultats", resultats);
        r.addFlashAttribute("message", resultats.isEmpty() ? "Aucun PDF en attente." : resultats.size() + " PDF trié(s) et rangé(s).");
        return "redirect:/boite-de-reception";
    }
}
