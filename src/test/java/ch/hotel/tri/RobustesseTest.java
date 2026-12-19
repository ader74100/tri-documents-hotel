package ch.hotel.tri;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** Page d'erreur qui s'affiche vraiment, et sessions qui supportent deux requêtes en même temps. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RobustesseTest {

    @Autowired MockMvc mvc;
    @SuppressWarnings({"rawtypes"})
    @Autowired SessionRepository sessions;

    @Test
    void laPageDErreurSAffiche() throws Exception {
        for (int code : new int[] {500, 404, 403}) {
            String html = mvc.perform(get("/error").with(user("redah"))
                            .requestAttr("jakarta.servlet.error.status_code", code)
                            .accept(MediaType.TEXT_HTML))
                    .andReturn().getResponse().getContentAsString();
            assertThat(html).contains("Code " + code);
            if (code == 500) assertThat(html).contains("Une erreur est survenue");
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void deuxRequetesSimultaneesNeProvoquentPasDeDoublon() {
        Session s = sessions.createSession();
        sessions.save(s);
        // deux requêtes chargent la même session puis ajoutent le même attribut
        Session a = (Session) sessions.findById(s.getId());
        Session b = (Session) sessions.findById(s.getId());
        a.setAttribute("verrou", "a");
        b.setAttribute("verrou", "b");
        sessions.save(a);
        sessions.save(b);
        assertThat(((Session) sessions.findById(s.getId())).<String>getAttribute("verrou")).isEqualTo("b");
        sessions.deleteById(s.getId());
    }
}
