package ch.hotel.tri;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** Le site sur une base H2 remplie comme la base V2 de l'hôtel (8 documents, dont 1 retiré). */
@SpringBootTest
@AutoConfigureMockMvc
@org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability
@ActiveProfiles("test")
@org.springframework.context.annotation.Import(FauxClaude.Config.class)
class PagesTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;

    @BeforeEach
    void donnees() {
        jdbc.sql("DELETE FROM lignes_offre").update();
        jdbc.sql("DELETE FROM documents").update();
        facture(1, "01-facture-laiterie.pdf", "Laiterie du Val-d'Illiez SA", "2026-12-01", "LV-2026-0871", "1451.40", "117.56", "1568.95", "1568.95", "ok", "[]");
        facture(4, "04-facture-electricien.pdf", "Électricité Gex-Collet Sàrl", "2026-12-03", "2026/118", "2418.40", "195.89", "2614.30", null, "à vérifier",
                "[\"montant absent du QR-facture : reporter le total à la main\"]");
        facture(5, "05-facture-menuiserie.pdf", "Menuiserie Berthoud & Fils SA", "2026-12-07", "MB-1207", "2733.00", "221.37", "2954.35", "2932.65", "à vérifier",
                "[\"montant du QR (2'932.65) ≠ total de la facture (2'954.35)\"]");
        jdbc.sql("""
                INSERT INTO documents (id, fichier, type, statut, motifs, fournisseur, date_document, validite, montant_ht, cree_le, mis_a_jour_le)
                VALUES (7, 'offres/07-offre-informatique.pdf', 'offre', 'ok', '[]', 'Alpinfo Sàrl', DATE '2026-12-08', DATE '2026-12-31', 6298.00, NOW(), NOW())""").update();
        jdbc.sql("INSERT INTO lignes_offre (document_id, position, designation, quantite, prix) VALUES (7, 1, 'Licence logiciel de réservation, 12 mois', 1, 2400.00)").update();
        jdbc.sql("INSERT INTO lignes_offre (document_id, position, designation, quantite, prix) VALUES (7, 2, 'Paramétrage et reprise des données', 16, 2240.00)").update();
        jdbc.sql("""
                INSERT INTO documents (id, fichier, type, statut, motifs, date_reception, cree_le, mis_a_jour_le)
                VALUES (8, 'courrier/08-invitation-association.pdf', 'courrier', 'ok', '[]', DATE '2026-12-16', NOW(), NOW())""").update();
        jdbc.sql("""
                INSERT INTO documents (id, fichier, type, statut, motifs, fournisseur, montant_ht, cree_le, mis_a_jour_le, retire_le)
                VALUES (6, 'offres/06-offre-cuisine.pdf', 'offre', 'ok', '[]', 'Équipements Pro-Cuisine SA', 10430.00, NOW(), NOW(), NOW())""").update();
    }

    private void facture(int id, String nom, String fournisseur, String date, String numero, String ht, String tva,
                         String ttc, String qr, String statut, String motifs) {
        jdbc.sql("""
                INSERT INTO documents (id, fichier, type, statut, motifs, fournisseur, date_document, numero,
                  montant_ht, montant_tva, montant_ttc, iban, montant_qr, reference, cree_le, mis_a_jour_le)
                VALUES (:id, :f, 'facture', :s, :m, :fo, :d, :n, :ht, :tva, :ttc, 'CH4100765000441208937', :qr, 'RF07', NOW(), NOW())""")
                .param("id", id).param("f", "factures/" + nom).param("s", statut).param("m", motifs)
                .param("fo", fournisseur).param("d", java.time.LocalDate.parse(date)).param("n", numero)
                .param("ht", new java.math.BigDecimal(ht)).param("tva", new java.math.BigDecimal(tva))
                .param("ttc", new java.math.BigDecimal(ttc)).param("qr", qr == null ? null : new java.math.BigDecimal(qr))
                .update();
    }

    @Test
    void tableauDeBord() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Tableau de bord")))
                .andExpect(content().string(containsString("2 à vérifier")))
                .andExpect(content().string(containsString("montant absent du QR-facture")))
                .andExpect(content().string(containsString("1 document(s) retiré(s)")));
    }

    @Test
    void ongletsEnHautSurChaquePage() throws Exception {
        for (String url : new String[] {"/", "/a-verifier", "/boite-de-reception", "/a-trier", "/factures",
                "/offres", "/courrier", "/historique", "/parametres", "/documents/5", "/generer", "/base-de-donnees", "/automatisation/n8n", "/guide"}) {
            mvc.perform(get(url)).andExpect(status().isOk())
                    .andExpect(content().string(containsString("class=\"onglets\"")))
                    .andExpect(content().string(containsString("Boîte de réception")));
        }
    }

    @Test
    void factures() throws Exception {
        mvc.perform(get("/factures")).andExpect(status().isOk())
                .andExpect(content().string(containsString("MB-1207")))
                .andExpect(content().string(containsString("2&#39;954.35")))
                .andExpect(content().string(containsString("07.12.2026")));
    }

    @Test
    void offresSansLesRetirees() throws Exception {
        mvc.perform(get("/offres")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Alpinfo")))
                .andExpect(content().string(not(containsString("Pro-Cuisine"))));
        mvc.perform(get("/historique")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Pro-Cuisine")))
                .andExpect(content().string(containsString("Documents retirés du dossier")));
    }

    @Test
    void ficheFactureAvecQr() throws Exception {
        mvc.perform(get("/documents/4")).andExpect(status().isOk())
                .andExpect(content().string(containsString("QR-facture")))
                .andExpect(content().string(containsString("absent")))
                .andExpect(content().string(containsString("reporter le total")));
    }

    @Test
    void ficheOffreAvecLignes() throws Exception {
        mvc.perform(get("/documents/7")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Paramétrage et reprise des données")))
                .andExpect(content().string(containsString("2&#39;240.00")))
                .andExpect(content().string(containsString("31.12.2026")));
    }

    @Test
    void compteurDesDocumentsPasEncoreOuverts() throws Exception {
        mvc.perform(get("/")).andExpect(content().string(containsString("<span>Factures</span><span class=\"non-ouverts pastille\" title=\"pas encore ouverts\">3</span>")))
                .andExpect(content().string(containsString("<span>Offres</span><span class=\"non-ouverts pastille\" title=\"pas encore ouverts\">1</span>")));
        mvc.perform(get("/factures")).andExpect(content().string(containsString("non-ouvert")));
        mvc.perform(get("/documents/5")).andExpect(status().isOk());
        mvc.perform(get("/documents/5")).andExpect(status().isOk());
        mvc.perform(get("/")).andExpect(content().string(containsString("pas encore ouverts\">2</span>")));
        mvc.perform(get("/documents/7"));
        mvc.perform(get("/offres")).andExpect(content().string(org.hamcrest.Matchers.not(containsString("<span>Offres</span><span class=\"non-ouverts"))));
    }

    @Test
    void toutMarquerCommeLu() throws Exception {
        mvc.perform(get("/factures")).andExpect(content().string(containsString("Tout marquer comme lu (3)")));
        mvc.perform(post("/documents/marquer-lus").param("type", "facture"))
                .andExpect(redirectedUrl("/factures"))
                .andExpect(flash().attribute("message", "3 document(s) marqué(s) comme lu(s)."));
        mvc.perform(get("/")).andExpect(content().string(containsString("Tout marquer comme lu (2)")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("<span>Factures</span><span class=\"non-ouverts"))));
        mvc.perform(post("/documents/marquer-lus")).andExpect(redirectedUrl("/"));
        mvc.perform(get("/")).andExpect(content().string(org.hamcrest.Matchers.not(containsString("Tout marquer comme lu"))));
        mvc.perform(post("/documents/marquer-lus").param("type", "x")).andExpect(status().isBadRequest());
    }

    @Test
    void lienGrafanaDansLeMenu() throws Exception {
        mvc.perform(get("/")).andExpect(content().string(containsString("http://localhost:3000/d/hotel-documents")))
                .andExpect(content().string(containsString("Dashboard technique")));
        mvc.perform(get("/dashboards/technique")).andExpect(status().isOk())
                .andExpect(content().string(containsString("http://localhost:3000/d/hotel-technique?kiosk&amp;theme=light")));
        mvc.perform(get("/dashboards/inconnu")).andExpect(status().isNotFound());
    }

    @Test
    void supervisionPourPrometheus() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/actuator/prometheus")).andExpect(status().isOk())
                .andExpect(content().string(containsString("jvm_memory_used_bytes")));
    }

    @Test
    void documentInconnu() throws Exception {
        mvc.perform(get("/documents/999")).andExpect(status().isNotFound());
    }
}
