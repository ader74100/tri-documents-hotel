package ch.hotel.tri.suivi;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * Suivi en direct : quel fichier est en cours de traitement, à quelle étape, depuis quand,
 * et les derniers traitements terminés (gardés en mémoire, perdus au redémarrage ;
 * le journal de chaque document, lui, reste dans la base).
 */
@Component
public class Suivi {

    public static final int GARDES = 100;

    /** Compteur Prometheus bf_traitements_total{etape, resultat=ok|erreur} : base des alertes sur les erreurs. */
    private final MeterRegistry registre;

    public Suivi(MeterRegistry registre) {
        this.registre = registre;
    }

    public record EnCours(String fichier, String etape, LocalDateTime depuis) {
        public long secondes() {
            return Duration.between(depuis, LocalDateTime.now()).toSeconds();
        }
    }

    public record Termine(String fichier, String etape, LocalDateTime debut, LocalDateTime fin, String resultat,
                          boolean erreur) {
        public long secondes() {
            return Duration.between(debut, fin).toSeconds();
        }
    }

    private final Map<String, EnCours> enCours = new ConcurrentHashMap<>();
    private final Deque<Termine> termines = new ArrayDeque<>();

    /** Exécute une étape en la montrant « en cours » ; le résultat est résumé par {@code resume}. */
    public <T, E extends Exception> T suivre(String fichier, String etape, Etape<T, E> travail,
                                             Function<T, String> resume) throws E {
        String cle = etape + "|" + fichier + "|" + System.nanoTime();
        EnCours e = new EnCours(fichier, etape, LocalDateTime.now());
        enCours.put(cle, e);
        try {
            T r = travail.faire();
            terminer(e, r == null ? "—" : resume.apply(r), false);
            return r;
        } catch (Exception ex) {
            terminer(e, "erreur : " + ex.getMessage(), true);
            throw ex;
        } finally {
            enCours.remove(cle);
        }
    }

    @FunctionalInterface
    public interface Etape<T, E extends Exception> {
        T faire() throws E;
    }

    private synchronized void terminer(EnCours e, String resultat, boolean erreur) {
        termines.addFirst(new Termine(e.fichier(), e.etape(), e.depuis(), LocalDateTime.now(), resultat, erreur));
        Counter.builder("bf_traitements").description("Traitements de PDF terminés, par étape et résultat")
                .tag("etape", e.etape()).tag("resultat", erreur ? "erreur" : "ok").register(registre).increment();
        while (termines.size() > GARDES) {
            termines.removeLast();
        }
    }

    public List<EnCours> enCours() {
        return enCours.values().stream().sorted(Comparator.comparing(EnCours::depuis)).toList();
    }

    public synchronized List<Termine> termines() {
        return new ArrayList<>(termines);
    }
}
