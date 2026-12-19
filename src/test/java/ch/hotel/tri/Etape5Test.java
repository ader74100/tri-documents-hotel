package ch.hotel.tri;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.hamcrest.Matchers.not;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Étape 5 : vérifier à la main, classer un document à trier, journal, tableau de bord. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(FauxClaude.Config.class)
class Etape5Test {

    static Path dossier;

    @DynamicPropertySource
    static void proprietes(DynamicPropertyRegistry r) throws IOException {
        dossier = Files.createTempDirectory("etape5");
        r.add("tri.dossier-documents", () -> dossier.toString());
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;

    @BeforeEach
    void preparer() throws Exception {
        FauxClaude.forcer = null;
        FauxClaude.refuser = false;
        jdbc.sql("DELETE FROM journal").update();
        jdbc.sql("DELETE FROM lignes_offre").update();
        jdbc.sql("DELETE FROM documents").update();
        try (Stream<Path> s = Files.walk(dossier)) {
            for (Path p : s.sorted(java.util.Comparator.reverseOrder()).toList()) {
                if (!p.equals(dossier)) {
                    Files.delete(p);
                }
            }
        }
    }

    private void deposerExemples(String... noms) throws IOException {
        for (String n : noms) {
            Files.copy(Path.of("src/test/resources/exemples", n), dossier.resolve(n));
        }
    }

    private long id(String fichier) {
        return jdbc.sql("SELECT id FROM documents WHERE fichier = :f").param("f", fichier).query(Long.class).single();
    }

    private java.util.List<String> evenements(long id) {
        return jdbc.sql("SELECT evenement FROM journal WHERE document_id = :d ORDER BY id").param("d", id).query(String.class).list();
    }

    @Test
    void verifierALaMain() throws Exception {
        deposerExemples("05-facture-menuiserie.pdf", "07-offre-informatique.pdf");
        mvc.perform(post("/boite-de-reception/trier"));
        mvc.perform(post("/factures/lire"));
        long id = id("factures/05-facture-menuiserie.pdf");
        assertThat(evenements(id)).containsExactly("reçu", "trié", "lu");
        mvc.perform(get("/")).andExpect(content().string(containsString("2&#39;954.35")))
                .andExpect(content().string(containsString("CHF de factures à vérifier")));
        mvc.perform(get("/documents/" + id)).andExpect(content().string(containsString("Marquer comme vérifié")))
                .andExpect(content().string(containsString("Agent « À vérifier »")))
                .andExpect(content().string(containsString("Préparer un e-mail au fournisseur")));

        mvc.perform(post("/documents/" + id + "/verifier").param("commentaire", "payé selon le QR"))
                .andExpect(redirectedUrl("/documents/" + id))
                .andExpect(flash().attribute("message", "Document marqué comme vérifié."));
        Map<String, Object> d = jdbc.sql("SELECT * FROM documents WHERE id = :id").param("id", id).query().singleRow();
        assertThat(d.get("statut")).isEqualTo("ok");
        assertThat(d.get("verifie_le")).isNotNull();
        assertThat(d.get("verifie_commentaire")).isEqualTo("payé selon le QR");
        assertThat(evenements(id)).containsExactly("reçu", "trié", "lu", "vérifié");
        mvc.perform(get("/documents/" + id)).andExpect(content().string(containsString("Vérifié à la main le")))
                .andExpect(content().string(containsString("payé selon le QR")))
                .andExpect(content().string(containsString("montant du QR")))
                .andExpect(content().string(not(containsString("Marquer comme vérifié"))));
        mvc.perform(get("/")).andExpect(content().string(containsString("0.00")));

        mvc.perform(post("/documents/" + id + "/verifier"))
                .andExpect(flash().attribute("message", "Ce document n'était pas à vérifier."));

        // une nouvelle lecture refait les contrôles et efface la vérification
        mvc.perform(post("/documents/" + id + "/lire"));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM documents WHERE id = :id AND verifie_le IS NULL").param("id", id).query(Long.class).single()).isEqualTo(1);
        mvc.perform(get("/historique")).andExpect(content().string(containsString("05-facture-menuiserie.pdf")))
                .andExpect(content().string(containsString("payé selon le QR")));
    }

    @Test
    void toutMarquerCommeVerifie() throws Exception {
        deposerExemples("04-facture-electricien.pdf", "05-facture-menuiserie.pdf", "01-facture-laiterie.pdf");
        mvc.perform(post("/boite-de-reception/trier"));
        mvc.perform(post("/factures/lire"));
        long n = jdbc.sql("SELECT COUNT(*) FROM documents WHERE statut = 'à vérifier'").query(Long.class).single();
        assertThat(n).isEqualTo(2);
        mvc.perform(get("/a-verifier")).andExpect(content().string(containsString("Tout marquer comme vérifié (2)")));
        mvc.perform(post("/a-verifier/tout-verifier"))
                .andExpect(redirectedUrl("/a-verifier"))
                .andExpect(flash().attribute("message", "2 document(s) marqué(s) comme vérifié(s)."));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM documents WHERE statut = 'à vérifier'").query(Long.class).single()).isZero();
        long id = id("factures/05-facture-menuiserie.pdf");
        assertThat(evenements(id)).endsWith("vérifié");
        mvc.perform(get("/documents/" + id)).andExpect(content().string(containsString("montant du QR")));
        mvc.perform(get("/a-verifier")).andExpect(content().string(not(containsString("Tout marquer comme vérifié"))));
    }

    @Test
    void classerUnDocumentATrier() throws Exception {
        deposerExemples("01-facture-laiterie.pdf");
        FauxClaude.forcer = "{\"categorie\":\"facture\",\"confiance\":0.55,\"raison\":\"scan peu lisible\"}";
        mvc.perform(post("/boite-de-reception/trier"));
        FauxClaude.forcer = null;
        long id = id("a_trier_a_la_main/01-facture-laiterie.pdf");
        mvc.perform(get("/documents/" + id)).andExpect(content().string(containsString("Classer ce document comme")));

        mvc.perform(post("/documents/" + id + "/classer").param("categorie", "facture"))
                .andExpect(flash().attribute("message", "Classé comme facture et lu par Claude : ok."));
        Map<String, Object> d = jdbc.sql("SELECT * FROM documents WHERE id = :id").param("id", id).query().singleRow();
        assertThat(d.get("type")).isEqualTo("facture");
        assertThat(d.get("fichier")).isEqualTo("factures/01-facture-laiterie.pdf");
        assertThat(d.get("statut")).isEqualTo("ok");
        assertThat(d.get("numero")).isEqualTo("LV-2026-0871");
        assertThat(Files.exists(dossier.resolve("factures/01-facture-laiterie.pdf"))).isTrue();
        assertThat(Files.exists(dossier.resolve("factures/01-facture-laiterie.json"))).isTrue();
        assertThat(Files.exists(dossier.resolve("a_trier_a_la_main/01-facture-laiterie.pdf"))).isFalse();
        assertThat(evenements(id)).containsExactly("reçu", "trié", "classé à la main", "lu");

        mvc.perform(post("/documents/" + id + "/classer").param("categorie", "offre"))
                .andExpect(flash().attribute("message", "ce document n'est pas à trier à la main"));
        mvc.perform(post("/documents/" + id + "/classer").param("categorie", "autre"))
                .andExpect(flash().attribute("message", "catégorie inconnue : autre"));
    }
}
