package ch.hotel.tri;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import ch.hotel.tri.suivi.Suivi;
import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** Automatisation > Suivi en direct. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(FauxClaude.Config.class)
class SuiviTest {

    @Autowired Suivi suivi;
    @Autowired MockMvc mvc;

    @Test
    void fichierEnCoursPuisTermine() throws Exception {
        CountDownLatch commence = new CountDownLatch(1);
        CountDownLatch fini = new CountDownLatch(1);
        Thread t = new Thread(() -> {
            try {
                suivi.suivre("07-facture-test.pdf", "tri par Claude", () -> {
            commence.countDown();
            fini.await();
            return "facture";
        }, r -> r + " → factures/07-facture-test.pdf");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        t.start();
        commence.await();
        mvc.perform(get("/suivi/etat"))
                .andExpect(jsonPath("$.enCours[0].fichier").value("07-facture-test.pdf"))
                .andExpect(jsonPath("$.enCours[0].etape").value("tri par Claude"));
        fini.countDown();
        t.join();
        assertThat(suivi.enCours()).isEmpty();
        assertThat(suivi.termines().get(0).resultat()).isEqualTo("facture → factures/07-facture-test.pdf");
        mvc.perform(get("/suivi")).andExpect(content().string(containsString("07-facture-test.pdf")));
    }

    @Test
    void erreurNoteeDansLeSuivi() {
        assertThatThrownBy(() -> suivi.suivre("casse.pdf", "lecture de la facture (QR + Claude)",
                () -> { throw new IOException("PDF illisible"); }, r -> "")).isInstanceOf(IOException.class);
        var d = suivi.termines().get(0);
        assertThat(d.fichier()).isEqualTo("casse.pdf");
        assertThat(d.erreur()).isTrue();
        assertThat(d.resultat()).isEqualTo("erreur : PDF illisible");
    }
}
