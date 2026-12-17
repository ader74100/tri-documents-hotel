package ch.hotel.tri;

import static org.assertj.core.api.Assertions.assertThat;

import ch.hotel.tri.web.Formats;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class FormatsTest {
    Formats f = new Formats();

    @Test
    void montantsSuisses() {
        assertThat(f.chf(new BigDecimal("10430"))).isEqualTo("10'430.00");
        assertThat(f.chf(new BigDecimal("-400"))).isEqualTo("-400.00");
        assertThat(f.chf(new BigDecimal("1568.95"))).isEqualTo("1'568.95");
        assertThat(f.chf(null)).isEqualTo("–");
    }

    @Test
    void dates() {
        assertThat(f.date(LocalDate.of(2026, 12, 7))).isEqualTo("07.12.2026");
    }
}
