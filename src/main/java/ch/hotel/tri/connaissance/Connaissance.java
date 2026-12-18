package ch.hotel.tri.connaissance;

/**
 * Ce que l'on ajoute aux consignes de Claude avant chaque appel : les règles de la maison
 * et la mémoire des documents déjà validés du même fournisseur.
 */
public interface Connaissance {

    String TRI = "tri";
    String FACTURE = "facture";
    String OFFRE = "offre";

    /**
     * @param portee   tri, facture ou offre
     * @param iban     IBAN lu dans le QR-facture (sans IA), ou null
     * @param textePdf texte du PDF, ou null
     * @return texte à ajouter à la fin des consignes (vide s'il n'y a rien)
     */
    Complement pour(String portee, String iban, String textePdf);

    /** Le texte ajouté, et ce qu'il contient (pour le journal du document). */
    record Complement(String texte, int regles, int exemples, String fournisseur) {
        public static final Complement VIDE = new Complement("", 0, 0, null);

        public String resume() {
            if (regles == 0 && exemples == 0) {
                return null;
            }
            StringBuilder s = new StringBuilder();
            if (regles > 0) {
                s.append(regles).append(regles > 1 ? " règles de la maison" : " règle de la maison");
            }
            if (exemples > 0) {
                s.append(s.isEmpty() ? "" : ", ").append("mémoire : ").append(exemples)
                        .append(exemples > 1 ? " documents validés" : " document validé")
                        .append(" de ").append(fournisseur);
            }
            return s.toString();
        }
    }

    Connaissance AUCUNE = (portee, iban, texte) -> Complement.VIDE;
}
