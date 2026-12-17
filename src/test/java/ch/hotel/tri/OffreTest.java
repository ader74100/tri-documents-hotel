package ch.hotel.tri;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.hotel.tri.offre.ControleOffre;
import ch.hotel.tri.offre.LecteurOffre;
import ch.hotel.tri.generation.Generateur;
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

/** Étape 4 : lire les offres (Claude), contrôler (somme des lignes, validité), enregistrer les lignes. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(FauxClaude.Config.class)
class OffreTest {

    static Path dossier;

    @DynamicPropertySource
    static void proprietes(DynamicPropertyRegistry r) throws IOException {
        dossier = Files.createTempDirectory("offres");
        r.add("tri.dossier-documents", () -> dossier.toString());
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;

    private static byte[] exemple(String nom) throws IOException {
        return Files.readAllBytes(Path.of("src/test/resources/exemples", nom));
    }

    @BeforeEach
    void preparer() throws Exception {
        FauxClaude.forcer = null;
        FauxClaude.refuser = false;
        jdbc.sql("DELETE FROM lignes_offre").update();
        jdbc.sql("DELETE FROM documents").update();
        try (Stream<Path> s = Files.walk(dossier)) {
            for (Path p : s.sorted(java.util.Comparator.reverseOrder()).toList()) {
                if (!p.equals(dossier)) {
                    Files.delete(p);
                }
            }
        }
        try (Stream<Path> s = Files.list(Path.of("src/test/resources/exemples"))) {
            for (Path p : s.toList()) {
                Files.copy(p, dossier.resolve(p.getFileName()));
            }
        }
        mvc.perform(post("/boite-de-reception/trier"));
    }

    @Test
    void offresDesExemples() throws IOException {
        var lecteur = new LecteurOffre(new FauxClaude());
        LocalDate jour = LocalDate.of(2026, 12, 17);
        var o6 = lecteur.lire(exemple("06-offre-cuisine.pdf"));
        assertThat(o6.extraction().lignes()).hasSize(4);
        assertThat(o6.extraction().lignes().get(3).prix()).isEqualByComparingTo("-400");
        assertThat(o6.extraction().totalHt()).isEqualByComparingTo("10430");
        assertThat(o6.extraction().validite()).isEqualTo("31.01.2027");
        assertThat(ControleOffre.motifs(o6, jour)).isEmpty();
        var o7 = lecteur.lire(exemple("07-offre-informatique.pdf"));
        assertThat(o7.extraction().lignes()).hasSize(4);
        assertThat(ControleOffre.motifs(o7, jour)).isEmpty();
        assertThat(ControleOffre.motifs(o7, LocalDate.of(2027, 1, 5))).containsExactly("offre expirée le 31.12.2026");
    }

    @Test
    void lireLesOffresDepuisLeSite() throws Exception {
        mvc.perform(get("/offres")).andExpect(content().string(containsString("Lire les offres pas encore lues (2)")));
        mvc.perform(post("/offres/lire")).andExpect(flash().attribute("message",
                org.hamcrest.Matchers.startsWith("2 offre(s) lue(s)")));
        Map<String, Object> o6 = jdbc.sql("SELECT * FROM documents WHERE fichier = 'offres/06-offre-cuisine.pdf'")
                .query().singleRow();
        assertThat((BigDecimal) o6.get("montant_ht")).isEqualByComparingTo("10430");
        assertThat(o6.get("validite").toString()).isEqualTo("2027-01-31");
        assertThat(o6.get("statut")).isEqualTo("ok");
        long id = ((Number) o6.get("id")).longValue();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM lignes_offre WHERE document_id = :id").param("id", id)
                .query(Long.class).single()).isEqualTo(4);
        mvc.perform(get("/documents/" + id)).andExpect(content().string(containsString("Reprise de l")));
        mvc.perform(get("/offres")).andExpect(content().string(containsString("Toutes les offres sont lues")));
        assertThat(Files.readString(dossier.resolve("offres/06-offre-cuisine.json"))).contains("\"lecture\"");

        // relecture : les lignes sont remplacées, pas ajoutées
        mvc.perform(post("/documents/" + id + "/lire")).andExpect(flash().attribute("message", "Offre relue : ok."));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM lignes_offre WHERE document_id = :id").param("id", id)
                .query(Long.class).single()).isEqualTo(4);
    }

    @Test
    void apiPourN8n() throws Exception {
        long id = jdbc.sql("SELECT id FROM documents WHERE fichier = 'offres/06-offre-cuisine.pdf'").query(Long.class).single();
        mvc.perform(post("/api/offres/" + id + "/lire")).andExpect(status().isOk())
                .andExpect(jsonPath("$.statut").value("ok"))
                .andExpect(jsonPath("$.extraction.lignes.length()").value(4));
        long facture = jdbc.sql("SELECT id FROM documents WHERE fichier = 'factures/01-facture-laiterie.pdf'").query(Long.class).single();
        mvc.perform(post("/api/offres/" + facture + "/lire")).andExpect(status().isNotFound());
        FauxClaude.refuser = true;
        mvc.perform(post("/api/offres/" + id + "/lire")).andExpect(jsonPath("$.statut").value("à vérifier"));
    }

    @Test
    void offresGenereesAvecLeurPiege() throws Exception {
        var lecteur = new LecteurOffre(new FauxClaude());
        LocalDate jour = LocalDate.of(2026, 12, 17);
        int vues = 0;
        int reprises = 0;
        for (var d : new Generateur(new java.util.Random(5)).generer(60, jour)) {
            if (!d.typeAttendu().equals("offre")) {
                continue;
            }
            vues++;
            var l = lecteur.lire(d.pdf());
            var motifs = ControleOffre.motifs(l, jour);
            if (d.description().contains("expirée")) {
                assertThat(motifs).as(d.nom()).singleElement().asString().startsWith("offre expirée");
            } else {
                assertThat(motifs).as(d.nom() + " " + d.description()).isEmpty();
            }
            if (d.description().contains("reprise")) {
                reprises++;
                assertThat(l.extraction().lignes()).anyMatch(x -> x.prix().signum() < 0);
            }
        }
        assertThat(vues).isGreaterThan(10);
        assertThat(reprises).isGreaterThan(0);
    }
}
