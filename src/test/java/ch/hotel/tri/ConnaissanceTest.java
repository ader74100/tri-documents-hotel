package ch.hotel.tri;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.hotel.tri.claude.Claude;
import ch.hotel.tri.connaissance.Connaissance;
import ch.hotel.tri.connaissance.ConnaissanceBase;
import ch.hotel.tri.connaissance.MemoireFournisseurs;
import ch.hotel.tri.connaissance.Regles;
import ch.hotel.tri.facture.LecteurFacture;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@org.springframework.test.context.ActiveProfiles("test")
@org.springframework.context.annotation.Import(FauxClaude.Config.class)
class ConnaissanceTest {

    @Autowired Regles regles;
    @Autowired MemoireFournisseurs memoire;
    @Autowired ConnaissanceBase connaissance;
    @Autowired JdbcClient jdbc;
    @Autowired MockMvc mvc;

    @BeforeEach
    void vider() {
        jdbc.sql("DELETE FROM regles").update();
        jdbc.sql("DELETE FROM documents WHERE fichier LIKE 'memoire-%'").update();
    }

    private void facture(String fichier, String fournisseur, String iban, String statut, boolean verifiee) {
        jdbc.sql("""
                INSERT INTO documents (fichier, type, statut, motifs, fournisseur, date_document, numero, montant_ht,
                  montant_tva, montant_ttc, iban, mis_a_jour_le, verifie_le)
                VALUES (:f, 'facture', :s, '[]', :fo, :d, 'F-001', 100.00, 8.10, 108.10, :iban, :maj, :v)""")
                .param("f", fichier).param("s", statut).param("fo", fournisseur).param("d", LocalDate.of(2026, 12, 1))
                .param("iban", iban).param("maj", LocalDateTime.now()).param("v", verifiee ? LocalDateTime.now() : null)
                .update();
    }

    @Test
    void reglesActivesSelonLaPortee() {
        regles.ajouter("Règle pour tout", Regles.TOUT);
        long f = regles.ajouter("Règle factures", Connaissance.FACTURE);
        regles.ajouter("Règle tri", Connaissance.TRI);
        assertThat(regles.actives(Connaissance.FACTURE)).containsExactly("Règle pour tout", "Règle factures");
        regles.activer(f, false);
        assertThat(regles.actives(Connaissance.FACTURE)).containsExactly("Règle pour tout");
        assertThat(regles.toutes()).hasSize(3);
    }

    @Test
    void memoireParIbanPuisParNom() {
        facture("memoire-1.pdf", "Entreprise 7 SA", "CH4431999123000889012", "ok", false);
        facture("memoire-2.pdf", "Entreprise 7 SA", "CH4431999123000889012", "ok", true);
        facture("memoire-3.pdf", "Entreprise 9", "CH9300762011623852957", "a_verifier", false);

        var parIban = memoire.exemples(Connaissance.FACTURE, "CH44 3199 9123 0008 8901 2", null);
        assertThat(parIban).hasSize(2);
        assertThat(parIban.get(0).verifieLe()).isNotNull();

        var parNom = memoire.exemples(Connaissance.FACTURE, null, "Facture\nEntreprise 7 SA\nRoute 1");
        assertThat(parNom).hasSize(2);
        // un document « à vérifier » n'entre pas en mémoire
        assertThat(memoire.exemples(Connaissance.FACTURE, "CH9300762011623852957", "Entreprise 9")).isEmpty();
    }

    @Test
    void reglesEtMemoireEnvoyeesAClaude() throws Exception {
        regles.ajouter("Le fournisseur s'écrit toujours sans « SA ».", Connaissance.FACTURE);
        facture("memoire-1.pdf", "Entreprise 7 SA", null, "ok", true);
        AtomicReference<String> envoye = new AtomicReference<>();
        Claude espion = new Claude() {
            @Override
            public String json(String consigne, byte[] pdf, Map<String, Object> schema, String effort, long maxTokens) {
                envoye.set(consigne);
                return "{\"fournisseur\":\"Entreprise 7\",\"date\":\"02.12.2026\",\"numero\":\"F-002\","
                        + "\"montant_ht\":10,\"montant_tva\":0.81,\"montant_ttc\":10.81}";
            }

            @Override
            public boolean configure() {
                return true;
            }
        };
        byte[] pdf = getClass().getResourceAsStream("/exemples/01-facture-laiterie.pdf").readAllBytes();
        // le texte du PDF ne contient pas « Entreprise 7 » : seule la règle est envoyée
        var l = new LecteurFacture(espion, connaissance).lire(pdf);
        assertThat(envoye.get()).contains("Règles de la maison").contains("sans « SA »").doesNotContain("Mémoire :");
        assertThat(l.connaissance()).isEqualTo("1 règle de la maison");

        var c = connaissance.pour(Connaissance.FACTURE, null, "Rechnung Entreprise 7 SA");
        assertThat(c.texte()).contains("Mémoire :").contains("« Entreprise 7 SA »").contains("vérifié à la main");
        assertThat(c.resume()).isEqualTo("1 règle de la maison, mémoire : 1 document validé de Entreprise 7 SA");
    }

    @Test
    void pageRegles() throws Exception {
        mvc.perform(post("/regles").param("texte", "Un Lieferschein est du courrier.").param("portee", "tri"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(get("/regles"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Un Lieferschein est du courrier.")))
                .andExpect(content().string(containsString("Tri des documents")));
        assertThat(regles.actives(Connaissance.TRI)).containsExactly("Un Lieferschein est du courrier.");
    }
}
