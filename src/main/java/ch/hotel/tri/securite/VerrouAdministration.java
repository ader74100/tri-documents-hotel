package ch.hotel.tri.securite;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Verrou de la barre de gauche (Dashboards, Automatisation, Technique, Administration, Pédagogie) :
 * même connecté, ces pages restent bloquées tant que l'identifiant et le mot de passe n'ont pas été
 * ressaisis. Le déverrouillage dure 30 minutes après la dernière page visitée, et cesse à la déconnexion.
 */
public final class VerrouAdministration extends OncePerRequestFilter {

    public static final String ATTRIBUT = "administration.ouverte-jusqu-a";
    public static final long DUREE_MS = 30 * 60 * 1000L;
    public static final String PAGE = "/administration/deverrouiller";

    /** Débuts de chemin des pages de la barre de gauche. */
    static final List<String> PROTEGES = List.of("/dashboards", "/alertes", "/automatisation", "/suivi", "/technique",
            "/base-de-donnees", "/sauvegardes", "/regles", "/parametres", "/guide", "/methode", "/brevet");

    private final boolean actif;

    public VerrouAdministration(boolean actif) {
        this.actif = actif;
    }

    public static boolean protege(String chemin) {
        return PROTEGES.stream().anyMatch(p -> chemin.equals(p) || chemin.startsWith(p + "/"));
    }

    /** Vrai si l'administration est déverrouillée pour cette session (sans prolonger le délai). */
    public static boolean ouverte(HttpSession session) {
        if (session == null) {
            return false;
        }
        Object jusqua = session.getAttribute(ATTRIBUT);
        return jusqua instanceof Long l && l > System.currentTimeMillis();
    }

    public static void ouvrir(HttpSession session) {
        session.setAttribute(ATTRIBUT, System.currentTimeMillis() + DUREE_MS);
    }

    public static void fermer(HttpSession session) {
        if (session != null) {
            session.removeAttribute(ATTRIBUT);
        }
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse rep, FilterChain chaine)
            throws ServletException, IOException {
        String chemin = req.getRequestURI().substring(req.getContextPath().length());
        var auth = SecurityContextHolder.getContext().getAuthentication();
        boolean connecte = auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken);
        if (actif && connecte && protege(chemin)) {
            HttpSession session = req.getSession(false);
            if (!ouverte(session)) {
                fermer(session);
                String suite = "GET".equals(req.getMethod()) ? chemin : "";
                rep.sendRedirect(req.getContextPath() + PAGE
                        + (suite.isEmpty() ? "" : "?suite=" + URLEncoder.encode(suite, StandardCharsets.UTF_8)));
                return;
            }
            ouvrir(session);   // 30 minutes de plus après chaque page visitée
        }
        chaine.doFilter(req, rep);
    }
}
