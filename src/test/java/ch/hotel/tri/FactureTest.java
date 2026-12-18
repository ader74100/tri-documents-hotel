package ch.hotel.tri;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.hotel.tri.facture.LecteurFacture;
import ch.hotel.tri.facture.LecteurQr;
import ch.hotel.tri.facture.QrFacture;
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

/** Étape 3 : lire les factures (QR sans IA + Claude), contrôler, enregistrer. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(FauxClaude.Config.class)
class FactureTest {

    static Path dossier;

    @DynamicPropertySource
    static void proprietes(DynamicPropertyRegistry r) throws IOException {
        dossier = Files.createTempDirectory("factures");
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

    private String motifs(String fichier) {
        return String.join(" ; ", jdbc.sql("SELECT id FROM documents WHERE fichier = :f").param("f", fichier)
                .query(Long.class).optional().flatMap(id -> repo.parId(id)).orElseThrow().motifs());
    }

    @Autowired ch.hotel.tri.document.DocumentRepository repo;

    @Test
    void qrDesExemplesLuSansIa() throws IOException {
        QrFacture q1 = LecteurQr.lire(exemple("01-facture-laiterie.pdf")).flatMap(QrFacture::depuisTexte).orElseThrow();
        assertThat(q1.iban()).isEqualTo("CH1900765000112233445");
        assertThat(q1.montant()).isEqualByComparingTo("1568.95");
        assertThat(q1.reference()).startsWith("RF89");
        QrFacture q4 = LecteurQr.lire(exemple("04-facture-electricien.pdf")).flatMap(QrFacture::depuisTexte).orElseThrow();
        assertThat(q4.montant()).isNull();
        assertThat(LecteurQr.lire(exemple("08-invitation-association.pdf"))).isEmpty();
    }

    @Test
    void lireLesFacturesDesExemples() throws Exception {
        mvc.perform(get("/factures")).andExpect(content().string(containsString("Lire les factures pas encore lues (5)")));
        mvc.perform(post("/factures/lire"))
                .andExpect(flash().attribute("message", "5 facture(s) lue(s) : 3 ok, 2 à vérifier."));

        Map<String, Object> f5 = jdbc.sql("SELECT * FROM documents WHERE fichier = 'factures/05-facture-menuiserie.pdf'")
                .query().singleRow();
        assertThat(f5.get("statut")).isEqualTo("à vérifier");
        assertThat(motifs("factures/05-facture-menuiserie.pdf")).contains("montant du QR (2'932.65)").contains("2'954.35");
        assertThat((BigDecimal) f5.get("montant_ttc")).isEqualByComparingTo("2954.35");
        assertThat((BigDecimal) f5.get("montant_qr")).isEqualByComparingTo("2932.65");
        assertThat(f5.get("numero")).isEqualTo("MB-1207");
        assertThat(f5.get("date_document").toString()).isEqualTo("2026-12-07");

        Map<String, Object> f4 = jdbc.sql("SELECT * FROM documents WHERE fichier = 'factures/04-facture-electricien.pdf'")
                .query().singleRow();
        assertThat(motifs("factures/04-facture-electricien.pdf")).contains("montant absent du QR-facture");

        assertThat(jdbc.sql("SELECT COUNT(*) FROM documents WHERE type = 'facture' AND statut = 'ok'")
                .query(Long.class).single()).isEqualTo(3);
        assertThat(Files.readString(dossier.resolve("factures/01-facture-laiterie.json"))).contains("\"lecture\"");
        mvc.perform(get("/factures")).andExpect(content().string(containsString("Toutes les factures sont lues")));
    }

    @Test
    void apiPourN8nEtRelecture() throws Exception {
        long id = jdbc.sql("SELECT id FROM documents WHERE fichier = 'factures/03-rechnung-kaffee.pdf'").query(Long.class).single();
        mvc.perform(post("/api/factures/" + id + "/lire")).andExpect(status().isOk())
                .andExpect(jsonPath("$.statut").value("ok"))
                .andExpect(jsonPath("$.qr.iban").exists())
                .andExpect(jsonPath("$.extraction.numero").exists());
        long courrier = jdbc.sql("SELECT id FROM documents WHERE type = 'courrier'").query(Long.class).single();
        mvc.perform(post("/api/factures/" + courrier + "/lire")).andExpect(status().isNotFound());

        FauxClaude.refuser = true;
        mvc.perform(post("/documents/" + id + "/lire")).andExpect(flash().attribute("message", "Facture relue : à vérifier."));
        assertThat(jdbc.sql("SELECT motifs FROM documents WHERE id = :id").param("id", id).query(String.class).single())
                .contains("extraction impossible");
    }

    @Test
    void facturesGenereesAvecLeurPiege() throws Exception {
        var lecteur = new LecteurFacture(new FauxClaude());
        int vues = 0;
        for (var d : new Generateur(new java.util.Random(3)).generer(40, LocalDate.of(2026, 12, 17))) {
            if (!d.typeAttendu().equals("facture")) {
                continue;
            }
            vues++;
            var motifs = ch.hotel.tri.facture.ControleFacture.motifs(lecteur.lire(d.pdf()));
            if (d.description().startsWith("facture, QR sans montant")) {
                assertThat(motifs).as(d.nom()).anyMatch(m -> m.startsWith("montant absent"));
            } else if (d.description().startsWith("facture, montant du QR")) {
                assertThat(motifs).as(d.nom()).anyMatch(m -> m.startsWith("montant du QR"));
            } else {
                assertThat(motifs).as(d.nom() + " " + d.description()).isEmpty();
            }
        }
        assertThat(vues).isGreaterThan(10);
    }
}
