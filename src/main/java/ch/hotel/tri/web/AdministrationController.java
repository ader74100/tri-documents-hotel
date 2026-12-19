package ch.hotel.tri.web;

import ch.hotel.tri.sauvegarde.Sauvegardes;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Administration : sauvegardes, page Technique. */
@Controller
public class AdministrationController {

    private final Sauvegardes sauvegardes;
    private final ch.hotel.tri.sauvegarde.SauvegardeAutomatique automatique;
    private final String modele;
    private final String courriel;

    public AdministrationController(Sauvegardes sauvegardes, ch.hotel.tri.sauvegarde.SauvegardeAutomatique automatique, @Value("${tri.claude.modele}") String modele,
                                    @Value("${tri.courriel.adresse}") String courriel) {
        this.sauvegardes = sauvegardes;
        this.automatique = automatique;
        this.modele = modele;
        this.courriel = courriel;
    }

    @GetMapping("/technique")
    public String technique(Model m) {
        m.addAttribute("page", "technique");
        m.addAttribute("modele", modele);
        m.addAttribute("courriel", courriel);
        return "technique";
    }

    @GetMapping("/sauvegardes")
    public String sauvegardes(Model m) throws IOException {
        m.addAttribute("page", "sauvegardes");
        m.addAttribute("sauvegardes", sauvegardes.liste());
        m.addAttribute("auto", automatique);
        return "sauvegardes";
    }

    @PostMapping("/sauvegardes/base")
    public String base(RedirectAttributes r) {
        try {
            var s = sauvegardes.sauvegarderBase();
            r.addFlashAttribute("message", "Base de données sauvegardée : " + s.nom() + ".");
        } catch (Exception e) {
            r.addFlashAttribute("erreur", "Sauvegarde de la base impossible : " + e.getMessage());
        }
        return "redirect:/sauvegardes";
    }

    @PostMapping("/sauvegardes/site")
    public String site(RedirectAttributes r) {
        try {
            var s = sauvegardes.sauvegarderSite();
            r.addFlashAttribute("message", "Site sauvegardé : " + s.nom() + ".");
        } catch (Exception e) {
            r.addFlashAttribute("erreur", "Sauvegarde du site impossible : " + e.getMessage());
        }
        return "redirect:/sauvegardes";
    }

    @GetMapping("/sauvegardes/{nom}")
    public ResponseEntity<Resource> telecharger(@PathVariable String nom) {
        return sauvegardes.fichier(nom)
                .map(p -> ResponseEntity.ok()
                        .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(nom).build().toString())
                        .contentType(nom.endsWith(".zip") ? MediaType.parseMediaType("application/zip") : MediaType.parseMediaType("application/sql"))
                        .body((Resource) new FileSystemResource(p)))
                .orElse(ResponseEntity.notFound().build());
    }
}
