package ch.hotel.tri.web;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import org.springframework.stereotype.Component;

/** Formats suisses utilisés dans les pages : 07.12.2026 et 2'954.35. Appelé par ${@formats...}. */
@Component("formats")
public class Formats {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter HORODATAGE = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    public String date(LocalDate d) {
        return d == null ? "–" : d.format(DATE);
    }

    private static final DateTimeFormatter HEURE = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter HORODATAGE_SECONDES = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss");

    public String heure(LocalDateTime d) {
        return d == null ? "–" : d.format(HEURE);
    }

    public String horodatageSecondes(LocalDateTime d) {
        return d == null ? "–" : d.format(HORODATAGE_SECONDES);
    }

    public String horodatage(LocalDateTime d) {
        return d == null ? "–" : d.format(HORODATAGE);
    }

    /** Horodatage lu tel quel dans la base (Timestamp ou LocalDateTime). */
    public String horodatage(Object d) {
        if (d instanceof java.sql.Timestamp t) {
            return horodatage(t.toLocalDateTime());
        }
        return d instanceof LocalDateTime l ? horodatage(l) : (d == null ? "–" : d.toString());
    }

    public String chf(BigDecimal v) {
        if (v == null) {
            return "–";
        }
        String s = v.setScale(2, RoundingMode.HALF_UP).toPlainString();
        boolean negatif = s.startsWith("-");
        if (negatif) {
            s = s.substring(1);
        }
        int point = s.indexOf('.');
        StringBuilder entier = new StringBuilder(s.substring(0, point));
        for (int i = entier.length() - 3; i > 0; i -= 3) {
            entier.insert(i, '\'');
        }
        return (negatif ? "-" : "") + entier + s.substring(point);
    }

    public String nombre(BigDecimal v) {
        return v == null ? "–" : v.stripTrailingZeros().toPlainString();
    }
}
