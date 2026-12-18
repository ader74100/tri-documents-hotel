package ch.hotel.tri.tri;

import ch.hotel.tri.document.Document;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Le dossier documents/ : la boîte de réception est sa racine ; après le tri, chaque PDF est
 * rangé dans un sous-dossier, avec un fichier JSON du même nom.
 */
@Service
public class Classeur {

    public static final Map<String, String> SOUS_DOSSIERS = Map.of(
            Document.FACTURE, "factures",
            Document.OFFRE, "offres",
            Document.COURRIER, "courrier",
            Document.A_TRIER, "a_trier_a_la_main");

    private final Path racine;
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    public Classeur(@Value("${tri.dossier-documents}") String racine) {
        this.racine = Path.of(racine).toAbsolutePath();
    }

    public Path racine() {
        return racine;
    }

    /** Les PDF posés à la racine, en attente de tri. */
    public List<Path> enAttente() throws IOException {
        Files.createDirectories(racine);
        try (Stream<Path> s = Files.list(racine)) {
            return s.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().toLowerCase().endsWith(".pdf"))
                    .sorted().toList();
        }
    }

    /** Dépose un PDF dans la boîte de réception (sans écraser) et note sa provenance à côté. */
    public Path deposer(String nom, byte[] contenu, Provenance provenance) throws IOException {
        if (!estUnPdf(contenu)) {
            throw new IllegalArgumentException("ce fichier n'est pas un PDF : " + nom);
        }
        Files.createDirectories(racine);
        String propre = Path.of(nom).getFileName().toString().replaceAll("[\\\\/:*?\"<>|]", "_");
        Path cible = cheminLibre(racine, propre);
        Files.write(cible, contenu);
        json.writeValue(fichierProvenance(cible).toFile(), provenance);
        return cible;
    }

    /** Un vrai PDF commence par « %PDF- » (on ne se fie pas seulement à l'extension). */
    public static boolean estUnPdf(byte[] contenu) {
        return contenu != null && contenu.length > 5 && contenu[0] == '%' && contenu[1] == 'P' && contenu[2] == 'D'
                && contenu[3] == 'F' && contenu[4] == '-';
    }

    /** Fichier qui accompagne un PDF en attente : nom.pdf.provenance.json */
    static Path fichierProvenance(Path pdf) {
        return pdf.resolveSibling(pdf.getFileName() + ".provenance.json");
    }

    /** Provenance d'un PDF en attente ; sans fichier de provenance, il a été copié dans le dossier. */
    Provenance lireProvenance(Path pdf) {
        Path f = fichierProvenance(pdf);
        try {
            return Files.exists(f) ? json.readValue(f.toFile(), Provenance.class) : Provenance.de(Provenance.DOSSIER);
        } catch (IOException e) {
            return Provenance.de(Provenance.DOSSIER);
        }
    }

    /** Range le PDF dans son sous-dossier et écrit à côté le JSON du tri. */
    public ResultatTri ranger(ResultatTri r, Path source) throws IOException {
        Path dossier = racine.resolve(SOUS_DOSSIERS.get(r.categorie()));
        Files.createDirectories(dossier);
        Path cible = cheminLibre(dossier, source.getFileName().toString());
        deplacer(source, cible);
        String relatif = racine.relativize(cible).toString().replace('\\', '/');
        Provenance provenance = lireProvenance(source);
        Files.deleteIfExists(fichierProvenance(source));
        ResultatTri range = r.avecRangement(relatif, provenance);
        Map<String, Object> fiche = new LinkedHashMap<>();
        fiche.put("tri", range);
        json.writeValue(json(cible).toFile(), fiche);
        return range;
    }

    /**
     * Déplace un PDF déjà rangé (et son JSON) dans le sous-dossier d'une autre catégorie.
     * Renvoie son nouveau chemin relatif (ex. factures/scan.pdf).
     */
    public String reclasser(String fichierRelatif, String categorie) throws IOException {
        Path source = racine.resolve(fichierRelatif).normalize();
        if (!source.startsWith(racine) || !Files.isRegularFile(source)) {
            throw new NoSuchFileException(fichierRelatif);
        }
        Path dossier = racine.resolve(SOUS_DOSSIERS.get(categorie));
        Files.createDirectories(dossier);
        Path cible = cheminLibre(dossier, source.getFileName().toString());
        deplacer(source, cible);
        if (Files.exists(json(source))) {
            deplacer(json(source), json(cible));
        }
        return racine.relativize(cible).toString().replace('\\', '/');
    }

    public static Path json(Path pdf) {
        String nom = pdf.getFileName().toString();
        return pdf.resolveSibling(nom.substring(0, nom.length() - 4) + ".json");
    }

    /** Évite d'écraser un fichier existant : facture.pdf → facture (2).pdf. */
    static Path cheminLibre(Path dossier, String nom) {
        int point = nom.lastIndexOf('.');
        String base = point > 0 ? nom.substring(0, point) : nom;
        String ext = point > 0 ? nom.substring(point) : "";
        Path cible = dossier.resolve(nom);
        for (int n = 2; Files.exists(cible); n++) {
            cible = dossier.resolve(base + " (" + n + ")" + ext);
        }
        return cible;
    }

    /**
     * Déplacement tolérant (dossier OneDrive partagé avec Docker) : on réessaie, et on accepte
     * le résultat si la copie est bien arrivée.
     */
    static void deplacer(Path source, Path cible) throws IOException {
        IOException derniere = null;
        for (int essai = 0; essai < 5; essai++) {
            try {
                Files.move(source, cible, StandardCopyOption.REPLACE_EXISTING);
                return;
            } catch (NoSuchFileException e) {
                if (Files.exists(cible)) {
                    return;
                }
                throw e;
            } catch (IOException e) {
                derniere = e;
                try {
                    Thread.sleep(200L * (essai + 1));
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        if (Files.exists(cible) && Files.size(cible) > 0) {
            Files.deleteIfExists(source);
            return;
        }
        throw derniere != null ? derniere : new IOException("déplacement impossible : " + source);
    }

    /** Liste utilitaire pour la page : noms des PDF en attente. */
    public List<String> nomsEnAttente() throws IOException {
        List<String> noms = new ArrayList<>();
        for (Path p : enAttente()) {
            noms.add(p.getFileName().toString());
        }
        return noms;
    }
}
