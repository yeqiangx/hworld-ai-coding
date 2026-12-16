package hotel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.*;
import org.springframework.context.annotation.*;
import org.springframework.test.web.servlet.MockMvc;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:journeys;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class JourneyTest {
    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    static volatile Instant instant;

    static {
        at("2030-01-01T08:00");
    }

    static void at(String time) {
        instant = LocalDateTime.parse(time).atZone(ZONE).toInstant();
    }

    @TestConfiguration
    static class Time {
        @Bean
        @Primary
        Clock testClock() {
            return new Clock() {
                public ZoneId getZone() {
                    return ZONE;
                }

                public Clock withZone(ZoneId zone) {
                    return Clock.fixed(instant, zone);
                }

                public Instant instant() {
                    return JourneyTest.instant;
                }
            };
        }
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    String guest, second, staff, external;
    int typeIndex;

    record Reply(int code, JsonNode data) {
        JsonNode ok() {
            assertThat(code).as(data.toString()).isBetween(200, 299);
            return data;
        }

        void denied() {
            assertThat(code).isBetween(400, 499);
            assertThat(data.path("message").asText()).isNotBlank();
        }
    }

    Reply call(String token, String path, Object body) throws Exception {
        String url = "/api/" + path;
        var req =
                body == null
                        ? get(url)
                        : post(url)
                                .contentType("application/json")
                                .content(mapper.writeValueAsBytes(body));
        if (token != null) req.header("Authorization", "Bearer " + token);
        var response = mvc.perform(req).andReturn().getResponse();
        return new Reply(response.getStatus(), mapper.readTree(response.getContentAsByteArray()));
    }

    String login(String user) throws Exception {
        return call(
                        null,
                        "login",
                        Map.of(
                                "username",
                                user,
                                "password",
                                "Stay2026!",
                                "role",
                                user.startsWith("desk") ? "STAFF" : "GUEST"))
                .ok()
                .required("token")
                .asText();
    }

    @BeforeAll
    void loginAccounts() throws Exception {
        guest = login("guest1");
        second = login("guest2");
        staff = login("desk1");
        external = login("desk2");
    }

    JsonNode hotel(String token, String start, String end, boolean other) throws Exception {
        for (var h :
                call(token, "hotels?start=" + start + "&end=" + end + "&other=" + other, null).ok())
            if ("1".equals(h.path("id").asText())) return h;
        throw new AssertionError("酒店1缺失");
    }

    ObjectNode quote(String start, String end) throws Exception {
        var h = hotel(guest, start, end, true);
        var type = h.required("types").required(typeIndex);
        var request =
                mapper.createObjectNode()
                        .put("start", start)
                        .put("end", end)
                        .put("other", true)
                        .put("typeId", type.required("id").asText())
                        .put("price", type.required("price").asInt())
                        .put("guestName", "测试住客")
                        .put("guestPhone", "13800000001")
                        .put("requestId", UUID.randomUUID().toString());
        for (String field : List.of("checkInAt", "checkOutAt", "holdUntil", "deadline"))
            request.set(field, h.required("terms").required(field));
        return request;
    }

    String reserve(ObjectNode request) throws Exception {
        return "orders/"
                + call(
                                guest,
                                "orders",
                                request.deepCopy().put("requestId", UUID.randomUUID().toString()))
                        .ok()
                        .required("id")
                        .asText();
    }

    List<Reply> race(Callable<Reply> a, Callable<Reply> b) throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var left =
                    executor.submit(
                            () -> {
                                barrier.await();
                                return a.call();
                            });
            var right =
                    executor.submit(
                            () -> {
                                barrier.await();
                                return b.call();
                            });
            return List.of(left.get(10, TimeUnit.SECONDS), right.get(10, TimeUnit.SECONDS));
        }
    }

    @Test
    @org.junit.jupiter.api.Order(1)
    void ac03_04_13_lastRoomAndRetry() throws Exception {
        String start = "2030-01-15", end = "2030-01-17";
        var request = quote(start, end);
        var retries =
                race(() -> call(guest, "orders", request), () -> call(guest, "orders", request));
        var order = retries.getFirst().ok();
        assertThat(retries.getLast().ok().required("id")).isEqualTo(order.required("id"));
        assertThat(order.has("roomNo")).isFalse();
        String lookup = "orders/by-request/" + request.required("requestId").asText();
        assertThat(call(guest, lookup, null).ok()).isEqualTo(order);
        assertThat(call(second, lookup, null).code()).isEqualTo(404);
        assertThat(call(staff, lookup, null).code()).isEqualTo(404);
        assertThat(call(guest, lookup + "-unknown", null).code()).isEqualTo(404);
        String path = "orders/" + order.required("id").asText();
        for (String token : List.of(second, external)) {
            call(token, path, null).denied();
            call(token, path + "/cancel", Map.of("reason", "测试")).denied();
        }
        call(guest, "board", null).denied();
        int left =
                hotel(guest, start, end, true)
                        .required("types")
                        .required(0)
                        .required("available")
                        .asInt();
        assertThat(left).isPositive();
        for (int i = 1; i < left; i++) reserve(request);
        var other = request.deepCopy().put("requestId", UUID.randomUUID().toString());
        var results = race(() -> call(guest, "orders", other), () -> call(second, "orders", other));
        assertThat(results.stream().filter(r -> r.code() < 300).count()).isOne();
        results.stream().filter(r -> r.code() >= 300).forEach(Reply::denied);
        assertThat(hotel(guest, start, end, true).at("/types/0/available").asInt(-1)).isZero();
    }

    Map<String, Object> check(String room) {
        return Map.of("roomNo", room, "verified", true, "guestName", "测试住客");
    }

    JsonNode room(String no) throws Exception {
        for (var r : call(staff, "board", null).ok().required("rooms"))
            if (no.equals(r.path("roomNo").asText())) return r;
        throw new AssertionError(no);
    }

    @Test
    @org.junit.jupiter.api.Order(2)
    void ac09_10_19_24_27_midnightAndCleaning() throws Exception {
        at("2030-02-01T13:59");
        loginAccounts();
        var request = quote("2030-02-01", "2030-02-04");
        String a = reserve(request), b = reserve(quote("2030-02-01", "2030-02-02"));
        String original = call(staff, a, null).ok().required("roomNo").asText();
        String blocked = call(staff, b, null).ok().required("roomNo").asText();
        call(staff, a + "/check-in", check(original)).denied();
        at("2030-02-01T18:00");
        assertThat(call(guest, a, null).ok().required("overdue").asBoolean()).isTrue();
        call(staff, a + "/extend", Map.of("holdUntil", "2030-02-02T02:00:00")).ok();
        at("2030-02-02T01:00");
        loginAccounts();
        call(staff, a + "/check-in", check(blocked)).denied();
        assertThat(call(staff, a + "/check-in", check(original)).ok().required("roomNo").asText())
                .isEqualTo(original);
        call(staff, a + "/check-out", Map.of()).denied();
        at("2030-02-02T12:00");
        assertThat(call(guest, b, null).ok().required("status").asText()).isEqualTo("NO_SHOW");
        at("2030-02-04T06:00");
        loginAccounts();
        call(staff, a + "/check-out", Map.of()).ok();
        at("2030-02-04T07:00");
        var dirty = room(original);
        assertThat(dirty.required("status").asText()).isEqualTo("DIRTY");
        var version = Map.of("version", dirty.required("version").asInt());
        String clean = "rooms/" + original + "/clean";
        call(staff, clean, version).ok();
        call(staff, clean, version).denied();
        assertThat(room(original).required("status").asText()).isEqualTo("CLEAN");
    }

    @Test
    @org.junit.jupiter.api.Order(3)
    void ac26_waitSurvivesDeadline() throws Exception {
        typeIndex = 2;
        at("2030-03-01T14:00");
        loginAccounts();
        var request = quote("2030-03-01", "2030-03-02");
        int count = hotel(guest, "2030-03-01", "2030-03-02", true).at("/types/2/available").asInt();
        var occupants = new HashMap<String, String>();
        for (int i = 0; i < count; i++) {
            String stay = reserve(request);
            String no = call(staff, stay, null).ok().required("roomNo").asText();
            call(staff, stay + "/check-in", check(no)).ok();
            occupants.put(no, stay);
        }
        var booking = quote("2030-03-02", "2030-03-05");
        String next = reserve(booking);
        String waiting = "orders/" + call(guest, "orders", booking).ok().required("id").asText();
        String no = call(staff, next, null).ok().required("roomNo").asText();
        at("2030-03-02T14:00");
        loginAccounts();
        call(staff, next + "/check-in", check(no)).denied();
        call(staff, next + "/wait", Map.of("verified", true, "guestName", "测试住客", "reason", "前客未退"))
                .ok();
        call(guest, next + "/cancel", Map.of("reason", "测试")).denied();
        at("2030-03-02T18:00");
        String desk = login("desk1");
        String cancel = waiting + "/cancel";
        var timeout = Map.of("intent", "NO_ARRIVAL", "reason", "401 房超时");
        var gaveUp = Map.of("intent", "GUEST_GAVE_UP", "reason", "401 房放弃");
        assertThat(call(desk, cancel, gaveUp).code()).isEqualTo(409);
        call(
                        staff,
                        waiting + "/wait",
                        Map.of("verified", true, "guestName", "测试住客", "reason", "401 房前客未退"))
                .ok();
        assertThat(call(desk, cancel, timeout).code()).isEqualTo(409);
        call(desk, cancel, Map.of("reason", "过时")).denied();
        call(desk, cancel, Map.of("intent", "GUEST_GAVE_UP")).denied();
        var pending = call(guest, waiting, null).ok();
        assertThat(pending.required("waiting").asBoolean()).isTrue();
        assertThat(pending.has("arrivalReason")).isFalse();
        var internal = call(staff, cancel, gaveUp).ok();
        assertThat(internal.required("cancelReason").asText()).isEqualTo("401 房放弃");
        assertThat(call(desk, waiting, null).ok().required("arrivalReason").asText())
                .isEqualTo("401 房前客未退");
        var history = call(guest, waiting, null).ok();
        assertThat(history.required("cancelReason").asText()).isEqualTo("到店后客人放弃");
        assertThat(history.required("cancelledAt")).isEqualTo(internal.required("cancelledAt"));
        assertThat(call(guest, "orders", null).ok().toString())
                .doesNotContain("401 房", "arrivalReason", "roomNo");
        assertThat(call(guest, "orders/by-request/" + booking.get("requestId").asText(), null).ok())
                .isEqualTo(history);
        assertThat(call(guest, "orders", booking).ok()).isEqualTo(history);
        jdbc.update("update orders set cancel_intent=null where id=?", history.get("id").asText());
        assertThat(call(guest, waiting, null).ok()).isEqualTo(history);
        at("2030-03-03T12:00");
        loginAccounts();
        assertThat(call(guest, next, null).ok().required("waiting").asBoolean()).isTrue();
        call(staff, occupants.get(no) + "/check-out", Map.of()).ok();
        call(staff, next + "/check-in", check(no)).denied();
        var clean = Map.of("version", room(no).required("version").asInt());
        call(staff, "rooms/" + no + "/clean", clean).ok();
        call(staff, next + "/check-in", check(no)).ok();
        call(staff, "rooms/" + no + "/clean", clean).denied();
        assertThat(room(no).required("status").asText()).isEqualTo("OCCUPIED");
    }

    @Test
    @org.junit.jupiter.api.Order(4)
    void ac29_concurrentReassignment() throws Exception {
        typeIndex = 1;
        at("2030-04-01T14:00");
        loginAccounts();
        var request = quote("2030-04-01", "2030-04-02");
        String a = reserve(request), b = reserve(request);
        var choices = call(staff, a + "/rooms", null).ok();
        String original = call(staff, a, null).ok().required("roomNo").asText();
        String originalB = call(staff, b, null).ok().required("roomNo").asText();
        var rooms = mapper.convertValue(choices, String[].class);
        String target =
                Arrays.stream(rooms).filter(no -> !original.equals(no)).findFirst().orElseThrow();
        var results =
                race(
                        () -> call(staff, a + "/check-in", check(target)),
                        () -> call(staff, b + "/check-in", check(target)));
        assertThat(results.stream().filter(r -> r.code() < 300).count()).isOne();
        results.stream().filter(r -> r.code() >= 300).forEach(Reply::denied);
        assertThat(room(target).required("status").asText()).isEqualTo("OCCUPIED");
        boolean firstWon = results.getFirst().code() == 200;
        var loser = call(staff, firstWon ? b : a, null).ok();
        assertThat(loser.required("status").asText()).isEqualTo("RESERVED");
        assertThat(loser.required("roomNo").asText()).isEqualTo(firstWon ? originalB : original);
    }

    @Test
    @org.junit.jupiter.api.Order(5)
    void ac14_cancelAndCheckInHaveOneWinner() throws Exception {
        typeIndex = 0;
        at("2030-05-01T14:00");
        loginAccounts();
        String path = reserve(quote("2030-05-01", "2030-05-02"));
        String no = call(staff, path, null).ok().required("roomNo").asText();
        var results =
                race(
                        () -> call(guest, path + "/cancel", Map.of("reason", "住客主动取消")),
                        () -> call(staff, path + "/check-in", check(no)));
        boolean cancelled = results.getFirst().code() == 200;
        String expected = cancelled ? "CANCELLED" : "CHECKED_IN";
        results.get(cancelled ? 1 : 0).denied();
        assertThat(results.get(cancelled ? 0 : 1).ok().required("status").asText())
                .isEqualTo(expected);
        assertThat(call(guest, path, null).ok().required("status").asText()).isEqualTo(expected);
        assertThat(room(no).required("status").asText())
                .isEqualTo(cancelled ? "CLEAN" : "OCCUPIED");
    }

    Reply changeSettings(String token, ObjectNode settings) throws Exception {
        var response =
                mvc.perform(
                                put("/api/settings")
                                        .header("Authorization", "Bearer " + token)
                                        .contentType("application/json")
                                        .content(mapper.writeValueAsBytes(settings)))
                        .andReturn()
                        .getResponse();
        return new Reply(response.getStatus(), mapper.readTree(response.getContentAsByteArray()));
    }

    @Test
    @org.junit.jupiter.api.Order(8)
    void ac04_concurrentSettings() throws Exception {
        var original = (ObjectNode) call(staff, "board", null).ok().required("settings");
        var other = call(external, "board", null).ok().required("settings");
        assertThat(original.required("version").asInt()).isZero();
        var missing = original.deepCopy();
        missing.remove("version");
        changeSettings(staff, missing).denied();
        changeSettings(staff, original.deepCopy().put("version", 0.5)).denied();
        var active = reserve(quote("2030-08-01", "2030-08-02"));
        var cancelled = call(guest, active + "/cancel", Map.of()).ok();
        assertThat(cancelled.required("cancelReason").asText()).isEqualTo("住客主动取消");
        jdbc.update(
                "update orders set cancel_intent=null where id=?", cancelled.get("id").asText());
        assertThat(call(guest, active, null).ok()).isEqualTo(cancelled);
        var results =
                race(
                        () -> changeSettings(staff, original.deepCopy().put("hold", "19:00")),
                        () -> changeSettings(staff, original.deepCopy().put("hold", "20:00")));
        assertThat(results.stream().map(Reply::code)).containsExactlyInAnyOrder(200, 409);
        var updated = results.stream().filter(r -> r.code() == 200).findFirst().orElseThrow().ok();
        assertThat(updated.required("version").asInt()).isOne();
        assertThat(call(staff, "board", null).ok().required("settings")).isEqualTo(updated);
        assertThat(hotel(guest, "2030-08-01", "2030-08-02", true).required("settings"))
                .isEqualTo(updated);
        assertThat(call(external, "board", null).ok().required("settings")).isEqualTo(other);
    }

    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Test
    @org.junit.jupiter.api.Order(7)
    void ac07_12_14_identityReassignmentAndLateCancellation() throws Exception {
        typeIndex = 1;
        at("2030-07-01T14:00");
        loginAccounts();
        var request = quote("2030-07-01", "2030-07-02");
        String path = reserve(request);
        String no = call(staff, path, null).ok().required("roomNo").asText();
        var options = mapper.convertValue(call(staff, path + "/rooms", null).ok(), String[].class);
        String alternate =
                Arrays.stream(options).filter(n -> !n.equals(no)).findFirst().orElseThrow();
        call(
                        staff,
                        path + "/check-in",
                        Map.of("roomNo", no, "verified", false, "guestName", "测试住客"))
                .denied();
        call(staff, path + "/check-in", Map.of("roomNo", no, "verified", true, "guestName", "姓名错误"))
                .denied();
        call(staff, path + "/check-in", check("501")).denied();
        assertThat(call(staff, path, null).ok().required("roomNo").asText()).isEqualTo(no);
        call(staff, path + "/check-in", check(alternate)).ok();
        call(staff, path + "/check-in", check(alternate)).denied();
        assertThat(room(no).required("status").asText()).isEqualTo("CLEAN");
        assertThat(room(alternate).required("status").asText()).isEqualTo("OCCUPIED");
        String delayed = reserve(request);
        var reason = Map.of("intent", "NO_ARRIVAL", "reason", "401 房超时");
        call(staff, delayed + "/cancel", reason).denied();
        at("2030-07-01T18:00");
        call(staff, delayed + "/cancel", Map.of("intent", "NO_ARRIVAL", "reason", " ")).denied();
        call(staff, delayed + "/cancel", Map.of("reason", "超时")).denied();
        call(staff, delayed + "/cancel", reason).ok();
        call(staff, delayed + "/cancel", reason).denied();
        call(staff, delayed + "/check-in", check(no)).denied();
        call(staff, delayed + "/extend", Map.of("holdUntil", "2030-07-01T21:00:00")).denied();
        var cancelled = call(guest, delayed, null).ok();
        assertThat(cancelled.required("cancelReason").asText()).isEqualTo("超保留未到店");
        assertThat(cancelled.required("cancelledAt").asText()).isEqualTo("2030-07-01T18:00:00");
        jdbc.update(
                "update orders set cancel_intent=null where id=?", cancelled.get("id").asText());
        assertThat(call(guest, delayed, null).ok()).isEqualTo(cancelled);
        at("2030-07-02T06:00");
        call(staff, path + "/check-out", Map.of()).ok();
        call(staff, path + "/check-out", Map.of()).denied();
        var version = Map.of("version", room(alternate).required("version").asInt());
        call(external, "rooms/" + alternate + "/clean", version).denied();
        assertThat(room(alternate).required("status").asText()).isEqualTo("DIRTY");
    }

    @Test
    @org.junit.jupiter.api.Order(6)
    void ac13_crossStoreUniqueAndScheduledExpiry() throws Exception {
        typeIndex = 0;
        at("2030-06-01T14:00");
        var first = quote("2030-06-01", "2030-06-04");
        var secondType =
                call(guest, "hotels?start=2030-06-01&end=2030-06-04&other=true", null)
                        .ok()
                        .required(1)
                        .required("types")
                        .required(0);
        var other =
                first.deepCopy()
                        .put("typeId", secondType.required("id").asText())
                        .put("price", secondType.required("price").asInt());
        var result = race(() -> call(guest, "orders", first), () -> call(guest, "orders", other));
        assertThat(result.stream().map(Reply::code)).containsExactlyInAnyOrder(200, 409);
        String id =
                result.stream()
                        .filter(r -> r.code() == 200)
                        .findFirst()
                        .orElseThrow()
                        .ok()
                        .required("id")
                        .asText();
        assertThat(
                        jdbc.queryForObject(
                                "select count(*) from orders where request_id=?",
                                Integer.class,
                                first.required("requestId").asText()))
                .isOne();
        at("2030-06-02T12:00");
        org.awaitility.Awaitility.await()
                .atMost(5, TimeUnit.SECONDS)
                .untilAsserted(
                        () ->
                                assertThat(
                                                jdbc.queryForObject(
                                                        "select status from orders where id=?",
                                                        String.class,
                                                        id))
                                        .isEqualTo("NO_SHOW"));
    }
}
