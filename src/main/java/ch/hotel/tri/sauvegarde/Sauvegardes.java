package ch.hotel.tri.sauvegarde;

import java.io.IOException;
import java.io.OutputStream;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.ResultSetMetaData;
import java.sql.Types;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Administration > Sauvegardes.
 * <ul>
 *   <li>base : fichier SQL (structure + données de toutes les tables), à rejouer sur une base vide ;</li>
 *   <li>site : archive ZIP du dossier documents (PDF + JSON) avec la sauvegarde de la base.</li>
 * </ul>
 * Aucun secret n'est sauvegardé (le fichier .env reste sur le PC). Après chaque sauvegarde automatique du soir
 * (préfixe « auto- »), les sauvegardes de plus de 3 jours sont effacées (voir {@link SauvegardeAutomatique}).
 */
@Service
public class Sauvegardes {

    /** Tables sauvegardées, dans l'ordre de restauration. */
    static final List<String> TABLES = List.of("documents", "lignes_offre", "journal", "courriels", "utilisateurs", "regles", "propositions_agent");
    static final Pattern NOM = Pattern.compile("(auto-)?(base|site)-(\\d{8}-\\d{6})\\.(sql|zip)");
    private static final DateTimeFormatter HORODATAGE = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    public record Sauvegarde(String nom, String type, long taille, LocalDateTime le, boolean automatique) {}

    private final JdbcTemplate jdbc;
    private final Path dossier;
    private final Path documents;

    public Sauvegardes(DataSource source,
                       @Value("${tri.dossier-sauvegardes:sauvegardes}") String dossier,
                       @Value("${tri.dossier-documents}") String documents) {
        this.jdbc = new JdbcTemplate(source);
        this.dossier = Path.of(dossier).toAbsolutePath();
        this.documents = Path.of(documents).toAbsolutePath();
    }

    public Path dossier() {
        return dossier;
    }

    /** Sauvegarde de la base : un fichier .sql. */
    public synchronized Sauvegarde sauvegarderBase() throws IOException {
        Files.createDirectories(dossier);
        Path f = dossier.resolve("base-" + LocalDateTime.now().format(HORODATAGE) + ".sql");
        Path tmp = temporaire(f);
        try {
            try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                ecrireBase(w);
            }
            Files.move(tmp, f, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(tmp);
        }
        return decrire(f);
    }

    /** Sauvegarde du site : ZIP des documents (PDF + JSON) et de la base. */
    public Sauvegarde sauvegarderSite() throws IOException {
        return sauvegarderSite(false);
    }

