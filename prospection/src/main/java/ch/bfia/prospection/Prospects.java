package ch.bfia.prospection;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Étape 1 de l'agent de prospection : le fichier des hôtels à contacter et la liste « ne plus contacter ».
 * Aucun appel à Claude, aucun envoi d'e-mail. On ne garde que les informations publiques d'un hôtel
 * (nLPD : proportionnalité) ; un STOP efface la fiche et bloque l'hôtel pour toujours.
 */
@Service
public class Prospects {

    public static final String A_ETUDIER = "à étudier";
    public static final String RETENU = "retenu";
    public static final String ECARTE = "écarté";
    public static final String CONTACTE = "contacté";
    public static final String INTERESSE = "intéressé";
    public static final String PAS_INTERESSE = "pas intéressé";
    public static final String CLOS = "clos";

    /** Statuts qu'on peut choisir à la main, dans l'ordre du parcours. */
    public static final List<String> STATUTS = List.of(A_ETUDIER, RETENU, ECARTE, CONTACTE, INTERESSE, PAS_INTERESSE, CLOS);
    public static final List<String> LANGUES = List.of("fr", "de", "it", "en");
    public static final Set<String> CANTONS = Set.of("AG", "AI", "AR", "BE", "BL", "BS", "FR", "GE", "GL", "GR", "JU", "LU",
            "NE", "NW", "OW", "SG", "SH", "SO", "SZ", "TG", "TI", "UR", "VD", "VS", "ZG", "ZH");

    public static final String MANUEL = "manuel";
    public static final String IMPORT = "import";
    public static final String STOP = "STOP";
    public static final String REFUS = "refus";

    private static final Pattern COURRIEL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    public record Prospect(long id, String nom, String ville, String canton, String langue, String site, String domaine,
                           String courriel, Integer chambres, Boolean restaurant, String note, String source, String statut,
                           LocalDateTime creeLe, LocalDateTime misAJourLe) {}

    /** Ce qu'on saisit pour un hôtel (formulaire ou ligne du CSV). */
    public record Saisie(String nom, String ville, String canton, String langue, String site, String courriel,
                         Integer chambres, Boolean restaurant, String note) {}

    public record Blocage(long id, String domaine, String courriel, String motif, LocalDateTime le) {}

    /** Bilan d'un import : lignes ajoutées, ignorées (doublon ou bloquées) et en erreur, avec la raison. */
    public record Bilan(int ajoutes, List<String> ignores, List<String> erreurs) {}

    private final JdbcClient jdbc;

