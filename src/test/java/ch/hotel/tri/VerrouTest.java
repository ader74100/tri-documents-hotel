package ch.hotel.tri;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.hotel.tri.securite.Utilisateurs;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import jakarta.servlet.http.Cookie;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Barre de gauche : bloquée tant que l'identifiant et le mot de passe n'ont pas été ressaisis. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "tri.administration.verrou=true")
@Import(FauxClaude.Config.class)
class VerrouTest {

    @Autowired MockMvc mvc;
    @Autowired Utilisateurs utilisateurs;

    @BeforeEach
    void compte() {
        utilisateurs.creerPremier("redah", "Verrou-test-2026", "Verrou-test-2026");
    }

    /** Spring Session garde la session en base : on suit son cookie d'une requête à l'autre. */
    private Cookie cookie;

    private ResultActions envoyer(MockHttpServletRequestBuilder r) throws Exception {
        if (cookie != null) {
            r.cookie(cookie);
        }
        return new Suivi(mvc.perform(r));
    }

    private final class Suivi implements ResultActions {
        private final ResultActions a;
        Suivi(ResultActions a) {
            this.a = a;
            Cookie c = a.andReturn().getResponse().getCookie("SESSION");
            if (c != null) {
                cookie = c;
            }
        }
        public ResultActions andExpect(org.springframework.test.web.servlet.ResultMatcher m) throws Exception { a.andExpect(m); return this; }
        public ResultActions andDo(org.springframework.test.web.servlet.ResultHandler h) throws Exception { a.andDo(h); return this; }
        public org.springframework.test.web.servlet.MvcResult andReturn() { return a.andReturn(); }
    }

    @Test
    void pagesDeGaucheBloqueesPuisDeverrouillees() throws Exception {
        
        envoyer(get("/technique").with(user("redah")))
                .andExpect(redirectedUrl("/administration/deverrouiller?suite=%2Ftechnique"));
        envoyer(get("/").with(user("redah"))).andExpect(status().isOk())
                .andExpect(content().string(containsString("sont verrouillés")))
                .andExpect(content().string(not(containsString("Dashboard documents"))));

        envoyer(post("/administration/deverrouiller").with(user("redah")).with(csrf())
                        .param("identifiant", "redah").param("motDePasse", "faux-mot-de-passe").param("suite", "/technique"))
                .andExpect(content().string(containsString("Identifiant ou mot de passe incorrect")));
        envoyer(get("/technique").with(user("redah")))
                .andExpect(redirectedUrl("/administration/deverrouiller?suite=%2Ftechnique"));

        envoyer(post("/administration/deverrouiller").with(user("redah")).with(csrf())
                        .param("identifiant", "redah").param("motDePasse", "Verrou-test-2026").param("suite", "/technique"))
                .andExpect(redirectedUrl("/technique"));
        envoyer(get("/technique").with(user("redah"))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Dashboard documents")));

        envoyer(post("/administration/verrouiller").with(user("redah")).with(csrf()))
                .andExpect(redirectedUrl("/"));
        envoyer(get("/technique").with(user("redah")))
                .andExpect(redirectedUrl("/administration/deverrouiller?suite=%2Ftechnique"));
    }

    @Test
    void suiteVersUnAutreSiteRefusee() throws Exception {
        
        envoyer(post("/administration/deverrouiller").with(user("redah")).with(csrf())
                        .param("identifiant", "redah").param("motDePasse", "Verrou-test-2026").param("suite", "//exemple.com/x"))
                .andExpect(redirectedUrl("/dashboards/documents"));
    }
}
