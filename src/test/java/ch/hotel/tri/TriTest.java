package ch.hotel.tri;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.hotel.tri.tri.BoiteDeReception;
import ch.hotel.tri.tri.ResultatTri;
import ch.hotel.tri.tri.Trieur;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Étape 2 : trier les 8 exemples, les ranger dans les sous-dossiers et les enregistrer en base. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(FauxClaude.Config.class)
class TriTest {

    static Path dossier;

    @DynamicPropertySource
    static void proprietes(DynamicPropertyRegistry r) throws IOException {
        dossier = Files.createTempDirectory("documents");
        r.add("tri.dossier-documents", () -> dossier.toString());
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired Trieur trieur;
    @Autowired BoiteDeReception boite;

    @BeforeEach
    void preparer() throws IOException {
        FauxClaude.forcer = null;
        FauxClaude.refuser = false;
        jdbc.sql("DELETE FROM lignes_offre").update();
        jdbc.sql("DELETE FROM documents").update();
        vider(dossier);
        try (Stream<Path> s = Files.list(Path.of("src/test/resources/exemples"))) {
            for (Path p : s.toList()) {
                Files.copy(p, dossier.resolve(p.getFileName()));
            }
        }
    }

    @AfterEach
    void nettoyer() {
        FauxClaude.forcer = null;
        FauxClaude.refuser = false;
    }

    private static void vider(Path d) throws IOException {
        try (Stream<Path> s = Files.walk(d)) {
            for (Path p : s.sorted(java.util.Comparator.reverseOrder()).toList()) {
                if (!p.equals(d)) {
                    Files.delete(p);
                }
            }
        }
    }

    private static byte[] exemple(String nom) throws IOException {
        return Files.readAllBytes(Path.of("src/test/resources/exemples", nom));
    }

    @Test
    void trieEtRangeLesHuitExemples() throws Exception {
        mvc.perform(get("/boite-de-reception")).andExpect(status().isOk())
                .andExpect(content().string(containsString("8 PDF en attente")));
        mvc.perform(post("/boite-de-reception/trier")).andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("message", containsString("8 PDF trié(s) et rangé(s).")));

        Map<String, Long> parDossier;
        try (Stream<Path> s = Files.walk(dossier)) {
            parDossier = s.filter(p -> p.toString().endsWith(".pdf"))
                    .collect(Collectors.groupingBy(p -> dossier.relativize(p.getParent()).toString(), Collectors.counting()));
        }
        assertThat(parDossier).containsExactlyInAnyOrderEntriesOf(Map.of("factures", 5L, "offres", 2L, "courrier", 1L));
        assertThat(dossier.resolve("factures/03-rechnung-kaffee.json")).exists();
        assertThat(Files.readString(dossier.resolve("courrier/08-invitation-association.json"))).contains("\"categorie\" : \"courrier\"");

        List<Map<String, Object>> lignes = jdbc.sql("SELECT fichier, type, statut FROM documents ORDER BY fichier").query().listOfRows();
        assertThat(lignes).hasSize(8);
        assertThat(lignes.get(0)).containsEntry("fichier", "courrier/08-invitation-association.pdf").containsEntry("statut", "ok");
        assertThat(lignes.get(1)).containsEntry("type", "facture").containsEntry("statut", "à vérifier");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM documents WHERE provenance = 'dossier'").query(Long.class).single())
                .as("PDF copiés dans le dossier").isEqualTo(8);

        // Ouvrir le PDF d'un document le marque comme ouvert
        long id = jdbc.sql("SELECT id FROM documents WHERE fichier = 'factures/03-rechnung-kaffee.pdf'").query(Long.class).single();
        mvc.perform(get("/documents/" + id + "/pdf")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/pdf"));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM documents WHERE ouvert_le IS NOT NULL").query(Long.class).single()).isEqualTo(1);

