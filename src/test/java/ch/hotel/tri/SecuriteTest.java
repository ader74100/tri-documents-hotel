package ch.hotel.tri;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.hotel.tri.securite.Utilisateurs;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** Sécurité : installation, connexion, CSRF, jeton de l'API, en-têtes. Sans les raccourcis des autres tests. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SecuriteTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired Utilisateurs utilisateurs;

    @BeforeEach
    void vider() {
        jdbc.sql("DELETE FROM utilisateurs").update();
        utilisateurs.rafraichir();
    }

    private void creerCompte() throws Exception {
        mvc.perform(post("/installation").with(csrf()).param("identifiant", "redah")
                        .param("motDePasse", "Melezes-2026!").param("confirmation", "Melezes-2026!"))
                .andExpect(redirectedUrl("/connexion"));
    }

    @Test
    void sansCompteToutMeneALInstallation() throws Exception {
        mvc.perform(get("/")).andExpect(redirectedUrl("/installation"));
        mvc.perform(get("/factures")).andExpect(redirectedUrl("/installation"));
        mvc.perform(get("/installation")).andExpect(status().isOk()).andExpect(content().string(containsString("Créer le compte")));
        mvc.perform(post("/installation").param("identifiant", "redah").param("motDePasse", "Melezes-2026!")
                .param("confirmation", "Melezes-2026!")).andExpect(redirectedUrl("/connexion?expiree"));   // sans jeton CSRF
        mvc.perform(post("/installation").with(csrf()).param("identifiant", "redah").param("motDePasse", "court")
                .param("confirmation", "court")).andExpect(content().string(containsString("au moins 10 caractères")));
        creerCompte();
        // une seconde installation est refusée
        mvc.perform(get("/installation")).andExpect(redirectedUrl("/connexion"));
        mvc.perform(post("/installation").with(csrf()).param("identifiant", "pirate").param("motDePasse", "Pirate-2026!!")
                .param("confirmation", "Pirate-2026!!")).andExpect(redirectedUrl("/connexion"));
        org.assertj.core.api.Assertions.assertThat(jdbc.sql("SELECT COUNT(*) FROM utilisateurs").query(Long.class).single()).isEqualTo(1);
        org.assertj.core.api.Assertions.assertThat(jdbc.sql("SELECT mot_de_passe FROM utilisateurs").query(String.class).single())
                .startsWith("$2").doesNotContain("Melezes");
    }

    @Test
    void connexionObligatoire() throws Exception {
        creerCompte();
        mvc.perform(get("/")).andExpect(redirectedUrl("http://localhost/connexion"));
        mvc.perform(formLogin("/connexion").user("redah").password("faux-mot-de-passe")).andExpect(redirectedUrl("/connexion?erreur"));
        mvc.perform(formLogin("/connexion").user("redah").password("Melezes-2026!")).andExpect(redirectedUrl("/"));
        mvc.perform(get("/").with(user("redah"))).andExpect(status().isOk())
                .andExpect(header().string("Content-Security-Policy", containsString("frame-src http://localhost:3000")))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().string(containsString("Déconnexion")));
        // formulaire sans jeton CSRF : refusé, même connecté
        mvc.perform(post("/documents/marquer-lus").with(user("redah"))).andExpect(redirectedUrl("/connexion?expiree"));
    }

    @Test
    void apiProtegeeParJeton() throws Exception {
        creerCompte();
        mvc.perform(get("/api/en-attente")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/en-attente").header("X-Api-Jeton", "mauvais")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/en-attente").with(user("redah"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/en-attente").header("X-Api-Jeton", "jeton-test")).andExpect(status().isOk());
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }
}
