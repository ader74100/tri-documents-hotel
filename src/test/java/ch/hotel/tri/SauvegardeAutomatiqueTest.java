package ch.hotel.tri;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.hotel.tri.sauvegarde.SauvegardeAutomatique;
import ch.hotel.tri.sauvegarde.Sauvegardes;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Sauvegarde automatique de 20h : fichier « auto-site-… », effacement après 3 jours, page Sauvegardes. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(FauxClaude.Config.class)
class SauvegardeAutomatiqueTest {

    static Path dossier;
    static final DateTimeFormatter F = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    @DynamicPropertySource
    static void proprietes(DynamicPropertyRegistry r) throws IOException {
        dossier = Files.createTempDirectory("sauv-auto");
        r.add("tri.dossier-sauvegardes", () -> dossier.toString());
        r.add("tri.dossier-documents", () -> {
            try {
                return Files.createTempDirectory("docs-auto").toString();
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    @Autowired Sauvegardes sauvegardes;
    @Autowired SauvegardeAutomatique auto;
    @Autowired MockMvc mvc;

    @Test
    void sauvegardeEtEffacementApres3Jours() throws Exception {
        String vieux = LocalDateTime.now().minusDays(5).format(F);
        String recent = LocalDateTime.now().minusDays(1).format(F);
        Files.writeString(dossier.resolve("base-" + vieux + ".sql"), "--");
        Files.writeString(dossier.resolve("auto-site-" + vieux + ".zip"), "x");
        Files.writeString(dossier.resolve("site-" + recent + ".zip"), "x");

        String r = auto.sauvegarder("test");

        assertThat(r).contains("auto-site-").contains("2 ancienne(s) effacée(s)");
        assertThat(Files.exists(dossier.resolve("base-" + vieux + ".sql"))).isFalse();       // manuelle de plus de 3 jours
        assertThat(Files.exists(dossier.resolve("auto-site-" + vieux + ".zip"))).isFalse();
        assertThat(Files.exists(dossier.resolve("site-" + recent + ".zip"))).isTrue();       // récente : gardée
        assertThat(sauvegardes.liste()).anyMatch(s -> s.automatique() && s.type().equals("site complet (automatique)"));
        // une sauvegarde automatique existe depuis le dernier 20h : pas de rattrapage
        assertThat(auto.prochaine().getHour()).isEqualTo(20);

        mvc.perform(get("/sauvegardes")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Sauvegarde automatique")))
                .andExpect(content().string(containsString("auto-site-")));
    }
}
