package ch.hotel.tri.supervision;

import ch.hotel.tri.document.Document;
import ch.hotel.tri.document.DocumentRepository;
import ch.hotel.tri.tri.Classeur;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.function.Supplier;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Mesures « métier » lues par Prometheus sur /actuator/prometheus, pour les alertes :
 * documents à vérifier, à trier à la main, PDF en attente, offres qui expirent, montant à vérifier.
 * Chaque valeur est relue en base à chaque collecte (toutes les 15 s, requêtes légères).
 */
@Component
public class MesuresMetier {

    private final JdbcClient jdbc;

    public MesuresMetier(MeterRegistry registre, JdbcClient jdbc, DocumentRepository documents, Classeur classeur) {
        this.jdbc = jdbc;
        jauge(registre, "bf_documents_a_verifier", "Documents au statut « à vérifier »",
                () -> compter("statut = :v", Document.A_VERIFIER));
        jauge(registre, "bf_documents_a_trier_main", "Documents classés « à trier à la main »",
                () -> compter("type = :v", Document.A_TRIER));
        jauge(registre, "bf_pdf_en_attente", "PDF arrivés mais pas encore triés",
                () -> classeur.nomsEnAttente().size());
        jauge(registre, "bf_offres_expirant_7j", "Offres encore valables qui expirent dans les 7 jours",
                () -> documents.offresQuiExpirent(7).size());
        jauge(registre, "bf_montant_a_verifier_chf", "Montant TTC des factures à vérifier (CHF)",
                () -> documents.montantAVerifier());
    }

    private long compter(String condition, String valeur) {
        return jdbc.sql("SELECT COUNT(*) FROM documents WHERE retire_le IS NULL AND " + condition)
                .param("v", valeur).query(Long.class).single();
    }

    private interface Valeur {
        Number lire() throws Exception;
    }

    private static void jauge(MeterRegistry registre, String nom, String description, Valeur valeur) {
        Supplier<Number> lecture = () -> {
            try {
                return valeur.lire();
            } catch (Exception e) {
                return Double.NaN;   // base indisponible : pas de fausse valeur
            }
        };
        Gauge.builder(nom, lecture).description(description).register(registre);
    }
}