    /** Sauvegarde du site ; automatique = celle du soir, nommée « auto-site-… » et effacée après quelques jours. */
    public synchronized Sauvegarde sauvegarderSite(boolean automatique) throws IOException {
        Files.createDirectories(dossier);
        String horodatage = LocalDateTime.now().format(HORODATAGE);
        Path f = dossier.resolve((automatique ? "auto-" : "") + "site-" + horodatage + ".zip");
        // écrite sous un nom provisoire, renommée seulement une fois complète : une sauvegarde interrompue
        // ne compte jamais comme réussie (ni pour l'alerte, ni pour le rattrapage)
        Path tmp = temporaire(f);
        try {
            ecrireSite(tmp, horodatage);
            Files.move(tmp, f, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(tmp);
        }
        return decrire(f);
    }

    private static Path temporaire(Path f) {
        return f.resolveSibling(f.getFileName() + ".tmp");
    }

    private void ecrireSite(Path f, String horodatage) throws IOException {
        try (OutputStream out = Files.newOutputStream(f); ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("base-" + horodatage + ".sql"));
            Writer w = new java.io.OutputStreamWriter(zip, StandardCharsets.UTF_8);
            ecrireBase(w);
            w.flush();
            zip.closeEntry();
            if (Files.isDirectory(documents)) {
                try (Stream<Path> s = Files.walk(documents)) {
                    for (Path p : s.filter(Files::isRegularFile).sorted().toList()) {
                        zip.putNextEntry(new ZipEntry("documents/" + documents.relativize(p).toString().replace('\\', '/')));
                        Files.copy(p, zip);
                        zip.closeEntry();
                    }
                }
            }
            zip.putNextEntry(new ZipEntry("LISEZMOI.txt"));
            zip.write(("""
                    Sauvegarde du site BF IA Les Creas du %s
                    - documents/ : à recopier dans le dossier documents du projet ;
                    - base-*.sql : à rejouer sur une base MySQL vide (mysql ... < base-*.sql).
                    Les mots de passe et clés (.env) ne sont pas dans cette sauvegarde.
                    """.formatted(horodatage)).getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
    }

    /** Sauvegardes existantes, de la plus récente à la plus ancienne. */
    public List<Sauvegarde> liste() throws IOException {
        if (!Files.isDirectory(dossier)) {
            return List.of();
        }
        List<Sauvegarde> r = new ArrayList<>();
        try (Stream<Path> s = Files.list(dossier)) {
            for (Path p : s.filter(p -> NOM.matcher(p.getFileName().toString()).matches()).toList()) {
                r.add(decrire(p));
            }
        }
        r.sort(Comparator.comparing(Sauvegarde::le).reversed());
        return r;
    }

    /**
     * Efface les sauvegardes plus anciennes que la limite : les automatiques seulement,
     * ou aussi celles faites à la main si {@code manuelles} est vrai. Renvoie les noms effacés.
     */
    public synchronized List<String> purger(LocalDateTime avant, boolean manuelles) throws IOException {
        List<String> effaces = new ArrayList<>();
        for (Sauvegarde s : liste()) {
            if (s.le().isBefore(avant) && (s.automatique() || manuelles)) {
                Files.deleteIfExists(dossier.resolve(s.nom()));
                effaces.add(s.nom());
            }
        }
        return effaces;
    }

    /** Fichier d'une sauvegarde, seulement si le nom est bien celui d'une sauvegarde. */
    public Optional<Path> fichier(String nom) {
        if (nom == null || !NOM.matcher(nom).matches()) {
            return Optional.empty();
        }
        Path p = dossier.resolve(nom);
        return Files.isRegularFile(p) ? Optional.of(p) : Optional.empty();
    }

    private Sauvegarde decrire(Path p) throws IOException {
        String nom = p.getFileName().toString();
        var m = NOM.matcher(nom);
        if (!m.matches()) {
            throw new IOException("nom de sauvegarde inattendu : " + nom);
        }
        boolean auto = m.group(1) != null;
        String type = ("base".equals(m.group(2)) ? "base de données" : "site complet") + (auto ? " (automatique)" : "");
        return new Sauvegarde(nom, type, Files.size(p), LocalDateTime.parse(m.group(3), HORODATAGE), auto);
    }

    private void ecrireBase(Writer w) throws IOException {
        w.write("-- Sauvegarde de la base BF IA Les Creas du " + LocalDateTime.now() + "\n");
        w.write("-- À rejouer sur une base vide. Structure puis données.\n\n");
        w.write("SET NAMES utf8mb4;\nSET FOREIGN_KEY_CHECKS = 0;\n\n");
        w.write(new String(new ClassPathResource("schema.sql").getInputStream().readAllBytes(), StandardCharsets.UTF_8));
        w.write("\n\n");
        for (String table : TABLES) {
            w.write("-- Table " + table + "\n");
            List<String> lignes = new ArrayList<>();
            jdbc.query("SELECT * FROM " + table + " ORDER BY 1", rs -> {
                ResultSetMetaData md = rs.getMetaData();
                StringBuilder sb = new StringBuilder("INSERT INTO " + table + " (");
                for (int i = 1; i <= md.getColumnCount(); i++) {
                    sb.append(i > 1 ? ", " : "").append(md.getColumnLabel(i).toLowerCase());
                }
                sb.append(") VALUES (");
                for (int i = 1; i <= md.getColumnCount(); i++) {
                    Object v = rs.getObject(i);
                    sb.append(i > 1 ? ", " : "").append(valeur(v, md.getColumnType(i)));
                }
                lignes.add(sb.append(");").toString());
            });
            for (String l : lignes) {
                w.write(l);
                w.write('\n');
            }
            w.write("\n");
        }
        w.write("SET FOREIGN_KEY_CHECKS = 1;\n");
    }

    static String valeur(Object v, int type) {
        if (v == null) {
            return "NULL";
        }
        if (v instanceof Number && type != Types.CHAR && type != Types.VARCHAR) {
            return v.toString();
        }
        if (v instanceof Boolean b) {
            return b ? "1" : "0";
        }
        String s = v instanceof java.sql.Timestamp t ? t.toLocalDateTime().toString().replace('T', ' ')
                : v instanceof LocalDateTime l ? l.toString().replace('T', ' ')
                : v instanceof java.sql.Clob c ? lireClob(c) : v.toString();
        return "'" + s.replace("\\", "\\\\").replace("'", "''").replace("\n", "\\n").replace("\r", "\\r") + "'";
    }

    private static String lireClob(java.sql.Clob c) {
        try {
            return c.getSubString(1, (int) c.length());
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException(e);
        }
    }
}
