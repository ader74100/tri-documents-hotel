package ch.hotel.tri.offre;

import static ch.hotel.tri.facture.LecteurFacture.nullable;

import ch.hotel.tri.claude.Claude;
import ch.hotel.tri.claude.ClaudeException;
import ch.hotel.tri.connaissance.Connaissance;
import ch.hotel.tri.tri.PdfTexte;
import org.springframework.beans.factory.annotation.Autowired;
import ch.hotel.tri.facture.LecteurFacture;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Étape 4 : Lire une offre. Claude lit le PDF (envoyé tel quel, schéma JSON imposé) :
 * fournisseur, date, validité, total HT imprimé, et chaque ligne (désignation, quantité, prix).
 */
@Service
public class LecteurOffre {

    static final String INSTRUCTIONS = """
            Voici une offre (devis) reçue par un hôtel. Extrais le fournisseur, la date de l'offre, \
            sa date de validité, le total hors TVA imprimé, et chaque ligne du tableau des prix dans l'ordre \
            (désignation, quantité, prix = montant total de la ligne, c'est-à-dire la colonne Montant). \
            Une ligne de reprise ou de rabais a un prix négatif. N'ajoute pas les lignes de total, de TVA \
            ou de sous-total. Recopie les informations telles qu'elles sont imprimées. Dates au format \
            JJ.MM.AAAA (ex. 07.12.2026). Montants et quantités en nombres décimaux, sans séparateur de \
            milliers. Si une information est absente, mets null. N'invente rien.""";

    static final Map<String, Object> SCHEMA;

    static {
        Map<String, Object> ligne = new LinkedHashMap<>();
        ligne.put("designation", Map.of("type", "string"));
        ligne.put("quantite", nullable("number", "Quantité"));
        ligne.put("prix", nullable("number", "Montant de la ligne (quantité × prix unitaire)"));
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("fournisseur", Map.of("type", "string", "description", "Raison sociale de l'émetteur"));
        props.put("date", nullable("string", "Date de l'offre, JJ.MM.AAAA"));
        props.put("validite", nullable("string", "Date jusqu'à laquelle l'offre est valable, JJ.MM.AAAA"));
        props.put("total_ht", nullable("number", "Total hors TVA de l'offre, tel qu'imprimé"));
        props.put("lignes", Map.of("type", "array", "items", Map.of("type", "object", "additionalProperties", false,
                "properties", ligne, "required", List.copyOf(ligne.keySet()))));
        SCHEMA = Map.of("type", "object", "additionalProperties", false, "properties", props,
                "required", List.copyOf(props.keySet()));
    }

    private final Claude claude;
    private final Connaissance connaissance;
    private final ObjectMapper json = new ObjectMapper();

    /** Sans règle ni mémoire (tests). */
    public LecteurOffre(Claude claude) {
        this(claude, Connaissance.AUCUNE);
    }

    @Autowired
    public LecteurOffre(Claude claude, Connaissance connaissance) {
        this.claude = claude;
        this.connaissance = connaissance;
    }

    public LectureOffre lire(byte[] pdf) {
        List<String> erreurs = new ArrayList<>();
        LectureOffre.Extraction ext = null;
        Connaissance.Complement c = complement(pdf);
        try {
            JsonNode r = json.readTree(claude.json(INSTRUCTIONS + c.texte(), pdf, SCHEMA, "medium", 16000));
            List<LectureOffre.Ligne> lignes = new ArrayList<>();
            for (JsonNode l : r.path("lignes")) {
                lignes.add(new LectureOffre.Ligne(LecteurFacture.texte(l, "designation"),
                        quantite(l.get("quantite")), LecteurFacture.nombre(l, "prix")));
            }
            ext = new LectureOffre.Extraction(LecteurFacture.texte(r, "fournisseur"),
                    LecteurFacture.dateSuisse(LecteurFacture.texte(r, "date")),
                    LecteurFacture.dateSuisse(LecteurFacture.texte(r, "validite")),
                    LecteurFacture.nombre(r, "total_ht"), lignes);
        } catch (ClaudeException e) {
            erreurs.add("extraction impossible : " + e.getMessage());
        } catch (Exception e) {
            erreurs.add("extraction illisible : " + e.getMessage());
        }
        return new LectureOffre(ext, erreurs, c.resume());
    }

    /** Règles de la maison et offres déjà validées du même fournisseur (nom trouvé dans le texte du PDF). */
    private Connaissance.Complement complement(byte[] pdf) {
        try {
            String texte = null;
            try {
                texte = PdfTexte.extraire(pdf);
            } catch (Exception e) {
                // pas de texte : pas de mémoire
            }
            return connaissance.pour(Connaissance.OFFRE, null, texte);
        } catch (RuntimeException e) {
            return Connaissance.Complement.VIDE;
        }
    }

    private static BigDecimal quantite(JsonNode v) {
        return v == null || !v.isNumber() ? null : v.decimalValue().stripTrailingZeros();
    }
}
