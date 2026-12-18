package ch.hotel.tri.tri;

/**
 * D'où vient un document : e-mail relevé (avec l'id du courriel), dépôt par la page web,
 * fichier copié dans le dossier, ou génération déposée directement (boîte mail injoignable).
 */
public record Provenance(String origine, Long courrielId) implements java.io.Serializable {

    public static final String EMAIL = "e-mail";
    public static final String DEPOT = "dépôt web";
    public static final String DOSSIER = "dossier";
    public static final String GENERATION = "génération";

    public static Provenance de(String origine) {
        return new Provenance(origine, null);
    }
}
