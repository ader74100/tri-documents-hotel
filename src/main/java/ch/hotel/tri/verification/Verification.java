package ch.hotel.tri.verification;

import ch.hotel.tri.document.Document;
import ch.hotel.tri.document.DocumentRepository;
import ch.hotel.tri.facture.LectureFactures;
import ch.hotel.tri.offre.LectureOffres;
import ch.hotel.tri.tri.Classeur;
import java.io.IOException;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Étape 5 : ce que l'on fait à la main sur un document.
 * Vérifier un document « à vérifier », ou classer un document « à trier à la main ».
 */
@Service
public class Verification {

    public static final List<String> CATEGORIES = List.of(Document.FACTURE, Document.OFFRE, Document.COURRIER);

    private final DocumentRepository documents;
    private final Classeur classeur;
    private final LectureFactures factures;
    private final LectureOffres offres;

    public Verification(DocumentRepository documents, Classeur classeur, LectureFactures factures, LectureOffres offres) {
        this.documents = documents;
        this.classeur = classeur;
        this.factures = factures;
        this.offres = offres;
    }

    /** Marque comme vérifié : statut « ok », motifs gardés, commentaire facultatif. Faux si rien à vérifier. */
    public boolean verifier(long id, String commentaire) {
        boolean fait = documents.marquerVerifie(id, commentaire);
        if (fait) {
            documents.noter(id, "vérifié", "vous", commentaire == null || commentaire.isBlank() ? null : commentaire.strip());
        }
        return fait;
    }

    /** Marque comme vérifiés tous les documents encore « à vérifier » (chacun noté au journal). Renvoie le nombre. */
    public int toutVerifier() {
        int n = 0;
        for (Document d : documents.aVerifier()) {
            if (verifier(d.id(), "vérifié avec « Tout marquer comme vérifié »")) {
                n++;
            }
        }
        return n;
    }

    /**
     * Classe un document « à trier à la main » : rangé dans le bon dossier, puis lu par Claude
     * si c'est une facture ou une offre. Renvoie le statut final.
     */
    public String classer(long id, String categorie) throws IOException {
        if (!CATEGORIES.contains(categorie)) {
            throw new IllegalArgumentException("catégorie inconnue : " + categorie);
        }
        Document d = documents.parId(id).filter(x -> Document.A_TRIER.equals(x.type()) && !x.retire())
                .orElseThrow(() -> new IllegalStateException("ce document n'est pas à trier à la main"));
        String fichier = classeur.reclasser(d.fichier(), categorie);
        boolean courrier = Document.COURRIER.equals(categorie);
        documents.reclasser(id, categorie, fichier, courrier ? Document.OK : Document.A_VERIFIER,
                courrier ? List.of() : List.of(categorie + " pas encore lue"));
        documents.noter(id, "classé à la main", "vous", categorie + " (" + fichier + ")");
        return switch (categorie) {
            case Document.FACTURE -> factures.lire(id).map(LectureFactures.Resultat::statut).orElse(Document.A_VERIFIER);
            case Document.OFFRE -> offres.lire(id).map(LectureOffres.Resultat::statut).orElse(Document.A_VERIFIER);
            default -> Document.OK;
        };
    }
}
