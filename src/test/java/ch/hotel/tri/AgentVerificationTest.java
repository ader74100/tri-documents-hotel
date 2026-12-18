package ch.hotel.tri;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.hotel.tri.agents.AgentVerification;
import ch.hotel.tri.document.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** Agent « À vérifier » : propose, n'applique rien sans validation, refait les contrôles après application. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(FauxClaude.Config.class)
class AgentVerificationTest {

    @Autowired AgentVerification agent;
    @Autowired JdbcClient jdbc;
    @Autowired MockMvc mvc;

    @AfterEach
    void remettre() {
        FauxClaude.reponseAgent = null;
    }

    private long facture(String fichier) {
        jdbc.sql("""
                INSERT INTO documents (fichier, type, statut, motifs, fournisseur, date_document, numero, montant_ht, montant_tva,
                  montant_ttc, iban, reference, mis_a_jour_le)
                VALUES (:f, 'facture', 'à vérifier', '["montant absent du QR-facture : reporter le total à la main"]', 'Entreprise 77',
                  '2026-05-02', 'F-77', 100.00, 8.10, 108.10, 'CH4431999123000889012', '210000000003139471430009017', CURRENT_TIMESTAMP)""")
                .param("f", fichier).update();
        return jdbc.sql("SELECT id FROM documents WHERE fichier = :f").param("f", fichier).query(Long.class).single();
    }

    @Test
    void proposeSansRienModifierPuisAppliqueEtRecontrole() {
        long id = facture("agent-a.pdf");
        FauxClaude.reponseAgent = """
                {"diagnostic":"Le QR n'a pas de montant ; le total de la facture est 108.10.",
                 "corrections":[{"champ":"montant_qr","valeur":"108.10","justification":"total TTC de la facture"}],
                 "action":"corriger","confiance":0.9}""";
        var p = agent.proposer(id);
        assertThat(p.statut()).isEqualTo(AgentVerification.PROPOSEE);
        assertThat(p.corrections()).hasSize(1);
        assertThat(p.etapes()).anyMatch(e -> e.startsWith("lire_document"));
        // rien n'est encore modifié
        assertThat(jdbc.sql("SELECT statut FROM documents WHERE id = :id").param("id", id).query(String.class).single())
                .isEqualTo(Document.A_VERIFIER);

        assertThat(agent.appliquer(p.id())).isEqualTo(Document.OK);
        assertThat(jdbc.sql("SELECT montant_qr FROM documents WHERE id = :id").param("id", id).query(java.math.BigDecimal.class).single())
                .isEqualByComparingTo("108.10");
        assertThatThrownBy(() -> agent.appliquer(p.id())).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void champInconnuIgnoreEtRefus() {
        long id = facture("agent-b.pdf");
        FauxClaude.reponseAgent = """
                {"diagnostic":"Il manque le montant.","corrections":[{"champ":"statut","valeur":"ok","justification":"x"}],
                 "action":"contacter_fournisseur","confiance":0.4}""";
        var p = agent.proposer(id);
        assertThat(p.corrections()).isEmpty();
        assertThat(p.actionLisible()).isEqualTo("contacter le fournisseur");
        agent.refuser(p.id());
        assertThat(agent.propositions(id).get(0).statut()).isEqualTo(AgentVerification.REFUSEE);
        assertThat(jdbc.sql("SELECT statut FROM documents WHERE id = :id").param("id", id).query(String.class).single())
                .isEqualTo(Document.A_VERIFIER);
    }

    @Test
    void ficheAfficheLaProposition() throws Exception {
        long id = facture("agent-c.pdf");
        FauxClaude.reponseAgent = """
                {"diagnostic":"Diagnostic visible sur la fiche.","corrections":[],"action":"examiner_a_la_main","confiance":0.5}""";
        mvc.perform(post("/documents/" + id + "/agent-verification")).andExpect(status().is3xxRedirection());
        mvc.perform(get("/documents/" + id)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Diagnostic visible sur la fiche.")))
                .andExpect(content().string(containsString("Demander une proposition à l'agent")));
    }
}
