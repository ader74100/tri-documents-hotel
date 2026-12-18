package ch.hotel.tri.document;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** Un document de la table « documents » (même structure qu'en V2). */
public record Document(
        long id,
        String fichier,
        String type,            // facture | offre | courrier | à trier à la main
        String statut,          // ok | à vérifier
        List<String> motifs,
        String fournisseur,
        LocalDate dateDocument,
        String numero,
        BigDecimal montantHt,
        BigDecimal montantTva,
        BigDecimal montantTtc,
        String iban,
        BigDecimal montantQr,
        String reference,
        LocalDate validite,
        LocalDate dateReception,
        String ficheJson,
        LocalDateTime creeLe,
        LocalDateTime misAJourLe,
        LocalDateTime retireLe,
        String provenance,      // e-mail | dépôt web | dossier | génération (null : avant la V3)
        Long courrielId,
        LocalDateTime ouvertLe,
        LocalDateTime verifieLe,        // vérifié à la main (statut remis à ok, motifs gardés)
        String verifieCommentaire) {

    /** Vérifié à la main après un contrôle « à vérifier ». */
    public boolean verifie() {
        return verifieLe != null;
    }

    /** Pas encore ouvert : ni la fiche ni le PDF n'ont été consultés. */
    public boolean nonOuvert() {
        return ouvertLe == null;
    }

    public static final String FACTURE = "facture";
    public static final String OFFRE = "offre";
    public static final String COURRIER = "courrier";
    public static final String A_TRIER = "à trier à la main";
    public static final String OK = "ok";
    public static final String A_VERIFIER = "à vérifier";

    public boolean aVerifier() {
        return A_VERIFIER.equals(statut);
    }

    public boolean retire() {
        return retireLe != null;
    }

    /** Nom du PDF sans son sous-dossier. */
    public String nom() {
        int i = fichier.lastIndexOf('/');
        return i < 0 ? fichier : fichier.substring(i + 1);
    }

    /** Montant principal affiché dans les listes : TTC pour une facture, total HT pour une offre. */
    public BigDecimal montant() {
        return FACTURE.equals(type) ? montantTtc : montantHt;
    }

    /** Date affichée dans les listes : date du document, ou date de réception. */
    public LocalDate date() {
        return dateDocument != null ? dateDocument : dateReception;
    }
}