    public Prospects(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Prospect> tous(String statut) {
        String filtre = statut == null || statut.isBlank() ? "" : " WHERE statut = :s";
        var q = jdbc.sql("SELECT * FROM prospects" + filtre + " ORDER BY mis_a_jour_le DESC, id DESC");
        if (!filtre.isEmpty()) {
            q = q.param("s", statut);
        }
        return q.query(Prospect.class).list();
    }

    public Optional<Prospect> parId(long id) {
        return jdbc.sql("SELECT * FROM prospects WHERE id = :id").param("id", id).query(Prospect.class).optional();
    }

    /** Nombre de fiches par statut, dans l'ordre de STATUTS (0 compris). */
    public Map<String, Long> compteurs() {
        Map<String, Long> n = new LinkedHashMap<>();
        STATUTS.forEach(s -> n.put(s, 0L));
        jdbc.sql("SELECT statut, COUNT(*) AS n FROM prospects GROUP BY statut")
                .query((rs, i) -> Map.entry(rs.getString("statut"), rs.getLong("n")))
                .list().forEach(e -> n.put(e.getKey(), e.getValue()));
        return n;
    }

    public List<Blocage> nePlusContacter() {
        return jdbc.sql("SELECT * FROM ne_plus_contacter ORDER BY le DESC, id DESC").query(Blocage.class).list();
    }

    /** Ajoute un hôtel saisi à la main. Refuse un hôtel bloqué ou déjà présent. */
    public long ajouter(Saisie s) {
        return ajouter(s, MANUEL);
    }

    private long ajouter(Saisie brute, String source) {
        Saisie s = nettoyer(brute);
        String domaine = domaine(s.site(), s.courriel());
        if (bloque(domaine, s.courriel())) {
            throw new IllegalArgumentException(s.nom() + " : cet hôtel a demandé à ne plus être contacté.");
        }
        if (doublon(s.nom(), s.ville(), domaine)) {
            throw new IllegalArgumentException(s.nom() + " : déjà dans la liste.");
        }
        LocalDateTime maintenant = LocalDateTime.now();
        var kh = new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO prospects (nom, ville, canton, langue, site, domaine, courriel, chambres, restaurant, note,
                  source, statut, cree_le, mis_a_jour_le)
                VALUES (:nom, :ville, :canton, :langue, :site, :domaine, :courriel, :chambres, :restaurant, :note,
                  :source, :statut, :le, :le)""")
                .param("nom", s.nom()).param("ville", s.ville()).param("canton", s.canton()).param("langue", s.langue())
                .param("site", s.site()).param("domaine", domaine).param("courriel", s.courriel())
                .param("chambres", s.chambres()).param("restaurant", s.restaurant()).param("note", s.note())
                .param("source", source).param("statut", A_ETUDIER).param("le", maintenant)
                .update(kh, "id");
        return kh.getKey().longValue();
    }

    public boolean changerStatut(long id, String statut) {
        if (!STATUTS.contains(statut)) {
            throw new IllegalArgumentException("Statut inconnu : " + statut);
        }
        return jdbc.sql("UPDATE prospects SET statut = :s, mis_a_jour_le = :le WHERE id = :id")
                .param("s", statut).param("le", LocalDateTime.now()).param("id", id).update() == 1;
    }

    /**
     * L'hôtel a répondu STOP ou refusé : sa fiche est effacée (droit d'opposition, nLPD) et son domaine
     * et son adresse entrent dans « ne plus contacter », qui n'est jamais vidée.
     */
    @Transactional
    public boolean nePlusContacter(long id, String motif) {
        Optional<Prospect> p = parId(id);
        if (p.isEmpty()) {
            return false;
        }
        bloquer(p.get().domaine(), p.get().courriel(), REFUS.equals(motif) ? REFUS : STOP);
        jdbc.sql("DELETE FROM prospects WHERE id = :id").param("id", id).update();
        return true;
    }

    /** Bloque une adresse ou un domaine reçu autrement (ex. un STOP par téléphone), même sans fiche. */
    public void bloquer(String domaine, String courriel, String motif) {
        String d = domaine == null || domaine.isBlank() ? null : domaine.strip().toLowerCase(Locale.ROOT);
        String c = courriel == null || courriel.isBlank() ? null : courriel.strip().toLowerCase(Locale.ROOT);
        if (d == null && c == null) {
            throw new IllegalArgumentException("Indiquez un domaine ou une adresse e-mail.");
        }
        if (!bloque(d, c)) {
            jdbc.sql("INSERT INTO ne_plus_contacter (domaine, courriel, motif, le) VALUES (:d, :c, :m, :le)")
                    .param("d", d).param("c", c).param("m", motif).param("le", LocalDateTime.now()).update();
        }
    }

    /** Vrai si ce domaine ou cette adresse (ou le domaine de l'adresse) est dans « ne plus contacter ». */
    public boolean bloque(String domaine, String courriel) {
        String c = courriel == null ? null : courriel.strip().toLowerCase(Locale.ROOT);
        String d = domaine != null ? domaine : domaine(null, c);
        if (d == null && c == null) {
            return false;
        }
        String dc = domaine(null, c);
        return jdbc.sql("""
                SELECT COUNT(*) FROM ne_plus_contacter
                WHERE (domaine IS NOT NULL AND domaine IN (:d, :dc)) OR (courriel IS NOT NULL AND courriel = :c)""")
                .param("d", d == null ? "" : d).param("dc", dc == null ? "" : dc).param("c", c == null ? "" : c)
                .query(Long.class).single() > 0;
    }

    private boolean doublon(String nom, String ville, String domaine) {
        return jdbc.sql("""
                SELECT COUNT(*) FROM prospects
                WHERE (domaine IS NOT NULL AND domaine = :d) OR (LOWER(nom) = :n AND COALESCE(LOWER(ville), '') = :v)""")
                .param("d", domaine == null ? "" : domaine).param("n", nom.toLowerCase(Locale.ROOT))
                .param("v", ville == null ? "" : ville.toLowerCase(Locale.ROOT))
                .query(Long.class).single() > 0;
    }

    /**
     * Importe un fichier CSV (UTF-8, séparateur ; ou ,) dont la première ligne donne les colonnes :
     * nom (obligatoire), ville, canton, langue, site, courriel, chambres, restaurant, note.
     * Chaque ligne est traitée seule : une erreur n'empêche pas les autres.
     */
    public Bilan importer(InputStream csv) throws IOException {
        BufferedReader r = new BufferedReader(new InputStreamReader(csv, StandardCharsets.UTF_8));
        String entete = r.readLine();
        if (entete == null) {
            throw new IllegalArgumentException("Le fichier est vide.");
        }
        entete = entete.replace("\uFEFF", "");
        char sep = entete.indexOf(';') >= 0 ? ';' : ',';
        List<String> colonnes = decouper(entete, sep).stream().map(c -> c.strip().toLowerCase(Locale.ROOT)).toList();
        if (!colonnes.contains("nom")) {
            throw new IllegalArgumentException("La première ligne doit contenir la colonne « nom ».");
        }
        int ajoutes = 0;
        List<String> ignores = new ArrayList<>();
        List<String> erreurs = new ArrayList<>();
        String ligne;
        int numero = 1;
        while ((ligne = r.readLine()) != null) {
            numero++;
            if (ligne.isBlank()) {
                continue;
            }
            List<String> v = decouper(ligne, sep);
            Map<String, String> c = new LinkedHashMap<>();
            for (int i = 0; i < colonnes.size() && i < v.size(); i++) {
                c.put(colonnes.get(i), v.get(i));
            }
            try {
                Saisie s = new Saisie(c.get("nom"), c.get("ville"), c.get("canton"), c.get("langue"), c.get("site"),
                        c.get("courriel"), entier(c.get("chambres")), ouiNon(c.get("restaurant")), c.get("note"));
                ajouter(s, IMPORT);
                ajoutes++;
            } catch (IllegalArgumentException e) {
                String m = e.getMessage();
                if (m.contains("ne plus être contacté") || m.contains("déjà dans la liste")) {
                    ignores.add("ligne " + numero + " : " + m);
                } else {
                    erreurs.add("ligne " + numero + " : " + m);
                }
            }
        }
        return new Bilan(ajoutes, ignores, erreurs);
    }

    /** Vérifie et met en forme une saisie ; lève IllegalArgumentException avec un message lisible. */
    static Saisie nettoyer(Saisie s) {
        String nom = vide(s.nom());
        if (nom == null) {
            throw new IllegalArgumentException("Le nom de l'hôtel est obligatoire.");
        }
        String canton = vide(s.canton());
        if (canton != null) {
            canton = canton.toUpperCase(Locale.ROOT);
            if (!CANTONS.contains(canton)) {
                throw new IllegalArgumentException(nom + " : canton inconnu « " + canton + " » (ex. VD, VS, GE).");
            }
        }
        String langue = vide(s.langue());
        if (langue != null) {
            langue = langue.toLowerCase(Locale.ROOT);
            if (!LANGUES.contains(langue)) {
                throw new IllegalArgumentException(nom + " : langue inconnue « " + langue + " » (fr, de, it ou en).");
            }
        }
        String site = vide(s.site());
        if (site != null) {
            if (!site.matches("(?i)^https?://.*")) {
                site = "https://" + site;
            }
            if (hote(site) == null) {
                throw new IllegalArgumentException(nom + " : adresse du site illisible « " + s.site() + " ».");
            }
        }
        String courriel = vide(s.courriel());
        if (courriel != null) {
            courriel = courriel.toLowerCase(Locale.ROOT);
            if (!COURRIEL.matcher(courriel).matches()) {
                throw new IllegalArgumentException(nom + " : adresse e-mail invalide « " + s.courriel() + " ».");
            }
        }
        if (s.chambres() != null && (s.chambres() < 1 || s.chambres() > 5000)) {
            throw new IllegalArgumentException(nom + " : nombre de chambres invalide.");
        }
        return new Saisie(tronquer(nom, 255), tronquer(vide(s.ville()), 100), canton, langue, tronquer(site, 255),
                tronquer(courriel, 255), s.chambres(), s.restaurant(), tronquer(vide(s.note()), 1000));
    }

    /** Domaine de l'hôtel : celui du site, sinon celui de l'adresse e-mail (sans « www. »). */
    static String domaine(String site, String courriel) {
        String h = site == null ? null : hote(site.matches("(?i)^https?://.*") ? site : "https://" + site);
        if (h == null && courriel != null && courriel.contains("@")) {
            h = courriel.substring(courriel.lastIndexOf('@') + 1).strip().toLowerCase(Locale.ROOT);
        }
        if (h == null || h.isBlank()) {
            return null;
        }
        return h.startsWith("www.") ? h.substring(4) : h;
    }

    private static String hote(String url) {
        try {
            String h = URI.create(url.strip()).getHost();
            return h == null || !h.contains(".") ? null : h.toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static Integer entier(String s) {
        String v = vide(s);
        if (v == null) {
            return null;
        }
        try {
            return Integer.valueOf(v.replace("'", "").replace(" ", ""));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("nombre de chambres illisible « " + v + " ».");
        }
    }

    private static Boolean ouiNon(String s) {
        String v = vide(s);
        if (v == null) {
            return null;
        }
        return switch (v.toLowerCase(Locale.ROOT)) {
            case "oui", "o", "yes", "y", "ja", "1", "true", "vrai" -> true;
            case "non", "n", "no", "nein", "0", "false", "faux" -> false;
            default -> throw new IllegalArgumentException("restaurant : « oui » ou « non » attendu, pas « " + v + " ».");
        };
    }

    /** Découpe une ligne CSV ; un champ entre guillemets peut contenir le séparateur ("" = un guillemet). */
    static List<String> decouper(String ligne, char sep) {
        List<String> champs = new ArrayList<>();
        StringBuilder b = new StringBuilder();
        boolean guillemets = false;
        for (int i = 0; i < ligne.length(); i++) {
            char ch = ligne.charAt(i);
            if (guillemets) {
                if (ch == '"' && i + 1 < ligne.length() && ligne.charAt(i + 1) == '"') {
                    b.append('"');
                    i++;
                } else if (ch == '"') {
                    guillemets = false;
                } else {
                    b.append(ch);
                }
            } else if (ch == '"') {
                guillemets = true;
            } else if (ch == sep) {
                champs.add(b.toString());
                b.setLength(0);
            } else {
                b.append(ch);
            }
        }
        champs.add(b.toString());
        return champs;
    }

    private static String vide(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private static String tronquer(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
