package ch.hotel.tri.facture;

import ch.hotel.tri.claude.Claude;
import ch.hotel.tri.claude.ClaudeException;
import ch.hotel.tri.connaissance.Connaissance;
import ch.hotel.tri.tri.PdfTexte;
import org.springframework.beans.factory.annotation.Autowired;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Étape 3 : Lire une facture.
 * 1. D'abord le QR-facture : IBAN, montant, référence, lus par une librairie, sans IA.
 * 2. Puis le reste par Claude : fournisseur, date, numéro, montants HT, TVA et TTC
 *    (PDF envoyé tel quel, réponse imposée par un schéma JSON).
 */
@Service
public class LecteurFacture {

    static final String INSTRUCTIONS = """
            Voici une facture reçue par un hôtel. Extrais les informations demandées depuis le \
            corps de la facture (pas depuis le bulletin de paiement). Recopie les informations telles \
            qu'elles sont imprimées dans le document. Dates au format JJ.MM.AAAA (ex. 07.12.2026). \
            Montants en nombres décimaux, sans séparateur de milliers. Si une information est absente, \
            mets null. N'invente rien.""";

    static final Map<String, Object> SCHEMA;

    static {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("fournisseur", Map.of("type", "string", "description", "Raison sociale de l'émetteur"));
        props.put("date", nullable("string", "Date de la facture, JJ.MM.AAAA"));
        props.put("numero", nullable("string", "Numéro de la facture"));
        props.put("montant_ht", nullable("number", "Total hors TVA"));
        props.put("montant_tva", nullable("number", "Montant de la TVA"));
        props.put("montant_ttc", nullable("number", "Total à payer TTC"));
        SCHEMA = Map.of("type", "object", "additionalProperties", false, "properties", props,
                "required", List.copyOf(props.keySet()));
    }

    /** Champ qui peut valoir null (anyOf, accepté par les structured outputs). */
    public static Map<String, Object> nullable(String type, String description) {
        return Map.of("anyOf", List.of(Map.of("type", type), Map.of("type", "null")), "description", description);
    }

    private final Claude claude;
    private final Connaissance connaissance;
    private final ObjectMapper json = new ObjectMapper();

    /** Sans règle ni mémoire (tests). */
    public LecteurFacture(Claude claude) {
        this(claude, Connaissance.AUCUNE);
    }

    @Autowired
    public LecteurFacture(Claude claude, Connaissance connaissance) {
        this.claude = claude;
        this.connaissance = connaissance;
    }

    public LectureFacture lire(byte[] pdf) {
        List<String> erreurs = new ArrayList<>();
        QrFacture qr = null;
        try {
            qr = LecteurQr.lire(pdf).flatMap(QrFacture::depuisTexte).orElse(null);
            if (qr == null) {
                erreurs.add("QR-facture introuvable");
            }
        } catch (Exception e) {
            erreurs.add("lecture du QR impossible : " + e.getMessage());
        }
        LectureFacture.Extraction ext = null;
        Connaissance.Complement c = complement(qr, pdf);
        try {
            JsonNode r = json.readTree(claude.json(INSTRUCTIONS + c.texte(), pdf, SCHEMA, "medium", 16000));
            ext = new LectureFacture.Extraction(texte(r, "fournisseur"), dateSuisse(texte(r, "date")),
                    texte(r, "numero"), nombre(r, "montant_ht"), nombre(r, "montant_tva"), nombre(r, "montant_ttc"));
        } catch (ClaudeException e) {
            erreurs.add("extraction impossible : " + e.getMessage());
        } catch (Exception e) {
            erreurs.add("extraction illisible : " + e.getMessage());
        }
        return new LectureFacture(qr, ext, erreurs, c.resume());
    }

    /** Règles de la maison et factures déjà validées du même fournisseur (IBAN du QR, sinon nom dans le texte). */
    private Connaissance.Complement complement(QrFacture qr, byte[] pdf) {
        try {
            String texte = null;
            try {
                texte = PdfTexte.extraire(pdf);
            } catch (Exception e) {
                // pas de texte : la mémoire ne se sert que de l'IBAN
            }
            return connaissance.pour(Connaissance.FACTURE, qr == null ? null : qr.iban(), texte);
        } catch (RuntimeException e) {
            return Connaissance.Complement.VIDE;
        }
    }

    public static String texte(JsonNode r, String champ) {
        JsonNode v = r.get(champ);
        return v == null || v.isNull() || v.asText().isBlank() ? null : v.asText().strip();
    }

    public static BigDecimal nombre(JsonNode r, String champ) {
        JsonNode v = r.get(champ);
        return v == null || !v.isNumber() ? null : v.decimalValue().setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private static final Pattern ISO = Pattern.compile("(\\d{4})-(\\d{1,2})-(\\d{1,2})");
    private static final Pattern SUISSE = Pattern.compile("(\\d{1,2})[./](\\d{1,2})[./](\\d{4})");

    /** Ramène une date au format JJ.MM.AAAA (filet de sécurité si Claude répond en ISO). */
    public static String dateSuisse(String v) {
        if (v == null) {
            return null;
        }
        Matcher m = ISO.matcher(v.strip());
        if (m.matches()) {
            return String.format("%02d.%02d.%s", Integer.parseInt(m.group(3)), Integer.parseInt(m.group(2)), m.group(1));
        }
        m = SUISSE.matcher(v.strip());
        if (m.matches()) {
            return String.format("%02d.%02d.%s", Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), m.group(3));
        }
        return v.strip();
    }
}
