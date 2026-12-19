package ch.hotel.tri.supervision;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Lit les règles et les alertes de Prometheus (API /api/v1/rules, lecture seule) pour la page
 * Alerting > Alertes. Les règles elles-mêmes sont dans k8s/supervision/alertes.yml.
 */
@Component
public class Alertes {

    /** État d'une règle : ok (inactive), en attente (pending : condition vraie, durée pas atteinte), déclenchée (firing). */
    public record Regle(String groupe, String nom, String severite, String etat, String resume, String description,
                        String expression, long pendantSecondes, List<Active> actives, String erreur) {
        public String etatLibelle() {
            return switch (etat) {
                case "firing" -> "déclenchée";
                case "pending" -> "en attente";
                default -> "ok";
            };
        }
    }

    /** Une alerte en cours (une règle peut en avoir plusieurs, par exemple une par service). */
    public record Active(String regle, String severite, String etat, String resume, String description,
                         java.time.LocalDateTime depuis, String valeur) {
        public String etatLibelle() {
            return "firing".equals(etat) ? "déclenchée" : "en attente";
        }
    }

    public record Bilan(List<Regle> regles, List<Active> actives, long declenchees, long enAttente, long ok,
                        String erreur) {
        public Map<String, List<Regle>> parGroupe() {
            Map<String, List<Regle>> m = new LinkedHashMap<>();
            regles.forEach(r -> m.computeIfAbsent(r.groupe(), k -> new ArrayList<>()).add(r));
            return m;
        }
    }

    private static final Map<String, Integer> ORDRE = Map.of("critique", 0, "attention", 1, "info", 2);

    private final String prometheus;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private volatile Bilan dernier;
    private volatile long lu;

    public Alertes(@Value("${tri.prometheus.interne:http://prometheus:9090}") String prometheus, ObjectMapper json) {
        this.prometheus = prometheus.replaceAll("/+$", "");
        this.json = json;
    }

    /** Bilan gardé 20 secondes (le menu affiche le nombre d'alertes déclenchées sur chaque page). */
    public Bilan bilan() {
        if (dernier == null || System.currentTimeMillis() - lu > 20_000) {
            dernier = lire();
            lu = System.currentTimeMillis();
        }
        return dernier;
    }

    public Bilan lireMaintenant() {
        dernier = lire();
        lu = System.currentTimeMillis();
        return dernier;
    }

    Bilan lire() {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(prometheus + "/api/v1/rules?type=alert"))
                    .timeout(Duration.ofSeconds(5)).GET().build();
            HttpResponse<String> rep = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (rep.statusCode() != 200) {
                return vide("Prometheus a répondu " + rep.statusCode());
            }
            return analyser(json.readTree(rep.body()));
        } catch (Exception e) {
            return vide("Prometheus est injoignable (" + e.getClass().getSimpleName() + ")");
        }
    }

    Bilan analyser(JsonNode racine) {
        List<Regle> regles = new ArrayList<>();
        List<Active> actives = new ArrayList<>();
        for (JsonNode g : racine.path("data").path("groups")) {
            for (JsonNode r : g.path("rules")) {
                String sev = r.path("labels").path("severite").asText("info");
                List<Active> ici = new ArrayList<>();
                for (JsonNode a : r.path("alerts")) {
                    ici.add(new Active(r.path("name").asText(), sev, a.path("state").asText(),
                            a.path("annotations").path("resume").asText(r.path("name").asText()),
                            a.path("annotations").path("description").asText(""),
                            date(a.path("activeAt").asText(null)), valeur(a.path("value").asText(""))));
                }
                actives.addAll(ici);
                regles.add(new Regle(g.path("name").asText(), r.path("name").asText(), sev,
                        r.path("state").asText("inactive"),
                        r.path("annotations").path("resume").asText(""),
                        r.path("annotations").path("description").asText(""),
                        r.path("query").asText(""), r.path("duration").asLong(0), ici,
                        "err".equals(r.path("health").asText()) ? r.path("lastError").asText("") : null));
            }
        }
        actives.sort(Comparator.comparing((Active a) -> "firing".equals(a.etat()) ? 0 : 1)
                .thenComparing(a -> ORDRE.getOrDefault(a.severite(), 3)));
        long declenchees = regles.stream().filter(r -> "firing".equals(r.etat())).count();
        long attente = regles.stream().filter(r -> "pending".equals(r.etat())).count();
        return new Bilan(regles, actives, declenchees, attente, regles.size() - declenchees - attente, null);
    }

    private static Bilan vide(String erreur) {
        return new Bilan(List.of(), List.of(), 0, 0, 0, erreur);
    }

    private static java.time.LocalDateTime date(String iso) {
        if (iso == null || iso.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
        } catch (Exception e) {
            return null;
        }
    }

    private static String valeur(String v) {
        try {
            double d = Double.parseDouble(v);
            return d == Math.rint(d) ? String.valueOf((long) d) : String.format(java.util.Locale.ROOT, "%.2f", d);
        } catch (Exception e) {
            return v;
        }
    }
}
