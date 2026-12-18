package ch.hotel.tri;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipInputStream;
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

/** Administration > Sauvegardes, Technique, Guide. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(FauxClaude.Config.class)
class SauvegardeTest {

    static Path documents;
    static Path sauvegardes;

    @DynamicPropertySource
    static void proprietes(DynamicPropertyRegistry r) throws IOException {
        documents = Files.createTempDirectory("docs");
        sauvegardes = Files.createTempDirectory("sauv");
        r.add("tri.dossier-documents", () -> documents.toString());
        r.add("tri.dossier-sauvegardes", () -> sauvegardes.toString());
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;

    @Test
    void sauvegarderLaBaseEtLeSite() throws Exception {
        Files.createDirectories(documents.resolve("factures"));
        Files.writeString(documents.resolve("factures/a.json"), "{\"x\": 1}");
        jdbc.sql("INSERT INTO journal (document_id, le, evenement, par, detail) VALUES (1, CURRENT_TIMESTAMP, 'test', 'vous', 'l''apostrophe')").update();

        mvc.perform(get("/sauvegardes")).andExpect(content().string(containsString("Aucune sauvegarde")));
        mvc.perform(post("/sauvegardes/base")).andExpect(redirectedUrl("/sauvegardes"));
        Thread.sleep(1100);   // horodatage à la seconde
        mvc.perform(post("/sauvegardes/site")).andExpect(redirectedUrl("/sauvegardes"));

        List<Path> fichiers;
        try (var s = Files.list(sauvegardes)) {
            fichiers = s.sorted().toList();
        }
        assertThat(fichiers).hasSize(2);
        String sql = Files.readString(fichiers.get(0));
        assertThat(sql).contains("CREATE TABLE IF NOT EXISTS documents").contains("INSERT INTO journal")
                .contains("'l''apostrophe'");

        String nomSite = fichiers.get(1).getFileName().toString();
        byte[] zip = mvc.perform(get("/sauvegardes/" + nomSite)).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString(nomSite)))
                .andReturn().getResponse().getContentAsByteArray();
        List<String> entrees = new ArrayList<>();
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (var e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
                entrees.add(e.getName());
            }
        }
        assertThat(entrees).contains("documents/factures/a.json", "LISEZMOI.txt").anyMatch(n -> n.startsWith("base-"));

        mvc.perform(get("/sauvegardes")).andExpect(content().string(containsString(nomSite)));
        mvc.perform(get("/sauvegardes/..%2F..%2Fetc%2Fpasswd")).andExpect(status().is4xxClientError());
        mvc.perform(get("/sauvegardes/base-20260101-000000.sql")).andExpect(status().isNotFound());
    }

    @Test
    void pagesTechniqueEtGuide() throws Exception {
        mvc.perform(get("/technique")).andExpect(status().isOk())
                .andExpect(content().string(containsString("PDFBox")))
                .andExpect(content().string(containsString("Grafana")));
        mvc.perform(get("/guide")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Au quotidien")));
    }

    @Test
    void methodologieEtSchema() throws Exception {
        mvc.perform(get("/methode")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Les 7 principes de la méthode")));
        mvc.perform(get("/base-de-donnees")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Schéma relationnel")))
                .andExpect(content().string(containsString("SPRING_SESSION_ATTRIBUTES")));
        mvc.perform(get("/brevet")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Ce qui rentre dans le cadre")));
    }
}
