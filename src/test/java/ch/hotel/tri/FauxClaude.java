package ch.hotel.tri;

import ch.hotel.tri.claude.Claude;
import ch.hotel.tri.claude.ClaudeException;
import java.util.Map;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Faux Claude pour les tests : répond comme Claude sur les 8 exemples, sans appel réseau. */
public class FauxClaude implements Claude {

    public static volatile String forcer;   // réponse imposée (null = réponse selon le texte)
    public static volatile boolean refuser;

    /** Réponse finale imposée à l'agent (paramètres de l'outil final). */
    public static volatile String reponseAgent;

    @Override
    public ch.hotel.tri.claude.ResultatAgent agent(String consigne, byte[] pdf, java.util.List<ch.hotel.tri.claude.OutilAgent> outils,
                                                  ch.hotel.tri.claude.OutilAgent fin, String effort, int toursMax) {
        if (refuser) {
            throw new ClaudeException("Claude a refusé de traiter ce document");
        }
        // comme un agent : consulte la fiche du document cité dans la consigne, puis conclut
        var m = java.util.regex.Pattern.compile("document n° (\\d+)").matcher(consigne);
        java.util.List<String> etapes = new java.util.ArrayList<>();
        if (m.find()) {
            for (var o : outils) {
                if (o.nom().equals("lire_document")) {
                    o.executer().apply(java.util.Map.of("id", Integer.parseInt(m.group(1))));
                    etapes.add("lire_document {\"id\":" + m.group(1) + "}");
                }
            }
        }
        etapes.add("réponse finale");
        return new ch.hotel.tri.claude.ResultatAgent(reponseAgent, etapes, 1000, 200);
    }

    @Override
    public String json(String consigne, byte[] pdf, Map<String, Object> schema, String effort, long maxTokens) {
        if (refuser) {
            throw new ClaudeException("Claude a refusé de traiter ce document");
        }
        if (forcer != null) {
            return forcer;
        }
        if (pdf != null && consigne.startsWith("Voici une facture")) {
            return facture(pdf);
        }
        if (pdf != null && consigne.startsWith("Voici une offre")) {
            return offre(pdf);
        }
        String t = consigne.substring(consigne.indexOf("Texte du document :")).toLowerCase();
        if (t.contains("offre") || t.contains("devis")) {
            return "{\"categorie\":\"offre\",\"confiance\":0.96,\"raison\":\"proposition de prix avec validité\"}";
        }
        if (t.contains("rechnung") || t.contains("facture n")) {
            return "{\"categorie\":\"facture\",\"confiance\":0.98,\"raison\":\"demande de paiement avec QR\"}";
        }
        return "{\"categorie\":\"courrier\",\"confiance\":0.93,\"raison\":\"invitation\"}";
    }

    /** Lit la facture comme Claude le ferait, à partir du texte du PDF. */
    static String facture(byte[] pdf) {
        try {
            String t = ch.hotel.tri.tri.PdfTexte.extraire(pdf);
            String fournisseur = t.lines().findFirst().orElse("").strip();
            String numero = cherche(t, "(?:Facture n°|Rechnung Nr\\.)\\s*(\\S+)");
            String date = cherche(t, "(\\d{2}\\.\\d{2}\\.\\d{4})");
            String ht = montant(t, "(?:Total hors TVA|Total HT|Total exkl\\. MWST)\\s+([\\d'.]+)");
            String tva = montant(t, "(?:TVA|MWST) 8\\.1 %\\s+([\\d'.]+)");
            String ttc = montant(t, "(?:TOTAL À PAYER|TOTAL ZU BEZAHLEN|Total TTC à payer|Total inkl\\. MWST)\\s+([\\d'.]+)");
            return "{\"fournisseur\":" + q(fournisseur) + ",\"date\":" + q(date) + ",\"numero\":" + q(numero)
                    + ",\"montant_ht\":" + ht + ",\"montant_tva\":" + tva + ",\"montant_ttc\":" + ttc + "}";
        } catch (java.io.IOException e) {
            throw new ClaudeException("PDF illisible");
        }
    }

    /** Lit l'offre comme Claude le ferait, à partir du texte du PDF. */
    static String offre(byte[] pdf) {
        try {
            String t = ch.hotel.tri.tri.PdfTexte.extraire(pdf);
            String fournisseur = t.lines().findFirst().orElse("").strip();
            String date = cherche(t, "(\\d{2}\\.\\d{2}\\.\\d{4})");
            String validite = cherche(t, "(?:jusqu\\S*|gültig bis)\\s+(\\d{2}\\.\\d{2}\\.\\d{4})");
            String ht = montant(t, "(?:Total hors TVA|Total HT|Total exkl\\. MWST)\\s+(-?[\\d'.]+)");
            StringBuilder lignes = new StringBuilder();
            var re = java.util.regex.Pattern.compile("^(.+?)\\s+(-?[\\d.]+)\\s+(-?[\\d'.]+)\\s+(-?[\\d'.]+)$");
            for (String l : t.lines().map(String::strip).toList()) {
                if (l.matches("(?:Total|TOTAL).*")) {
                    break;
                }
                var m = re.matcher(l);
                if (m.matches()) {
                    lignes.append(lignes.isEmpty() ? "" : ",").append("{\"designation\":").append(q(m.group(1)))
                            .append(",\"quantite\":").append(m.group(2))
                            .append(",\"prix\":").append(m.group(4).replace("'", "")).append("}");
                }
            }
            return "{\"fournisseur\":" + q(fournisseur) + ",\"date\":" + q(date) + ",\"validite\":" + q(validite)
                    + ",\"total_ht\":" + ht + ",\"lignes\":[" + lignes + "]}";
        } catch (java.io.IOException e) {
            throw new ClaudeException("PDF illisible");
        }
    }

    private static String cherche(String t, String re) {
        var m = java.util.regex.Pattern.compile(re).matcher(t);
        return m.find() ? m.group(1) : null;
    }

    private static String montant(String t, String re) {
        String v = cherche(t, re);
        return v == null ? "null" : v.replace("'", "");
    }

    private static String q(String v) {
        return v == null ? "null" : "\"" + v.replace("\"", "\\\"") + "\"";
    }

    @Override
    public boolean configure() {
        return true;
    }

    @TestConfiguration
    public static class Config {
        @Bean
        @Primary
        Claude fauxClaude() {
            return new FauxClaude();
        }

        /** Les tests passent par la sécurité : connectés, avec le jeton CSRF et le jeton de l'API. */
        @Bean
        org.springframework.boot.test.autoconfigure.web.servlet.MockMvcBuilderCustomizer connecte() {
            return b -> b.defaultRequest(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/")
                    .header(ch.hotel.tri.securite.Securite.EN_TETE_JETON, "jeton-test")
                    .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf())
                    .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user("redah")));
        }
    }
}
