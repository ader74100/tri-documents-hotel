package ch.hotel.tri;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.hotel.tri.mcp.OutilsDocuments;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** Serveur MCP : jeton obligatoire, outils en lecture seule. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(FauxClaude.Config.class)
class McpTest {

    @Autowired MockMvc mvc;
    @Autowired OutilsDocuments outils;
    @Autowired JdbcClient jdbc;

    @Test
    void sansJetonRefuse() throws Exception {
        String init = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{}}";
        mvc.perform(post("/mcp").contentType(MediaType.APPLICATION_JSON).content(init)).andExpect(status().is4xxClientError());
        mvc.perform(post("/mcp").header("X-Api-Jeton", "mauvais").contentType(MediaType.APPLICATION_JSON).content(init))
                .andExpect(status().is4xxClientError());
        // le jeton de l'API n8n n'ouvre pas le serveur MCP
        mvc.perform(post("/mcp").header("X-Api-Jeton", "jeton-test").contentType(MediaType.APPLICATION_JSON).content(init))
                .andExpect(status().is4xxClientError());
    }

    @Test
    void outilsLisentLaBase() {
        jdbc.sql("""
                INSERT INTO documents (fichier, type, statut, motifs, fournisseur, date_document, montant_ht, montant_tva, montant_ttc, mis_a_jour_le)
                VALUES ('mcp-a.pdf', 'facture', 'ok', '[]', 'Entreprise 91', '2026-03-01', 100, 8.10, 108.10, CURRENT_TIMESTAMP),
                       ('mcp-b.pdf', 'facture', 'à vérifier', '["QR sans montant"]', 'Entreprise 91', '2026-04-01', 200, 16.20, 216.20, CURRENT_TIMESTAMP)
                """).update();
        assertThat(outils.rechercherDocuments(null, "facture", null, "entreprise 91", null, null, null)).hasSize(2);
        assertThat(outils.rechercherDocuments("mcp-b", null, null, null, null, null, null)).hasSize(1);
        assertThat(outils.rechercherDocuments(null, null, null, "entreprise 91", "2026-03-15", null, null)).hasSize(1);
        var totaux = outils.totauxParFournisseur(null, "2026-01-01", "2026-12-31");
        var e91 = totaux.stream().filter(r -> "Entreprise 91".equals(r.get("fournisseur"))).findFirst().orElseThrow();
        assertThat(((Number) e91.get("nombre")).intValue()).isEqualTo(2);
        assertThat(((Number) e91.get("total_ttc")).doubleValue()).isEqualTo(324.30);
        assertThat(outils.documentsAVerifier(null)).anyMatch(r -> "mcp-b.pdf".equals(r.get("fichier")));
        assertThat(outils.rechercherDocuments("mcp-", null, "a_verifier", null, null, null, null)).hasSize(1);
        assertThat(outils.rechercherDocuments("mcp-", null, "à vérifier", null, null, null, null)).hasSize(1);
        int id = jdbc.sql("SELECT id FROM documents WHERE fichier = 'mcp-b.pdf'").query(Integer.class).single();
        assertThat(outils.lireDocument(id)).containsKeys("motifs", "lignes_offre", "historique");
        assertThat(outils.lireDocument(999999)).containsKey("erreur");
    }
}
