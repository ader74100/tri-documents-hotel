package ch.hotel.tri;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.hotel.tri.agents.AgentCourriel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

/** Agent courriel : brouillon sans envoi, envoi seulement après validation, adresse contrôlée. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(FauxClaude.Config.class)
class AgentCourrielTest {

    @RegisterExtension
    static com.icegreen.greenmail.junit5.GreenMailExtension mail =
            new com.icegreen.greenmail.junit5.GreenMailExtension(com.icegreen.greenmail.util.ServerSetupTest.SMTP_IMAP)
                    .withConfiguration(com.icegreen.greenmail.configuration.GreenMailConfiguration.aConfig()
                            .withUser("documents@bf-ia-les-creas.local", "documents", "secret"));

    @Autowired AgentCourriel agent;
    @Autowired JdbcClient jdbc;

    @AfterEach
    void remettre() {
        FauxClaude.reponseAgent = null;
    }

    private long facture(String fichier) {
        jdbc.sql("""
                INSERT INTO documents (fichier, type, statut, motifs, fournisseur, numero, montant_ttc, mis_a_jour_le)
                VALUES (:f, 'facture', 'à vérifier', '["montant absent du QR-facture : reporter le total à la main"]',
                  'Entreprise 78', 'F-78', 108.10, CURRENT_TIMESTAMP)""").param("f", fichier).update();
        return jdbc.sql("SELECT id FROM documents WHERE fichier = :f").param("f", fichier).query(Long.class).single();
    }

    @Test
    void brouillonPuisEnvoiApresValidation() throws Exception {
        long id = facture("courriel-a.pdf");
        FauxClaude.reponseAgent = """
                {"objet":"Facture F-78 : montant du QR manquant","corps":"Bonjour,\\nmerci de nous renvoyer la facture F-78 avec le montant dans le QR.\\nComptabilité – BF IA Les Creas"}""";
        var b = agent.rediger(id);
        assertThat(b.statut()).isEqualTo(AgentCourriel.BROUILLON);
        assertThat(b.destinataire()).isNull();   // aucune adresse connue : rien n'est inventé
        assertThat(mail.getReceivedMessages()).isEmpty();   // rien n'est envoyé sans clic

        assertThatThrownBy(() -> agent.envoyer(b.id(), "pas une adresse", b.objet(), b.corps()))
                .isInstanceOf(IllegalArgumentException.class);
        agent.envoyer(b.id(), "compta@entreprise78.test", b.objet(), b.corps() + "\nAjout à la main.");
        assertThat(mail.getReceivedMessages()).hasSize(1);
        assertThat(mail.getReceivedMessages()[0].getSubject()).isEqualTo("Facture F-78 : montant du QR manquant");
        assertThat(agent.brouillons(id).get(0).statut()).isEqualTo(AgentCourriel.ENVOYE);
        assertThat(agent.brouillons(id).get(0).corps()).endsWith("Ajout à la main.");
        assertThatThrownBy(() -> agent.envoyer(b.id(), "compta@entreprise78.test", "x", "y"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void abandon() {
        long id = facture("courriel-b.pdf");
        FauxClaude.reponseAgent = "{\"objet\":\"Objet\",\"corps\":\"Texte\"}";
        var b = agent.rediger(id);
        agent.abandonner(b.id());
        assertThat(agent.brouillons(id).get(0).statut()).isEqualTo(AgentCourriel.ABANDONNE);
    }
}
