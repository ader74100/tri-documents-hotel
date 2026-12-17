package ch.hotel.tri;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.hotel.tri.generation.Generateur;
import ch.hotel.tri.generation.Generateur.DocumentGenere;
import ch.hotel.tri.tri.PdfTexte;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Générer des documents, puis les trier ; page Base de données. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(FauxClaude.Config.class)
class GenerationTest {

    static Path dossier;

    @DynamicPropertySource
    static void proprietes(DynamicPropertyRegistry r) throws IOException {
        dossier = Files.createTempDirectory("generes");
        r.add("tri.dossier-documents", () -> dossier.toString());
    }

    @org.junit.jupiter.api.extension.RegisterExtension
    static com.icegreen.greenmail.junit5.GreenMailExtension mail =
            new com.icegreen.greenmail.junit5.GreenMailExtension(com.icegreen.greenmail.util.ServerSetupTest.SMTP_IMAP)
                    .withConfiguration(com.icegreen.greenmail.configuration.GreenMailConfiguration.aConfig()
                            .withUser("documents@bf-ia-les-creas.local", "documents", "secret"));

    @Autowired MockMvc mvc;
    @Autowired Generateur generateur;
    @Autowired JdbcClient jdbc;

    static String lireQr(byte[] pdf) throws Exception {
        return ch.hotel.tri.facture.LecteurQr.lire(pdf).orElseThrow();
    }

    static boolean ibanValide(String iban) {
        String r = iban.substring(4) + iban.substring(0, 4);
        StringBuilder s = new StringBuilder();
        for (char c : r.toCharArray()) {
            s.append(Character.isDigit(c) ? String.valueOf(c) : String.valueOf(c - 'A' + 10));
        }
        return new BigInteger(s.toString()).mod(BigInteger.valueOf(97)).intValue() == 1;
    }

    @Test
    void modelesDOrigineAvecEntreprisesNumerotees() throws Exception {
        var g = new Generateur(new java.util.Random(11));
        List<DocumentGenere> docs = g.generer(16, LocalDate.of(2026, 12, 17));
        for (int i = 0; i < docs.size(); i++) {
            String texte = PdfTexte.extraire(docs.get(i).pdf());
            assertThat(docs.get(i).expediteurNom()).isEqualTo("Entreprise " + (i + 1));
            assertThat(texte.lines().findFirst().orElse("")).isEqualTo("Entreprise " + (i + 1));
            assertThat(docs.get(i).description()).contains("modèle 0");
            for (String reel : List.of("Laiterie", "Blanchisserie", "Kaffeerösterei", "Gex-Collet", "Berthoud", "Pro-Cuisine", "Alpinfo", "Association des hôteliers")) {
                assertThat(texte).as(docs.get(i).nom()).doesNotContain(reel);
            }
        }
        // le numéro continue d'une génération à l'autre (compteur gardé dans le dossier)
        Path dossierCompteur = Files.createTempDirectory("compteur");
        var app = new Generateur(dossierCompteur.toString());
        app.generer(2, LocalDate.of(2026, 12, 17));
        assertThat(new Generateur(dossierCompteur.toString()).generer(1, LocalDate.of(2026, 12, 17)).get(0).expediteurNom())
                .isEqualTo("Entreprise 3");
    }

    @Test
    void documentsLisiblesEtQrFactureValide() throws Exception {
        List<DocumentGenere> docs = generateur.generer(60, LocalDate.of(2026, 12, 17));
        assertThat(docs).hasSize(60);
        assertThat(docs.stream().map(DocumentGenere::typeAttendu).distinct()).contains("facture", "offre");
        for (DocumentGenere d : docs) {
            String texte = PdfTexte.extraire(d.pdf());
            assertThat(texte).as(d.nom()).contains("BF IA Les Creas");
            if (d.typeAttendu().equals("facture")) {
                String[] qr = lireQr(d.pdf()).split("\n", -1);
                assertThat(qr[0]).isEqualTo("SPC");
                assertThat(qr[1]).isEqualTo("0200");
                assertThat(ibanValide(qr[3])).as(qr[3]).isTrue();
                assertThat(qr[19]).isEqualTo("CHF");
                assertThat(qr[27]).isEqualTo("SCOR");
                assertThat(ibanValide(qr[28])).as("référence RF " + qr[28]).isTrue();
                assertThat(qr[30]).isEqualTo("EPD");
                assertThat(qr[18].isEmpty()).isEqualTo(d.description().contains("QR sans montant"));
                if (!qr[18].isEmpty()) {
                    assertThat(new java.math.BigDecimal(qr[18])).as("montant du QR positif").isPositive();
                }
            }
        }
    }

