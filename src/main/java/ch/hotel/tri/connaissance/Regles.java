package ch.hotel.tri.connaissance;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** Les règles de la maison, écrites sur la page Administration > Règles. */
@Service
public class Regles {

    public static final String TOUT = "tout";

    /** Portée : libellé affiché. */
    public static final Map<String, String> PORTEES = new LinkedHashMap<>();

    static {
        PORTEES.put(TOUT, "Tous les appels");
        PORTEES.put(Connaissance.TRI, "Tri des documents");
        PORTEES.put(Connaissance.FACTURE, "Lecture des factures");
        PORTEES.put(Connaissance.OFFRE, "Lecture des offres");
    }

    public static final int LONGUEUR_MAX = 1000;

    public record Regle(long id, String texte, String portee, LocalDateTime creeLe, LocalDateTime desactiveLe) {
        public boolean active() {
            return desactiveLe == null;
        }

        public String libellePortee() {
            return PORTEES.getOrDefault(portee, portee);
        }
    }

    private final JdbcClient jdbc;

    public Regles(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Regle> toutes() {
        return jdbc.sql("SELECT * FROM regles ORDER BY CASE WHEN desactive_le IS NULL THEN 0 ELSE 1 END, id")
                .query(Regle.class).list();
    }

    /** Règles actives qui s'appliquent à cette portée (les siennes et celles de « tous les appels »). */
    public List<String> actives(String portee) {
        return jdbc.sql("SELECT texte FROM regles WHERE desactive_le IS NULL AND portee IN (:p, :tout) ORDER BY id")
                .param("p", portee).param("tout", TOUT).query(String.class).list();
    }

    public long ajouter(String texte, String portee) {
        if (texte == null || texte.isBlank()) {
            throw new IllegalArgumentException("La règle est vide.");
        }
        String t = texte.strip().replaceAll("\\s+", " ");
        if (t.length() > LONGUEUR_MAX) {
            throw new IllegalArgumentException("La règle dépasse " + LONGUEUR_MAX + " caractères.");
        }
        if (!PORTEES.containsKey(portee)) {
            throw new IllegalArgumentException("Portée inconnue : " + portee);
        }
        var kh = new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbc.sql("INSERT INTO regles (texte, portee, cree_le) VALUES (:t, :p, :le)")
                .param("t", t).param("p", portee).param("le", LocalDateTime.now()).update(kh, "id");
        return kh.getKey().longValue();
    }

    /** Retire (ou remet) une règle, sans l'effacer. */
    public boolean activer(long id, boolean active) {
        return jdbc.sql("UPDATE regles SET desactive_le = :le WHERE id = :id")
                .param("le", active ? null : LocalDateTime.now()).param("id", id).update() == 1;
    }
}
