package ch.hotel.tri.offre;

import ch.hotel.tri.document.Document;
import ch.hotel.tri.document.DocumentRepository;
import ch.hotel.tri.tri.Classeur;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

/** Lit les offres rangées (Claude), contrôle, et enregistre le résultat en base et en JSON. */
@Service
public class LectureOffres {

    public record Resultat(long documentId, String fichier, String statut, List<String> motifs, LectureOffre lecture) implements java.io.Serializable {}

    private final DocumentRepository documents;
    private final LecteurOffre lecteur;
    private final ch.hotel.tri.suivi.Suivi suivi;
    private final Classeur classeur;
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    public LectureOffres(DocumentRepository documents, LecteurOffre lecteur, Classeur classeur,
                           ch.hotel.tri.suivi.Suivi suivi) {
        this.suivi = suivi;
        this.documents = documents;
        this.lecteur = lecteur;
        this.classeur = classeur;
    }

    public List<Resultat> lireNonLues() throws IOException {
        List<Resultat> r = new ArrayList<>();
        for (Document d : documents.offresNonLues()) {
            r.add(lire(d));
        }
        return r;
    }

    public Optional<Resultat> lire(long id) throws IOException {
        Optional<Document> d = documents.parId(id).filter(x -> Document.OFFRE.equals(x.type()));
        return d.isEmpty() ? Optional.empty() : Optional.of(lire(d.get()));
    }

    private Resultat lire(Document d) throws IOException {
        return suivi.suivre(d.nom(), "lecture de l'offre (Claude)", () -> lireSansSuivi(d),
                r -> r.statut() + (r.motifs().isEmpty() ? "" : " : " + String.join(" ; ", r.motifs())));
    }

    private Resultat lireSansSuivi(Document d) throws IOException {
        Path pdf = classeur.racine().resolve(d.fichier()).normalize();
        LectureOffre l = !pdf.startsWith(classeur.racine()) || !Files.isRegularFile(pdf)
                ? new LectureOffre(null, List.of("PDF introuvable dans le dossier : " + d.fichier()))
                : lecteur.lire(Files.readAllBytes(pdf));
        List<String> motifs = ControleOffre.motifs(l, LocalDate.now());
        String statut = motifs.isEmpty() ? Document.OK : Document.A_VERIFIER;

        Map<String, Object> fiche = new LinkedHashMap<>();
        if (d.ficheJson() != null) {
            try {
                String t = d.ficheJson().strip();
                if (t.startsWith("\"")) {
                    t = json.readValue(t, String.class);
                }
                fiche.putAll(json.readValue(t, Map.class));
            } catch (Exception e) {
                fiche.put("ancienne_fiche", d.ficheJson());
            }
        }
        fiche.put("lecture", l);
        documents.enregistrerOffre(d.id(), l, statut, motifs, json.writeValueAsString(fiche));
        documents.noter(d.id(), "lu", "Claude", "offre lue : " + statut
                + (motifs.isEmpty() ? "" : " (" + String.join(" ; ", motifs) + ")")
                + (l.connaissance() == null ? "" : " ; lu avec " + l.connaissance()));
        if (Files.isRegularFile(pdf)) {
            json.writeValue(Classeur.json(pdf).toFile(), fiche);
        }
        return new Resultat(d.id(), d.fichier(), statut, motifs, l);
    }
}
