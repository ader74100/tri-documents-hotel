package ch.hotel.tri.tri;

/**
 * Résultat du tri d'un PDF.
 *
 * @param categorie   facture, offre, courrier ou « à trier à la main »
 * @param choixModele réponse brute de Claude (facture, offre, courrier, incertain) ou null
 * @param motif       « ok », ou la raison pour laquelle le document part à trier à la main
 * @param rangeDans   chemin relatif au dossier documents (ex. factures/01-facture.pdf)
 */
public record ResultatTri(String fichier, String categorie, String choixModele, Double confiance,
                          String raison, String motif, String rangeDans, Provenance provenance) implements java.io.Serializable {

    public ResultatTri(String fichier, String categorie, String choixModele, Double confiance,
                       String raison, String motif, String rangeDans) {
        this(fichier, categorie, choixModele, confiance, raison, motif, rangeDans, null);
    }

    public ResultatTri avecRangement(String chemin, Provenance p) {
        return new ResultatTri(fichier, categorie, choixModele, confiance, raison, motif, chemin, p);
    }
}