        // Le menu « Factures » montre maintenant les 5 factures triées
        mvc.perform(get("/factures")).andExpect(content().string(containsString("03-rechnung-kaffee.pdf")));
    }

    @Test
    void migrationAjouteLesColonnesManquantes() throws Exception {
        jdbc.sql("ALTER TABLE documents DROP COLUMN provenance").update();
        new ch.hotel.tri.document.Migration(jdbc).run(null);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM documents WHERE provenance IS NULL").query(Long.class).single()).isZero();
    }

    @Test
    void confianceSousLeSeuil() throws IOException {
        FauxClaude.forcer = "{\"categorie\":\"facture\",\"confiance\":0.6,\"raison\":\"peut-être\"}";
        ResultatTri r = trieur.trier("x.pdf", exemple("01-facture-laiterie.pdf"));
        assertThat(r.categorie()).isEqualTo("à trier à la main");
        assertThat(r.motif()).isEqualTo("Claude n'est sûr qu'à 60 % (seuil 80 %)");
    }

    @Test
    void titreRechnungClasseEnFacture() throws IOException {
        FauxClaude.forcer = "{\"categorie\":\"incertain\",\"confiance\":0.4,\"raison\":\"document en allemand\"}";
        ResultatTri r = trieur.trier("x.pdf", exemple("03-rechnung-kaffee.pdf"));
        assertThat(r.categorie()).isEqualTo("facture");
        assertThat(r.motif()).isEqualTo("ok");
        assertThat(r.raison()).contains("titre « Rechnung » : classé en facture");
        // un rappel (Mahnung) n'est pas concerné, ni un document sans ce titre
        ResultatTri rappel = Trieur.titreFacture(new ResultatTri("y.pdf", "à trier à la main", "incertain", 0.3, "", "?", null),
                "Hotel\nRechnung Nr. 12 – Mahnung\n");
        assertThat(rappel.categorie()).isEqualTo("à trier à la main");
        ResultatTri sans = Trieur.titreFacture(new ResultatTri("z.pdf", "à trier à la main", "incertain", 0.3, "", "?", null),
                "Einladung\ngemäss Rechnung vom Mai\n");
        assertThat(sans.categorie()).isEqualTo("à trier à la main");
    }

    @Test
    void incertain() throws IOException {
        FauxClaude.forcer = "{\"categorie\":\"incertain\",\"confiance\":0.9,\"raison\":\"?\"}";
        assertThat(trieur.trier("x.pdf", exemple("08-invitation-association.pdf")).motif())
                .isEqualTo("Claude n'a pas pu trancher");
    }

    @Test
    void refusOuErreurApi() throws IOException {
        FauxClaude.refuser = true;
        ResultatTri r = trieur.trier("x.pdf", exemple("05-facture-menuiserie.pdf"));
        assertThat(r.categorie()).isEqualTo("à trier à la main");
        assertThat(r.motif()).contains("refusé");
    }

    @Test
    void pdfIllisible() {
        assertThat(trieur.trier("x.pdf", "pas un pdf".getBytes()).motif()).startsWith("PDF illisible");
    }

    @Test
    void deposerSansEcraser() throws Exception {
        vider(dossier);
        byte[] pdf = exemple("07-offre-informatique.pdf");
        MockMultipartFile f1 = new MockMultipartFile("fichiers", "offre.pdf", "application/pdf", pdf);
        MockMultipartFile f2 = new MockMultipartFile("fichiers", "offre.pdf", "application/pdf", pdf);
        MockMultipartFile txt = new MockMultipartFile("fichiers", "note.txt", "text/plain", "x".getBytes());
        mvc.perform(multipart("/boite-de-reception/deposer").file(f1).file(f2).file(txt))
                .andExpect(flash().attribute("message", "2 PDF déposé(s) dans la boîte de réception."));
        assertThat(dossier.resolve("offre.pdf")).exists();
        assertThat(dossier.resolve("offre (2).pdf")).exists();
        assertThat(dossier.resolve("note.txt")).doesNotExist();

        // Retrier un fichier du même nom ne l'écrase pas dans le sous-dossier
        boite.trierTout();
        assertThat(dossier.resolve("offres/offre.pdf")).exists();
        assertThat(dossier.resolve("offres/offre (2).pdf")).exists();
        assertThat(dossier.resolve("offres/offre.pdf.provenance.json")).doesNotExist();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM documents WHERE provenance = 'dépôt web'").query(Long.class).single())
                .isEqualTo(2);
    }
}
