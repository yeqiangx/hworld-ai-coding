package hotel;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.nio.file.Path;
import java.time.*;
import java.util.Map;

class PersistenceTest {
    private Store open(Path dir, Clock clock) {
        var ds =
                new DriverManagerDataSource(
                        "jdbc:h2:file:" + dir.resolve("demo").toAbsolutePath(), "sa", "");
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(ds);
        var jdbc = new JdbcTemplate(ds);
        var repo = new Repository(jdbc, new ObjectMapper().findAndRegisterModules());
        var store = new Store(repo, jdbc, new DataSourceTransactionManager(ds), clock);
        store.initialize();
        return store;
    }

    @Test
    void fileReopenPreservesRequestAndTerms(@TempDir Path dir) {
        var zone = ZoneId.of("Asia/Shanghai");
        var clock = Clock.fixed(Instant.parse("2030-02-01T15:30:00Z"), zone);
        var store = open(dir, clock);
        var guest = Demo.account("guest4");
        var start = LocalDate.now(clock);
        var end = start.plusDays(2);
        var input =
                new Booking(
                        "1-0",
                        start,
                        end,
                        false,
                        guest.name(),
                        guest.phone(),
                        "retry",
                        259,
                        "2030-02-02T01:30:00",
                        "2030-02-01T14:00:00",
                        "2030-02-03T14:00:00",
                        "2030-02-02T12:00:00");
        var original = (Map<?, ?>) store.book(input, guest);
        var reopened = open(dir, Clock.offset(clock, Duration.ofMinutes(45)));
        var retry = (Map<?, ?>) reopened.book(input, guest);
        assertThat(retry.get("id")).isEqualTo(original.get("id"));
        assertThat(retry.get("total")).isEqualTo(518);
        assertThat(retry.get("holdUntil")).isEqualTo(LocalDateTime.parse(input.holdUntil()));
    }
}
