package ch.hotel.tri;

import ch.hotel.tri.claude.Claude;
import ch.hotel.tri.claude.ClaudeException;
import java.util.Map;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Faux Claude pour les tests : répond comme Claude sur les 8 exemples, sans appel réseau. */
public class FauxClaude implements Claude {

    public static volatile String forcer;   // réponse imposée (null = réponse selon le texte)
    public static volatile boolean refuser;

    @Override
    public String json(String consigne, byte[] pdf, Map<String, Object> schema, String effort, long maxTokens) {
        if (refuser) {
            throw new ClaudeException("Claude a refusé de traiter ce document");
        }
        if (forcer != null) {
            return forcer;
        }
        String t = consigne.substring(consigne.indexOf("Texte du document :")).toLowerCase();
        if (t.contains("offre") || t.contains("devis")) {
            return "{\"categorie\":\"offre\",\"confiance\":0.96,\"raison\":\"proposition de prix avec validité\"}";
        }
        if (t.contains("rechnung") || t.contains("facture n")) {
            return "{\"categorie\":\"facture\",\"confiance\":0.98,\"raison\":\"demande de paiement avec QR\"}";
        }
        return "{\"categorie\":\"courrier\",\"confiance\":0.93,\"raison\":\"invitation\"}";
    }

    @Override
    public boolean configure() {
        return true;
    }

    @TestConfiguration
    public static class Config {
        @Bean
        @Primary
        Claude fauxClaude() {
            return new FauxClaude();
        }
    }
}
