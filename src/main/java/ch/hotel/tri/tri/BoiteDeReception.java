package ch.hotel.tri.tri;

import ch.hotel.tri.document.Document;
import ch.hotel.tri.document.DocumentRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Étape 2 de bout en bout : trier les PDF de la boîte de réception, les ranger, les enregistrer. */
@Service
public class BoiteDeReception {

    private final Classeur classeur;
    private final Trieur trieur;
    private final DocumentRepository documents;

    public BoiteDeReception(Classeur classeur, Trieur trieur, DocumentRepository documents) {
        this.classeur = classeur;
        this.trieur = trieur;
        this.documents = documents;
    }

    public synchronized List<ResultatTri> trierTout() throws IOException {
        List<ResultatTri> resultats = new ArrayList<>();
        for (Path pdf : classeur.enAttente()) {
            ResultatTri r = trieur.trier(pdf.getFileName().toString(), Files.readAllBytes(pdf));
            r = classeur.ranger(r, pdf);
            documents.enregistrerTri(r.rangeDans(), r.categorie(), statut(r), motifs(r),
                    LocalDate.now(), Map.of("tri", r));
            resultats.add(r);
        }
        return resultats;
    }

    /** Statut provisoire : les factures et les offres seront lues aux étapes 3 et 4. */
    static String statut(ResultatTri r) {
        return Document.COURRIER.equals(r.categorie()) ? Document.OK : Document.A_VERIFIER;
    }

    static List<String> motifs(ResultatTri r) {
        return switch (r.categorie()) {
            case Document.FACTURE -> List.of("facture pas encore lue (étape 3)");
            case Document.OFFRE -> List.of("offre pas encore lue (étape 4)");
            case Document.COURRIER -> List.of();
            default -> List.of("à classer à la main : " + r.motif());
        };
    }
}
