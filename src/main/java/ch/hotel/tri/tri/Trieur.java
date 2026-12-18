package ch.hotel.tri.tri;

import ch.hotel.tri.claude.Claude;
import ch.hotel.tri.claude.ClaudeException;
import ch.hotel.tri.connaissance.Connaissance;
import ch.hotel.tri.document.Document;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Étape 2 : Trier. Le texte du PDF est envoyé à Claude, qui répond par un choix imposé
 * (schéma JSON) et une confiance. En cas de doute, le document part « à trier à la main ».
 */
@Service
public class Trieur {

    static final List<String> CATEGORIES = List.of(Document.FACTURE, Document.OFFRE, Document.COURRIER);

    static final String INSTRUCTIONS = """
            Tu reçois le texte d'un document arrivé dans la boîte de réception d'un hôtel.
            Le document peut être en français, en allemand, en italien ou en anglais.
            Classe-le dans une seule catégorie :
            - facture : demande de paiement (Facture, Rechnung, Fattura, Invoice) pour des biens ou services déjà livrés, avec un numéro de facture et un total à payer, souvent un bulletin de paiement QR.
            - offre : proposition de prix (offre, devis, Angebot, Offerta, quote) pour un achat futur, avec une date de validité.
            - courrier : tout le reste (invitation, lettre, information, publicité, rappel...). Un courrier qui mentionne un montant sans le réclamer n'est pas une facture.
            - Un document dont le titre est « Rechnung » (facture en allemand), « Facture », « Fattura » ou « Invoice » est une facture.
            - incertain : si tu ne peux pas trancher.
            Donne aussi ta confiance entre 0 et 1, et une raison courte en français.

            Texte du document :
            """;

    static final Map<String, Object> SCHEMA = Map.of(
            "type", "object",
            "additionalProperties", false,
            "properties", Map.of(
                    "categorie", Map.of("type", "string", "enum", List.of("facture", "offre", "courrier", "incertain")),
                    "confiance", Map.of("type", "number", "description", "Entre 0 et 1"),
                    "raison", Map.of("type", "string", "description", "Une phrase courte")),
            "required", List.of("categorie", "confiance", "raison"));

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(Trieur.class);

    private final Claude claude;
    private final double seuil;
    private final ObjectMapper json = new ObjectMapper();

    private final Connaissance connaissance;

    public Trieur(Claude claude, @Value("${tri.seuil-confiance}") double seuil, Connaissance connaissance) {
        this.claude = claude;
        this.seuil = seuil;
        this.connaissance = connaissance;
    }

    /** Consignes du tri, avec les règles de la maison avant le texte du document. */
    String consigne(String texte) {
        String regles;
        try {
            regles = connaissance.pour(Connaissance.TRI, null, null).texte();
        } catch (RuntimeException e) {
            regles = "";
        }
        return INSTRUCTIONS.replace("\nTexte du document :\n", regles + "\nTexte du document :\n") + texte;
    }

    public ResultatTri trier(String fichier, byte[] pdf) {
        String texte;
        try {
            texte = PdfTexte.extraire(pdf);
        } catch (Exception e) {
            return aTrier(fichier, "PDF illisible : " + e.getMessage());
        }
        if (texte.length() < 30) {
            return aTrier(fichier, "pas de texte (PDF scanné ?)");
        }
        try {
            String reponse = claude.json(consigne(texte), null, SCHEMA, "low", 4096);
            ResultatTri r = titreFacture(interpreter(fichier, json.readTree(reponse)), texte);
            if (!"ok".equals(r.motif())) {
                LOG.warn("Tri incertain pour {} : {} (réponse de Claude : {})", fichier, r.motif(), reponse);
            }
            return r;
        } catch (ClaudeException e) {
            LOG.warn("Tri impossible pour {} : {}", fichier, e.getMessage());
            return aTrier(fichier, e.getMessage());
        } catch (Exception e) {
            LOG.warn("Réponse de Claude illisible pour {}", fichier, e);
            return aTrier(fichier, "réponse illisible : " + e.getMessage());
        }
    }

    /** Règle du doute : incertain, choix inattendu ou confiance sous le seuil → à trier à la main. */
    ResultatTri interpreter(String fichier, JsonNode r) {
        String choix = r.path("categorie").asText(null);
        Double confiance = r.path("confiance").isNumber() ? r.path("confiance").asDouble() : null;
        String raison = r.path("raison").asText("");
        String categorie = Document.A_TRIER;
        String motif;
        if (!CATEGORIES.contains(choix)) {
            motif = "incertain".equals(choix) ? "Claude n'a pas pu trancher" : "choix inattendu : " + choix;
        } else if (confiance == null || confiance < seuil) {
            motif = confiance == null ? "confiance non donnée par Claude"
                    : "Claude n'est sûr qu'à " + Math.round(confiance * 100) + " % (seuil " + Math.round(seuil * 100) + " %)";
        } else {
            categorie = choix;
            motif = "ok";
        }
        return new ResultatTri(fichier, categorie, choix, confiance, raison, motif, null);
    }

    /** Titre de facture en langue étrangère (Rechnung, Fattura, Invoice) en tête de document, hors rappel. */
    static final java.util.regex.Pattern TITRE_FACTURE = java.util.regex.Pattern.compile(
            "(?im)^\\s*(rechnung|fattura|invoice)\\b(?!.*\\b(mahnung|rappel|sollecito|reminder)\\b)");

    /**
     * Règle de Redah : un document « à trier » dont le titre est « Rechnung » (ou Fattura,
     * Invoice) dans ses premières lignes est une facture.
     */
    public static ResultatTri titreFacture(ResultatTri r, String texte) {
        if (!Document.A_TRIER.equals(r.categorie()) || texte == null) {
            return r;
        }
        String debut = texte.lines().limit(15).collect(java.util.stream.Collectors.joining("\n"));
        var m = TITRE_FACTURE.matcher(debut);
        if (!m.find()) {
            return r;
        }
        String mot = m.group(1);
        mot = mot.substring(0, 1).toUpperCase() + mot.substring(1).toLowerCase();
        String raison = (r.raison() == null || r.raison().isBlank() ? "" : r.raison() + " ; ")
                + "titre « " + mot + " » : classé en facture";
        return new ResultatTri(r.fichier(), Document.FACTURE, r.choixModele(), r.confiance(), raison, "ok", null);
    }

    private static ResultatTri aTrier(String fichier, String motif) {
        return new ResultatTri(fichier, Document.A_TRIER, null, null, "", motif, null);
    }
}
