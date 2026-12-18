package ch.hotel.tri.generation;

import ch.hotel.tri.courriel.Messagerie;
import ch.hotel.tri.generation.Generateur.DocumentGenere;
import ch.hotel.tri.tri.Classeur;
import ch.hotel.tri.tri.Provenance;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Génère n documents et les envoie par e-mail à la boîte de l'hôtel (dépôt direct si elle ne répond pas). */
@Service
public class EnvoiGeneration {

    /** Bilan : un élément par document, répartition par type, et l'erreur d'envoi éventuelle. */
    public record Bilan(List<Map<String, String>> documents, Map<String, Integer> parType, String erreur) {}

    private final Generateur generateur;
    private final Classeur classeur;
    private final Messagerie messagerie;

    public EnvoiGeneration(Generateur generateur, Classeur classeur, Messagerie messagerie) {
        this.generateur = generateur;
        this.classeur = classeur;
        this.messagerie = messagerie;
    }

    /** Génère et envoie {@code nombre} documents (0 = aucun : on traite seulement ceux en attente). */
    public Bilan generer(int nombre) throws IOException {
        int n = Math.max(0, Math.min(nombre, 100));
        List<Map<String, String>> lot = new ArrayList<>();
        Map<String, Integer> parType = new LinkedHashMap<>();
        parType.put("facture", 0);
        parType.put("offre", 0);
        parType.put("courrier", 0);
        String erreur = null;
        if (n == 0) {
            return new Bilan(lot, parType, null);
        }
        for (DocumentGenere d : generateur.generer(n, LocalDate.now())) {
            String arrivee = "e-mail";
            if (erreur == null) {
                try {
                    messagerie.envoyer(d.expediteurNom(), d.expediteurAdresse(), d.sujet(),
                            "Bonjour,\n\nVeuillez trouver ci-joint le document « " + d.sujet() + " ».\n\nMeilleures salutations\n"
                                    + d.expediteurNom(), d.nom(), d.pdf());
                } catch (Exception e) {
                    erreur = e.getMessage();
                }
            }
            if (erreur != null) {             // boîte mail injoignable : dépôt direct dans le dossier
                classeur.deposer(d.nom(), d.pdf(), Provenance.de(Provenance.GENERATION));
                arrivee = "dépôt direct";
            }
            lot.add(Map.of("nom", d.nom(), "type", d.typeAttendu(), "description", d.description(),
                    "de", d.expediteurAdresse(), "sujet", d.sujet(), "arrivee", arrivee));
            parType.merge(d.typeAttendu(), 1, Integer::sum);
        }
        return new Bilan(lot, parType, erreur);
    }
}
