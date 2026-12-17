package ch.hotel.tri.web;

import ch.hotel.tri.generation.EnvoiGeneration;
import ch.hotel.tri.tri.BoiteDeReception;
import ch.hotel.tri.tri.Classeur;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * API JSON appelée par n8n : chaque étape du processus est un appel séparé, pour que le
 * workflow n8n montre le passage de chaque document d'une étape à l'autre.
 */
@RestController
@RequestMapping("/api")
public class ApiController {

    private final EnvoiGeneration envoi;
    private final BoiteDeReception boite;
    private final Classeur classeur;
    private final ch.hotel.tri.facture.LectureFactures factures;
    private final ch.hotel.tri.offre.LectureOffres offres;

    public ApiController(EnvoiGeneration envoi, BoiteDeReception boite, Classeur classeur,
                         ch.hotel.tri.facture.LectureFactures factures, ch.hotel.tri.offre.LectureOffres offres) {
        this.factures = factures;
        this.offres = offres;
        this.envoi = envoi;
        this.boite = boite;
        this.classeur = classeur;
    }

    /** 1. Générer des documents et les envoyer par e-mail. */
    @PostMapping("/generer")
    public EnvoiGeneration.Bilan generer(@RequestParam(defaultValue = "20") int nombre) throws IOException {
        return envoi.generer(nombre);
    }

    /** 2. Relever les e-mails : les PDF joints arrivent dans la boîte de réception. */
    @PostMapping("/relever")
    public BoiteDeReception.Releve relever() {
        return boite.relever();
    }

    /** 3. Liste des PDF en attente de tri. */
    @GetMapping("/en-attente")
    public Map<String, Object> enAttente(@RequestParam(defaultValue = "0") int limite) throws IOException {
        var tous = classeur.nomsEnAttente();
        // limite > 0 : seulement les premiers PDF en attente (les autres restent pour plus tard)
        var noms = limite > 0 && limite < tous.size() ? tous.subList(0, limite) : tous;
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("total", tous.size());
        r.put("nombre", noms.size());
        r.put("fichiers", noms);
        return r;
    }

    /** 4. Trier un PDF : catégorie, confiance, raison, dossier, id du document en base. */
    @PostMapping("/trier")
    public Map<String, Object> trier(@RequestParam String fichier) throws IOException {
        var t = boite.trierUn(fichier)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "PDF absent de la boîte de réception : " + fichier));
        var r = t.tri();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("documentId", t.documentId());
        m.put("fichier", r.fichier());
        m.put("categorie", r.categorie());
        m.put("confiance", r.confiance());
        m.put("raison", r.raison());
        m.put("motif", r.motif());
        m.put("rangeDans", r.rangeDans());
        m.put("provenance", r.provenance() == null ? null : r.provenance().origine());
        return m;
    }

    /** 5. Lire une facture : QR-facture (sans IA) puis Claude, contrôles, statut. */
    @PostMapping("/factures/{id}/lire")
    public Map<String, Object> lireFacture(@org.springframework.web.bind.annotation.PathVariable long id) throws IOException {
        var r = factures.lire(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "facture inconnue : " + id));
        var l = r.lecture();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("documentId", r.documentId());
        m.put("fichier", r.fichier());
        m.put("statut", r.statut());
        m.put("motifs", r.motifs());
        m.put("qr", l.qr());
        m.put("extraction", l.extraction());
        return m;
    }

    /** 6. Lire une offre : Claude, contrôles (somme des lignes, validité), statut. */
    @PostMapping("/offres/{id}/lire")
    public Map<String, Object> lireOffre(@org.springframework.web.bind.annotation.PathVariable long id) throws IOException {
        var r = offres.lire(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "offre inconnue : " + id));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("documentId", r.documentId());
        m.put("fichier", r.fichier());
        m.put("statut", r.statut());
        m.put("motifs", r.motifs());
        m.put("extraction", r.lecture().extraction());
        return m;
    }
}
