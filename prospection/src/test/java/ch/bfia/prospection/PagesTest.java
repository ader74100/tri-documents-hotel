package ch.bfia.prospection;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PagesTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;

    @BeforeEach
    void vider() {
        jdbc.sql("DELETE FROM prospects").update();
        jdbc.sql("DELETE FROM ne_plus_contacter").update();
    }

    @Test
    void connexionObligatoire() throws Exception {
        mvc.perform(get("/")).andExpect(status().is3xxRedirection()).andExpect(redirectedUrlPattern("**/connexion"));
        mvc.perform(get("/connexion")).andExpect(status().isOk()).andExpect(content().string(containsString("Se connecter")));
    }

    @Test
    void seConnecterAvecLeCompteDuEnv() throws Exception {
        mvc.perform(post("/connexion").param("username", "redah").param("password", "mot-de-passe-de-test").with(csrf()))
                .andExpect(redirectedUrl("/"));
        mvc.perform(post("/connexion").param("username", "redah").param("password", "faux").with(csrf()))
                .andExpect(redirectedUrl("/connexion?erreur"));
    }

    @Test
    void ajouterPuisStopDepuisLaPage() throws Exception {
        mvc.perform(post("/prospects").with(user("redah")).with(csrf())
                        .param("nom", "Hôtel des Cimes").param("site", "hotel-cimes.ch").param("restaurant", "oui"))
                .andExpect(redirectedUrl("/")).andExpect(flash().attribute("message", containsString("ajouté")));
        mvc.perform(get("/").with(user("redah"))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Hôtel des Cimes")))
                .andExpect(content().string(containsString("aucun e-mail ne part sans votre clic")));
        long id = jdbc.sql("SELECT id FROM prospects").query(Long.class).single();
        mvc.perform(post("/prospects/" + id + "/ne-plus-contacter").with(user("redah")).with(csrf()))
                .andExpect(flash().attribute("message", containsString("pour toujours")));
        mvc.perform(get("/").with(user("redah")))
                .andExpect(content().string(containsString("hotel-cimes.ch")))
                .andExpect(content().string(containsString("Aucun hôtel pour l")));
    }

    @Test
    void sansJetonCsrfRefuse() throws Exception {
        mvc.perform(post("/prospects").with(user("redah")).param("nom", "X")).andExpect(status().isForbidden());
    }

    @Test
    void importDepuisLaPage() throws Exception {
        var f = new MockMultipartFile("fichier", "h.csv", "text/csv",
                "nom,ville\nHôtel A,Sion\nHôtel A,Sion\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        mvc.perform(multipart("/import").file(f).with(user("redah")).with(csrf()))
                .andExpect(flash().attribute("message", "1 hôtel(s) ajouté(s), 1 ignoré(s), 0 en erreur."));
    }
}
