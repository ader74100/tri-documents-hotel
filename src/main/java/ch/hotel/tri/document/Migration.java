package ch.hotel.tri.document;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Fait évoluer une base existante sans rien perdre : ajoute les colonnes qui lui manquent.
 * (schema.sql ne crée que les tables absentes.)
 */
@Component
public class Migration implements ApplicationRunner {

    /** Colonnes ajoutées à la table documents depuis la V2 : nom, définition SQL. */
    static final String[][] COLONNES_DOCUMENTS = {
            {"provenance", "VARCHAR(30)"},
            {"courriel_id", "INTEGER"},
            {"ouvert_le", "DATETIME"},
            {"verifie_le", "DATETIME"},
            {"verifie_commentaire", "VARCHAR(1000)"},
    };

    /** Colonnes ajoutées à propositions_agent pour l'agent courriel. */
    static final String[][] COLONNES_PROPOSITIONS = {
            {"destinataire", "VARCHAR(255)"},
            {"objet", "VARCHAR(500)"},
            {"corps", "VARCHAR(8000)"},
            {"envoye_le", "DATETIME"},
    };

    private final JdbcClient jdbc;

    public Migration(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Vrai si la colonne existe (une requête qui la lit sans renvoyer de ligne réussit). */
    private boolean colonneExiste(String table, String colonne) {
        try {
            jdbc.sql("SELECT " + colonne + " FROM " + table + " WHERE 1 = 0").query().listOfRows();
            return true;
        } catch (org.springframework.dao.DataAccessException e) {
            return false;
        }
    }

    @Override
    public void run(ApplicationArguments args) {
        for (String[] c : COLONNES_DOCUMENTS) {
            if (!colonneExiste("documents", c[0])) {
                jdbc.sql("ALTER TABLE documents ADD COLUMN " + c[0] + " " + c[1]).update();
            }
        }
        for (String[] c : COLONNES_PROPOSITIONS) {
            if (!colonneExiste("propositions_agent", c[0])) {
                jdbc.sql("ALTER TABLE propositions_agent ADD COLUMN " + c[0] + " " + c[1]).update();
            }
        }
    }
}
