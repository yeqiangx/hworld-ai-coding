package hotel;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;

class TermsTest {
    final LocalDate day = LocalDate.of(2030, 1, 1);
    final Settings rules = new Settings("14:00", "12:00", "18:00", 2, "12:00");

    @ParameterizedTest
    @CsvSource({"星,18,12", "银,19,13", "玫瑰金,19,13", "金,20,14", "铂金,20,14"})
    void ac21_22_personalAndProxy(String level, int hold, int out) {
        var guest = new User("member", "GUEST", "测试", "13800000001", level, null, null);
        var self = Terms.quote(rules, day, day.plusDays(1), guest, false, day.atStartOfDay());
        assertThat(self.holdUntil()).isEqualTo(day.atTime(hold, 0));
        assertThat(self.checkOutAt()).isEqualTo(day.plusDays(1).atTime(out, 0));
        assertThat(self.deadline()).isEqualTo(day.plusDays(1).atTime(12, 0));
        var proxy = Terms.quote(rules, day, day.plusDays(1), guest, true, day.atStartOfDay());
        assertThat(proxy.holdUntil()).isEqualTo(day.atTime(18, 0));
        assertThat(proxy.checkOutAt()).isEqualTo(day.plusDays(1).atTime(12, 0));
    }

    @Test
    void ac11_eveningAndCap() {
        var next = day.plusDays(1);
        var settings = new Settings("14:00", "12:00", "19:00", 2, "12:00");
        assertThat(Terms.quote(settings, day, next, null, false, day.atTime(19, 0)).holdUntil())
                .isEqualTo(day.atTime(21, 0));
        assertThat(
                        Terms.quote(settings, day, next, null, false, day.atTime(23, 30, 59))
                                .holdUntil())
                .isEqualTo(next.atTime(1, 30));
        var longHold = new Settings("14:00", "12:00", "19:00", 48, "15:00");
        assertThat(Terms.quote(longHold, day, next, null, false, day.atTime(23, 30)).holdUntil())
                .isEqualTo(next.atTime(12, 0));
    }
}