    @Test
    void genererPuisTrierAlimenteLaBase() throws Exception {
        jdbc.sql("DELETE FROM lignes_offre").update();
        jdbc.sql("DELETE FROM documents").update();
        jdbc.sql("DELETE FROM courriels").update();
        mvc.perform(post("/generer").param("nombre", "20")).andExpect(status().is3xxRedirection())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash()
                        .attribute("erreur", (Object) null));
        // Les documents sont partis par e-mail : rien encore dans le dossier, 20 e-mails dans la boîte
        try (Stream<Path> s = Files.list(dossier)) {
            assertThat(s.filter(p -> p.toString().endsWith(".pdf")).count()).isZero();
        }
        var recus = mail.getReceivedMessages();
        assertThat(recus).hasSize(20);
        assertThat(recus[0].getFrom()[0].toString()).contains(".local");

        // « Relever les e-mails et trier » : les 20 PDF joints sont relevés, triés et enregistrés
        mvc.perform(post("/boite-de-reception/trier")).andExpect(status().is3xxRedirection())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash()
                        .attribute("message", "20 e-mail(s) relevé(s), 20 PDF joint(s). 20 PDF trié(s) et rangé(s)."));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM documents").query(Long.class).single()).isEqualTo(20);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM courriels").query(Long.class).single()).isEqualTo(20);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM documents WHERE provenance = 'e-mail' AND courriel_id IS NOT NULL")
                .query(Long.class).single()).isEqualTo(20);
        long docId = jdbc.sql("SELECT MIN(id) FROM documents").query(Long.class).single();
        mvc.perform(get("/documents/" + docId)).andExpect(content().string(containsString("E-mail de")));

        // Une deuxième relève ne reprend pas les mêmes e-mails (marqués lus)
        mvc.perform(post("/boite-de-reception/relever"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash()
                        .attribute("message", "Aucun nouvel e-mail."));
        mvc.perform(get("/boite-de-reception")).andExpect(content().string(containsString("Derniers e-mails relevés (20)")));
        mvc.perform(get("/base-de-donnees").param("table", "courriels")).andExpect(status().isOk())
                .andExpect(content().string(containsString("documents")));

        mvc.perform(get("/base-de-donnees")).andExpect(status().isOk())
                .andExpect(content().string(containsString("doc-20")))
                .andExpect(content().string(containsString("Répartition des documents")));
        mvc.perform(get("/base-de-donnees").param("table", "lignes_offre")).andExpect(status().isOk());
        mvc.perform(get("/base-de-donnees").param("table", "users; DROP TABLE documents")).andExpect(status().isOk());
        assertThat(jdbc.sql("SELECT COUNT(*) FROM documents").query(Long.class).single()).isEqualTo(20);
    }

    @Test
    void processusParApiCommeN8n() throws Exception {
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        mvc.perform(post("/api/generer").param("nombre", "5")).andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.erreur").doesNotExist());
        mvc.perform(post("/api/relever")).andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.pdfs").value(5));
        // nombre=0 : rien de généré ; limite : seulement les premiers PDF en attente
        mvc.perform(post("/api/generer").param("nombre", "0")).andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.documents.length()").value(0));
        String limite = mvc.perform(get("/api/en-attente").param("limite", "2")).andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(limite).get("fichiers")).hasSize(2);
        assertThat(json.readTree(limite).get("total").asInt()).isEqualTo(5);
        mvc.perform(get("/automatisation/n8n")).andExpect(content().string(containsString("5 PDF en attente")));
        String attente = mvc.perform(get("/api/en-attente")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        var fichiers = json.readTree(attente).get("fichiers");
        assertThat(fichiers).hasSize(5);
        for (var f : fichiers) {
            String rep = mvc.perform(post("/api/trier").param("fichier", f.asText())).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            var r = json.readTree(rep);
            assertThat(r.get("categorie").asText()).isIn("facture", "offre", "courrier");
            assertThat(r.get("provenance").asText()).isEqualTo("e-mail");
            assertThat(r.get("documentId").asLong()).isPositive();
        }
        mvc.perform(post("/api/trier").param("fichier", "absent.pdf")).andExpect(status().isNotFound());
        mvc.perform(post("/automatisation/n8n/lancer")).andExpect(status().is3xxRedirection())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash()
                        .attribute("erreur", org.hamcrest.Matchers.startsWith("n8n injoignable")));
    }
}
