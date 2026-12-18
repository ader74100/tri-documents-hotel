package ch.hotel.tri.web;

import ch.hotel.tri.securite.Utilisateurs;
import ch.hotel.tri.securite.VerrouAdministration;
import jakarta.servlet.http.HttpSession;
import java.security.Principal;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Déverrouillage de la barre de gauche : l'utilisateur connecté ressaisit son identifiant et son mot de passe. */
@Controller
public class DeverrouillageController {

    static final String ECHECS = "administration.echecs";
    static final String BLOQUE_JUSQU_A = "administration.bloque-jusqu-a";
    static final int ESSAIS = 5;
    static final long BLOCAGE_MS = 5 * 60 * 1000L;

    private final Utilisateurs utilisateurs;
    private final PasswordEncoder encodeur;

    public DeverrouillageController(Utilisateurs utilisateurs, PasswordEncoder encodeur) {
        this.utilisateurs = utilisateurs;
        this.encodeur = encodeur;
    }

    @GetMapping(VerrouAdministration.PAGE)
    public String formulaire(@RequestParam(defaultValue = "") String suite, Model m) {
        m.addAttribute("page", "deverrouiller");
        m.addAttribute("suite", suiteSure(suite));
        return "deverrouiller";
    }

    @PostMapping(VerrouAdministration.PAGE)
    public String deverrouiller(@RequestParam String identifiant, @RequestParam String motDePasse,
                                @RequestParam(defaultValue = "") String suite,
                                Principal moi, HttpSession session, Model m) {
        String cible = suiteSure(suite);
        m.addAttribute("page", "deverrouiller");
        m.addAttribute("suite", cible);
        Object bloque = session.getAttribute(BLOQUE_JUSQU_A);
        if (bloque instanceof Long l && l > System.currentTimeMillis()) {
            m.addAttribute("erreur", "Trop d'essais : réessayez dans quelques minutes.");
            return "deverrouiller";
        }
        if (moi != null && moi.getName().equals(identifiant.strip()) && motDePasseJuste(moi.getName(), motDePasse)) {
            session.removeAttribute(ECHECS);
            session.removeAttribute(BLOQUE_JUSQU_A);
            VerrouAdministration.ouvrir(session);
            return "redirect:" + cible;
        }
        int echecs = session.getAttribute(ECHECS) instanceof Integer i ? i + 1 : 1;
        if (echecs >= ESSAIS) {
            session.setAttribute(BLOQUE_JUSQU_A, System.currentTimeMillis() + BLOCAGE_MS);
            session.removeAttribute(ECHECS);
            m.addAttribute("erreur", "Trop d'essais : réessayez dans 5 minutes.");
        } else {
            session.setAttribute(ECHECS, echecs);
            m.addAttribute("erreur", "Identifiant ou mot de passe incorrect.");
        }
        return "deverrouiller";
    }

    @PostMapping("/administration/verrouiller")
    public String verrouiller(HttpSession session) {
        VerrouAdministration.fermer(session);
        return "redirect:/";
    }

    private boolean motDePasseJuste(String identifiant, String motDePasse) {
        try {
            return encodeur.matches(motDePasse, utilisateurs.loadUserByUsername(identifiant).getPassword());
        } catch (UsernameNotFoundException e) {
            return false;
        }
    }

    /** Seulement une page de la barre de gauche de ce site (pas de redirection vers un autre site). */
    static String suiteSure(String suite) {
        if (suite != null && suite.startsWith("/") && !suite.startsWith("//") && !suite.contains("\\")
                && VerrouAdministration.protege(suite.split("[?#]")[0])) {
            return suite;
        }
        return "/dashboards/documents";
    }
}
