package hotel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.*;

@SpringBootTest(
        properties =
                "spring.datasource.url=jdbc:h2:mem:storelocks;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000")
@AutoConfigureMockMvc
class StoreLockTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired ObjectMapper mapper;

    @Test
    void ac04_otherHotelCanCommitWhileFirstHotelIsLocked() throws Exception {
        var login =
                mvc.perform(
                                post("/api/login")
                                        .contentType("application/json")
                                        .content(
                                                """
{"username":"desk2","password":"Stay2026!","role":"STAFF"}
"""))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse();
        String auth =
                "Bearer "
                        + mapper.readTree(login.getContentAsByteArray()).required("token").asText();
        try (var pool = Executors.newSingleThreadExecutor()) {
            tx.executeWithoutResult(
                    transaction -> {
                        assertThat(
                                        jdbc.queryForObject(
                                                "select id from hotels where id='1' for update",
                                                String.class))
                                .isEqualTo("1");
                        var write =
                                pool.submit(
                                        () ->
                                                mvc.perform(
                                                                put("/api/settings")
                                                                        .header(
                                                                                "Authorization",
                                                                                auth)
                                                                        .contentType(
                                                                                "application/json")
                                                                        .content(
                                                                                """
{"version":0,"checkIn":"14:00","checkOut":"12:00","hold":"19:30","lateHours":3,"cutoff":"12:00"}
"""))
                                                        .andExpect(status().isOk())
                                                        .andExpect(
                                                                jsonPath("$.hold").value("19:30")));
                        try {
                            write.get(4, TimeUnit.SECONDS);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw new AssertionError(e);
                        } catch (ExecutionException | TimeoutException e) {
                            throw new AssertionError("甲店持锁时乙店未能独立完成设置更新", e);
                        }
                    });
        }
        mvc.perform(get("/api/board").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.settings.hold").value("19:30"));
    }

    @Autowired Store store;

    @Test
    void readerSeesConsistentSnapshotWhileWriterCommits() {
        try (var pool = Executors.newSingleThreadExecutor()) {
            store.read(
                    "3",
                    (db, at) -> {
                        String sql =
                                "select version from rooms where hotel_id='3' and room_no='304'";
                        int old = jdbc.queryForObject(sql, Integer.class);
                        var write =
                                pool.submit(
                                        () ->
                                                store.write(
                                                        "3",
                                                        (other, now) -> {
                                                            other.hotel("3")
                                                                    .room("304")
                                                                    .change("DIRTY");
                                                            return null;
                                                        }));
                        try {
                            write.get(4, TimeUnit.SECONDS);
                        } catch (Exception ex) {
                            throw new AssertionError(ex);
                        }
                        assertThat(jdbc.queryForObject(sql, Integer.class)).isEqualTo(old);
                        return null;
                    });
        }
        assertThat(
                        jdbc.queryForObject(
                                "select status from rooms where hotel_id='3' and room_no='304'",
                                String.class))
                .isEqualTo("DIRTY");
    }

    @Test
    void failedAuditInsertRollsBackRoomUpdate() {
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () ->
                                store.write(
                                        "1",
                                        (db, at) -> {
                                            db.hotel("1").room("501").change("DIRTY");
                                            db.cleanings.add(
                                                    new Cleaning("1", "501", 2, "desk1", at));
                                            return null;
                                        }))
                .isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
        assertThat(
                        jdbc.queryForObject(
                                "select status from rooms where hotel_id='1' and room_no='501'",
                                String.class))
                .isEqualTo("CLEAN");
    }
}
