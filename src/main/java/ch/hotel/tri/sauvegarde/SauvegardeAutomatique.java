package ch.hotel.tri.sauvegarde;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Sauvegarde automatique du site (base + documents) chaque soir à 20h, heure suisse.
 * <ul>
 *   <li>rattrapage : si le PC était éteint à 20h, la sauvegarde manquée est faite au démarrage suivant ;</li>
 *   <li>conservation : les sauvegardes automatiques de plus de 3 jours sont effacées après chaque sauvegarde
 *       (manuelles comprises, choix de Redah ; tri.sauvegarde.purger-manuelles=false pour les garder) ;</li>
 *   <li>mesure Prometheus bf_sauvegarde_derniere_secondes (heure de la dernière sauvegarde réussie, automatique
 *       ou manuelle) : l'alerte « SauvegardeManquee » se déclenche après 26 h sans sauvegarde.</li>
 * </ul>
 */
@Component
public class SauvegardeAutomatique {

    private static final Logger LOG = LoggerFactory.getLogger(SauvegardeAutomatique.class);
    public static final LocalTime HEURE = LocalTime.of(20, 0);
    static final ZoneId SUISSE = ZoneId.of("Europe/Zurich");

    private final Sauvegardes sauvegardes;
    private final boolean active;
    private final int jours;
    private final boolean manuelles;
    private volatile String dernierResultat = "aucune sauvegarde automatique depuis le démarrage";

    public SauvegardeAutomatique(Sauvegardes sauvegardes, MeterRegistry registre,
                                 @Value("${tri.sauvegarde.automatique:true}") boolean active,
                                 @Value("${tri.sauvegarde.conservation-jours:3}") int jours,
                                 @Value("${tri.sauvegarde.purger-manuelles:true}") boolean manuelles) {
        this.sauvegardes = sauvegardes;
        this.active = active;
        this.jours = jours;
        this.manuelles = manuelles;
        Gauge.builder("bf_sauvegarde_derniere_secondes", this::derniereEnSecondes)
                .description("Heure (epoch, secondes) de la dernière sauvegarde du site, 0 s'il n'y en a aucune")
                .register(registre);
    }

    @Scheduled(cron = "0 0 20 * * *", zone = "Europe/Zurich")
    public void chaqueSoir() {
        if (active) {
            sauvegarder("sauvegarde de 20h");
        }
    }

    /** Rattrapage : pas de sauvegarde automatique depuis le dernier « 20h » passé (PC éteint à ce moment-là). */
    @EventListener(ApplicationReadyEvent.class)
    public void auDemarrage() {
        if (active && manquee(LocalDateTime.now(SUISSE))) {
            Thread.ofVirtual().name("sauvegarde-rattrapage").start(() -> sauvegarder("rattrapage au démarrage"));
        }
    }

    boolean manquee(LocalDateTime maintenant) {
        LocalDateTime attendu = LocalDateTime.of(maintenant.toLocalDate(), HEURE);
        if (maintenant.isBefore(attendu)) {
            attendu = attendu.minusDays(1);
        }
        LocalDateTime limite = attendu;
        try {
            return sauvegardes.liste().stream().noneMatch(s -> s.automatique() && !s.le().isBefore(limite));
        } catch (Exception e) {
            return false;
        }
    }

    public synchronized String sauvegarder(String raison) {
        try {
            var s = sauvegardes.sauvegarderSite(true);
            List<String> effaces = sauvegardes.purger(LocalDateTime.now(SUISSE).minusDays(jours), manuelles);
            dernierResultat = raison + " : " + s.nom() + (effaces.isEmpty() ? "" : " ; " + effaces.size() + " ancienne(s) effacée(s)");
            LOG.info("Sauvegarde automatique ({}) : {} ; effacées : {}", raison, s.nom(), effaces);
        } catch (Exception e) {
            dernierResultat = raison + " : ÉCHEC (" + e.getMessage() + ")";
            LOG.error("Sauvegarde automatique ({}) en échec", raison, e);
        }
        return dernierResultat;
    }

    /** Prochaine sauvegarde automatique (heure suisse). */
    public LocalDateTime prochaine() {
        LocalDateTime maintenant = LocalDateTime.now(SUISSE);
        LocalDateTime p = LocalDateTime.of(LocalDate.from(maintenant), HEURE);
        return maintenant.isBefore(p) ? p : p.plusDays(1);
    }

    public String dernierResultat() {
        return dernierResultat;
    }

    public boolean active() {
        return active;
    }

    public int jours() {
        return jours;
    }

    public boolean manuelles() {
        return manuelles;
    }

    private double derniereEnSecondes() {
        try {
            return sauvegardes.liste().stream().findFirst()
                    .map(s -> (double) s.le().atZone(SUISSE).toEpochSecond()).orElse(0.0);
        } catch (Exception e) {
            return Double.NaN;
        }
    }
}
