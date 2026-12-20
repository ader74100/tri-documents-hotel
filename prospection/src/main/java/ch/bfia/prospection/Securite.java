package ch.bfia.prospection;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Connexion obligatoire avec un seul compte, lu dans le fichier .env (PROSPECTION_UTILISATEUR et
 * PROSPECTION_MOT_DE_PASSE). Le mot de passe est haché avec BCrypt au démarrage. CSRF actif.
 */
@Configuration
public class Securite {

    static final int LONGUEUR_MIN = 12;

    @Bean
    PasswordEncoder encodeur() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    UserDetailsService comptes(@Value("${prospection.utilisateur:}") String utilisateur,
                               @Value("${prospection.mot-de-passe:}") String motDePasse, PasswordEncoder encodeur) {
        if (utilisateur.isBlank() || motDePasse.length() < LONGUEUR_MIN) {
            throw new IllegalStateException("PROSPECTION_UTILISATEUR et PROSPECTION_MOT_DE_PASSE (au moins "
                    + LONGUEUR_MIN + " caractères) doivent être définis dans le fichier .env");
        }
        return new InMemoryUserDetailsManager(User.withUsername(utilisateur).password(encodeur.encode(motDePasse)).build());
    }

    @Bean
    SecurityFilterChain filtres(HttpSecurity http) throws Exception {
        http.authorizeHttpRequests(a -> a
                        .requestMatchers("/app.css", "/connexion", "/error").permitAll()
                        .anyRequest().authenticated())
                .formLogin(f -> f.loginPage("/connexion").defaultSuccessUrl("/", true).failureUrl("/connexion?erreur").permitAll())
                .logout(l -> l.logoutUrl("/deconnexion").logoutSuccessUrl("/connexion?deconnecte").permitAll())
                .headers(h -> h.contentSecurityPolicy(c -> c.policyDirectives(
                        "default-src 'self'; style-src 'self'; img-src 'self' data:; form-action 'self'; frame-ancestors 'none'")));
        return http.build();
    }
}
