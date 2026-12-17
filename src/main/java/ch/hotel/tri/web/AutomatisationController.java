package ch.hotel.tri.web;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Automatisation > n8n : le processus complet orchestré par n8n. */
@Controller
public class AutomatisationController {

    static final String WEBHOOK = "/webhook/traitement-documents";

    private final String interne;
    private final String navigateur;
    private final ch.hotel.tri.tri.Classeur classeur;
    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)   // n8n ferme la connexion si Java tente HTTP/2
            .connectTimeout(Duration.ofSeconds(5)).build();

    public AutomatisationController(@Value("${tri.n8n.interne}") String interne,
                                    @Value("${tri.n8n.navigateur}") String navigateur,
                                    ch.hotel.tri.tri.Classeur classeur) {
        this.classeur = classeur;
        this.interne = interne;
        this.navigateur = navigateur;
    }

    @GetMapping("/automatisation/n8n")
    public String page(Model m) throws java.io.IOException {
        m.addAttribute("page", "n8n");
        m.addAttribute("enAttente", classeur.nomsEnAttente().size());
        m.addAttribute("editeur", navigateur);
        m.addAttribute("executions", navigateur + "/home/executions");
        return "n8n";
    }

    /** Lance le workflow n8n par son webhook ; n8n répond tout de suite et travaille ensuite. */
    @PostMapping("/automatisation/n8n/lancer")
    public String lancer(@RequestParam(defaultValue = "20") int nombre, @RequestParam(defaultValue = "0") int limite,
                         RedirectAttributes r) {
        int max = Math.max(0, Math.min(limite, 1000));
        int n = Math.max(0, Math.min(nombre, 100));
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(interne + WEBHOOK))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"nombre\": " + n + ", \"limite\": " + max + "}"))
                    .build();
            HttpResponse<String> rep;
            try {
                rep = http.send(req, HttpResponse.BodyHandlers.ofString());
            } catch (java.io.IOException premiere) {    // n8n vient de redémarrer : on réessaie une fois
                Thread.sleep(2000);
                rep = http.send(req, HttpResponse.BodyHandlers.ofString());
            }
            if (rep.statusCode() / 100 == 2) {
                r.addFlashAttribute("message", (n == 0
                        ? "Traitement de " + (max > 0 ? "au plus " + max : "tous les") + " documents en attente lancé dans n8n, sans en générer de nouveaux."
                        : "Processus lancé dans n8n pour " + n + " nouveaux documents.")
                        + " Suivez-le dans l'onglet Executions de n8n.");
            } else if (rep.statusCode() == 404) {
                r.addFlashAttribute("erreur", "n8n ne connaît pas encore le webhook : ouvrez le workflow "
                        + "« Traitement des documents de l'hôtel » dans n8n et activez-le (publier).");
            } else {
                r.addFlashAttribute("erreur", "n8n a répondu " + rep.statusCode() + " : " + rep.body());
            }
        } catch (Exception e) {
            r.addFlashAttribute("erreur", "n8n injoignable (" + e.getMessage() + ").");
        }
        return "redirect:/automatisation/n8n";
    }
}
