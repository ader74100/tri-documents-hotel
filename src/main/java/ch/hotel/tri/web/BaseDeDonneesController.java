package ch.hotel.tri.web;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Base de données : voir le contenu des tables MySQL, en lecture seule. */
@Controller
public class BaseDeDonneesController {

    /** Tables montrées, avec la requête (lecture seule, triée du plus récent au plus ancien). */
    private static final Map<String, String> TABLES = new LinkedHashMap<>();

    static {
        TABLES.put("documents", """
                SELECT id, fichier, type, statut, provenance, courriel_id, motifs, fournisseur, date_document, numero, montant_ht,
                  montant_tva, montant_ttc, iban, montant_qr, reference, validite, date_reception,
                  cree_le, mis_a_jour_le, retire_le
                FROM documents ORDER BY id DESC""");
        TABLES.put("lignes_offre", """
                SELECT l.id, l.document_id, d.fichier, l.position, l.designation, l.quantite, l.prix
                FROM lignes_offre l JOIN documents d ON d.id = l.document_id
                ORDER BY l.document_id DESC, l.position""");
        TABLES.put("courriels", """
                SELECT id, expediteur, sujet, envoye_le, releve_le, pieces_jointes, message_id
                FROM courriels ORDER BY id DESC""");
    }

    private static final int LIMITE = 500;

    private final JdbcClient jdbc;
    private final String url;

    public BaseDeDonneesController(JdbcClient jdbc, @Value("${spring.datasource.url}") String url) {
        this.jdbc = jdbc;
        this.url = url;
    }

    @GetMapping("/base-de-donnees")
    public String page(@RequestParam(defaultValue = "documents") String table, Model m) {
        if (!TABLES.containsKey(table)) {
            table = "documents";
        }
        m.addAttribute("page", "base");
        m.addAttribute("table", table);
        Map<String, Long> comptes = new LinkedHashMap<>();
        for (String t : TABLES.keySet()) {
            comptes.put(t, jdbc.sql("SELECT COUNT(*) FROM " + t).query(Long.class).single());
        }
        m.addAttribute("comptes", comptes);
        m.addAttribute("parProvenance", jdbc.sql("""
                SELECT COALESCE(provenance, 'inconnue (avant la V3)') AS provenance, COUNT(*) AS nombre
                FROM documents GROUP BY COALESCE(provenance, 'inconnue (avant la V3)') ORDER BY nombre DESC""")
                .query().listOfRows());
        m.addAttribute("parType", jdbc.sql("""
                SELECT type, statut, COUNT(*) AS nombre, SUM(CASE WHEN retire_le IS NULL THEN 0 ELSE 1 END) AS retires
                FROM documents GROUP BY type, statut ORDER BY type, statut""").query().listOfRows());

        List<Map<String, Object>> lignes = jdbc.sql(TABLES.get(table) + " LIMIT " + LIMITE).query().listOfRows();
        List<String> colonnes = lignes.isEmpty() ? List.of() : new ArrayList<>(lignes.get(0).keySet());
        m.addAttribute("colonnes", colonnes);
        m.addAttribute("lignes", lignes);
        m.addAttribute("limite", LIMITE);
        m.addAttribute("connexion", connexion());
        return "base-de-donnees";
    }

    /** Hôte, port et nom de la base, sans identifiants. */
    private String connexion() {
        String u = url.replaceFirst("\\?.*$", "");
        return u.startsWith("jdbc:mysql://") ? u.substring("jdbc:mysql://".length()) : u;
    }
}
