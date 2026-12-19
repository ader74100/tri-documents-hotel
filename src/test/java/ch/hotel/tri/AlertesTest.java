package ch.hotel.tri;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.hotel.tri.suivi.Suivi;
import ch.hotel.tri.supervision.Alertes;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** Alerting : mesures métier pour Prometheus, lecture des règles d'alerte, page Alertes. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(FauxClaude.Config.class)
class AlertesTest {

    @Autowired MockMvc mvc;
    @Autowired Alertes alertes;
    @Autowired ObjectMapper json;
    @Autowired Suivi suivi;
    @Autowired io.micrometer.core.instrument.MeterRegistry registre;

    @Test
    void compteursCreesAZero() {
        for (String etape : Suivi.ETAPES) {
            assertThat(registre.find("bf_traitements").tags("etape", etape, "resultat", "erreur").counter()).isNotNull();
        }
    }

    @Test
    void mesuresMetierExposees() throws Exception {
        try {
            suivi.suivre("x.pdf", "tri par Claude", () -> { throw new IllegalStateException("panne"); }, r -> "ok");
        } catch (IllegalStateException attendu) {
            // l'erreur est comptée
        }
        // en test, l'export Prometheus est coupé par Spring Boot : on lit les mêmes mesures dans le registre
        assertThat(registre.find("bf_documents_a_verifier").gauge()).isNotNull();
        assertThat(registre.find("bf_pdf_en_attente").gauge()).isNotNull();
        assertThat(registre.find("bf_offres_expirant_7j").gauge()).isNotNull();
        assertThat(registre.find("bf_montant_a_verifier_chf").gauge().value()).isGreaterThanOrEqualTo(0);
        assertThat(registre.find("bf_traitements").tags("etape", "tri par Claude", "resultat", "erreur").counter().count())
                .isGreaterThanOrEqualTo(1);
    }

    @Test
    void reglesLuesDepuisPrometheus() throws Exception {
        String reponse = """
            {"status":"success","data":{"groups":[{"name":"Disponibilité","rules":[
              {"name":"ServiceIndisponible","query":"probe_success == 0","duration":120,"state":"firing","health":"ok",
               "labels":{"severite":"critique"},"annotations":{"resume":"{{ $labels.service }} ne répond plus"},
               "alerts":[{"state":"firing","activeAt":"2026-12-19T08:00:00Z","value":"0e+00",
                 "labels":{"service":"n8n"},"annotations":{"resume":"n8n ne répond plus","description":"depuis 2 minutes"}}]},
              {"name":"ServiceLent","query":"probe_duration_seconds > 3","duration":600,"state":"inactive","health":"ok",
               "labels":{"severite":"attention"},"annotations":{"resume":"lent"},"alerts":[]}]}]}}""";
        Method m = Alertes.class.getDeclaredMethod("analyser", com.fasterxml.jackson.databind.JsonNode.class);
        m.setAccessible(true);
        Alertes.Bilan b = (Alertes.Bilan) m.invoke(alertes, json.readTree(reponse));
        assertThat(b.declenchees()).isEqualTo(1);
        assertThat(b.ok()).isEqualTo(1);
        assertThat(b.actives()).hasSize(1);
        assertThat(b.actives().get(0).resume()).isEqualTo("n8n ne répond plus");
        assertThat(b.actives().get(0).valeur()).isEqualTo("0");
        assertThat(b.parGroupe()).containsKey("Disponibilité");
    }

    @Test
    void pageSansPrometheus() throws Exception {
        // en test, Prometheus n'existe pas : la page le dit au lieu de planter
        mvc.perform(get("/alertes")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Alertes Prometheus")))
                .andExpect(content().string(containsString("Prometheus est injoignable")));
    }
}
