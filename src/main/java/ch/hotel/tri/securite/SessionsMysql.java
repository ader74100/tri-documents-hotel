package ch.hotel.tri.securite;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.session.jdbc.MySqlJdbcIndexedSessionRepositoryCustomizer;

/**
 * Deux requêtes simultanées d'une même session (par exemple une page et son rafraîchissement automatique)
 * pouvaient enregistrer le même attribut en même temps : la 2e échouait sur la clé primaire de
 * SPRING_SESSION_ATTRIBUTES (DuplicateKeyException). Avec MySQL, l'écriture devient
 * « INSERT ... ON DUPLICATE KEY UPDATE » : la dernière valeur gagne, sans erreur.
 */
@Configuration
public class SessionsMysql {

    @Bean
    MySqlJdbcIndexedSessionRepositoryCustomizer sessionsSansDoublon() {
        return new MySqlJdbcIndexedSessionRepositoryCustomizer();
    }
}
