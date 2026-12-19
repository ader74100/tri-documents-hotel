package ch.hotel.tri.securite;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ContentSecurityPolicyHeaderWriter;
import org.springframework.security.web.header.writers.DelegatingRequestMatcherHeaderWriter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.util.matcher.NegatedRequestMatcher;
import org.springframework.security.web.util.matcher.RegexRequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Sécurité du site :
 * - pages : connexion obligatoire (compte créé à l'installation), protection CSRF des formulaires ;
 * - API appelée par n8n (/api/**) : jeton dans l'en-tête X-Api-Jeton, sans session ;
 * - en-têtes : CSP, anti-cadre, nosniff, referrer ; /actuator/health et /actuator/prometheus restent lisibles
 *   par la supervision (le port n'est ouvert que sur 127.0.0.1).
 */
@Configuration
public class Securite {

    public static final String EN_TETE_JETON = "X-Api-Jeton";

    @Bean
    PasswordEncoder encodeur() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    @Order(1)
    SecurityFilterChain api(HttpSecurity http, @Value("${tri.api.jeton:}") String jeton) throws Exception {
        http.securityMatcher("/api/**")
                .csrf(c -> c.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new FiltreJeton(jeton, "ROLE_API"), UsernamePasswordAuthenticationFilter.class)
                .authorizeHttpRequests(a -> a.anyRequest().hasRole("API"))
                .exceptionHandling(e -> e.authenticationEntryPoint((req, rep, ex) -> rep.sendError(401, "jeton manquant ou invalide")));
        return http.build();
    }

    /** Serveur MCP (lecture seule) : même principe que l'API, avec son propre jeton MCP_JETON. */
    @Bean
    @Order(0)
    SecurityFilterChain mcp(HttpSecurity http, @Value("${tri.mcp.jeton:}") String jeton) throws Exception {
        http.securityMatcher("/mcp", "/mcp/**")
                .csrf(c -> c.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new FiltreJeton(jeton, "ROLE_MCP"), UsernamePasswordAuthenticationFilter.class)
                .authorizeHttpRequests(a -> a.anyRequest().hasRole("MCP"))
                .exceptionHandling(e -> e.authenticationEntryPoint((req, rep, ex) -> rep.sendError(401, "jeton manquant ou invalide")));
        return http.build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain site(HttpSecurity http, Utilisateurs utilisateurs,
                             @Value("${tri.grafana.navigateur}") String grafana,
                             @Value("${tri.administration.verrou:true}") boolean verrou) throws Exception {
        String origineGrafana = origine(grafana);
        String csp = "default-src 'self'; img-src 'self' data:; style-src 'self'; script-src 'self'; "
                + "frame-src " + origineGrafana + "; frame-ancestors 'none'; form-action 'self'; base-uri 'self'; object-src 'none'";
        http.authorizeHttpRequests(a -> a
                        .requestMatchers("/css/**", "/js/**", "/vendor/**", "/favicon.svg", "/connexion", "/installation", "/error",
                                "/actuator/health", "/actuator/prometheus").permitAll()
                        .anyRequest().authenticated())
                .formLogin(f -> f.loginPage("/connexion").defaultSuccessUrl("/", true).failureUrl("/connexion?erreur").permitAll())
                .logout(l -> l.logoutUrl("/deconnexion").logoutSuccessUrl("/connexion?deconnecte").permitAll())
                .addFilterBefore(new FiltreInstallation(utilisateurs), UsernamePasswordAuthenticationFilter.class)
                // barre de gauche : identifiant et mot de passe à ressaisir avant d'y accéder
                .addFilterAfter(new VerrouAdministration(verrou), org.springframework.security.web.access.intercept.AuthorizationFilter.class)
                // jeton de sécurité d'un formulaire périmé (session expirée) : retour à la connexion avec un message,
                // au lieu d'une page d'erreur 403
                .exceptionHandling(e -> e.accessDeniedHandler((req, rep, ex) -> {
                    if (ex instanceof org.springframework.security.web.csrf.CsrfException) {
                        rep.sendRedirect(req.getContextPath() + "/connexion?expiree");
                    } else {
                        rep.sendError(403);
                    }
                }))
                .headers(h -> h
                        .frameOptions(f -> f.deny())
                        .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.SAME_ORIGIN))
                        // pas de CSP sur le PDF lui-même : la visionneuse PDF du navigateur doit pouvoir l'afficher
                        .addHeaderWriter(new DelegatingRequestMatcherHeaderWriter(
                                new NegatedRequestMatcher(RegexRequestMatcher.regexMatcher("^/documents/\\d+/pdf$")),
                                new ContentSecurityPolicyHeaderWriter(csp))));
        return http.build();
    }

    static String origine(String url) {
        try {
            URI u = URI.create(url.strip());
            return u.getScheme() + "://" + u.getHost() + (u.getPort() > 0 ? ":" + u.getPort() : "");
        } catch (Exception e) {
            return "'none'";
        }
    }

    /** API : accepte la requête si l'en-tête X-Api-Jeton correspond (comparaison à temps constant). */
    static final class FiltreJeton extends OncePerRequestFilter {
        private final byte[] attendu;
        private final String role;

        FiltreJeton(String jeton, String role) {
            this.role = role;
            this.attendu = jeton == null || jeton.isBlank() ? null : jeton.strip().getBytes(StandardCharsets.UTF_8);
        }

        @Override
        protected void doFilterInternal(HttpServletRequest req, HttpServletResponse rep, FilterChain chaine)
                throws ServletException, IOException {
            String recu = req.getHeader(EN_TETE_JETON);
            if (attendu != null && recu != null
                    && MessageDigest.isEqual(attendu, recu.strip().getBytes(StandardCharsets.UTF_8))) {
                SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                        role.equals("ROLE_API") ? "n8n" : "claude-desktop", null, List.of(new SimpleGrantedAuthority(role))));
            }
            chaine.doFilter(req, rep);
        }
    }

    /** Tant qu'aucun compte n'existe, toutes les pages mènent à l'installation (création du premier compte). */
    static final class FiltreInstallation extends OncePerRequestFilter {
        private final Utilisateurs utilisateurs;

        FiltreInstallation(Utilisateurs utilisateurs) {
            this.utilisateurs = utilisateurs;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest req, HttpServletResponse rep, FilterChain chaine)
                throws ServletException, IOException {
            String chemin = req.getRequestURI().substring(req.getContextPath().length());
            boolean libre = chemin.startsWith("/css/") || chemin.startsWith("/js/") || chemin.startsWith("/actuator/")
                    || chemin.equals("/installation") || chemin.equals("/error") || chemin.equals("/favicon.svg");
            var auth = SecurityContextHolder.getContext().getAuthentication();
            boolean connecte = auth != null && auth.isAuthenticated()
                    && !(auth instanceof org.springframework.security.authentication.AnonymousAuthenticationToken);
            if (!libre && !connecte && !utilisateurs.auMoinsUn()) {
                rep.sendRedirect(req.getContextPath() + "/installation");
                return;
            }
            chaine.doFilter(req, rep);
        }
    }
}
