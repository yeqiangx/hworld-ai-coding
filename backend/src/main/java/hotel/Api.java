package hotel;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.servlet.http.*;

import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.bcrypt.BCrypt;
import org.springframework.web.bind.annotation.*;

import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@RestController
@RequestMapping("/api")
class Api {
    private static final String HASH =
            "$2a$10$gsE2xeoPnoXN5KAfDteU.OQg6Z2GyY6oP6uxdY/AKRg3JpHQb3DCS";

    record Session(User user, Instant until) {}

    record Login(String username, String password, String role) {}

    record Action(
            String roomNo,
            Boolean verified,
            String guestName,
            String reason,
            String holdUntil,
            String intent) {}

    record Clean(int version) {}

    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private final Store store;
    private final HttpServletRequest request;

    Api(Store store, HttpServletRequest request) {
        this.store = store;
        this.request = request;
    }

    @ModelAttribute
    void protect(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }

    private String key() {
        return request.getHeader("Authorization");
    }

    private User user() {
        Session s = key() == null ? null : sessions.get(key());
        if (s == null || !Instant.now().isBefore(s.until())) throw new Failure(401, "请重新登录");
        return s.user();
    }

    private User role(boolean staff) {
        User u = user();
        if (u.staff() != staff) throw new Failure(403, "当前身份无权操作");
        return u;
    }

    @GetMapping("/meta")
    Object meta() {
        return Map.of("now", store.now(), "cities", List.of("上海", "杭州"));
    }

    @PostMapping("/login")
    Object login(@RequestBody Login l) {
        User u = Demo.account(l.username());
        if (u == null
                || !u.role().equals(l.role())
                || l.password() == null
                || l.password().length() > 64
                || !BCrypt.checkpw(l.password(), HASH)) throw new Failure(401, "账户、身份或密码错误");
        Instant now = Instant.now();
        sessions.values().removeIf(s -> !now.isBefore(s.until()));
        String token = UUID.randomUUID().toString();
        sessions.put("Bearer " + token, new Session(u, now.plusSeconds(43200)));
        return Map.of("token", token, "user", u);
    }

    @GetMapping("/me")
    User me() {
        return user();
    }

    @PostMapping("/logout")
    Object logout() {
        user();
        sessions.remove(key());
        return Map.of("ok", true);
    }

    @GetMapping("/hotels")
    Object hotels(
            @RequestParam LocalDate start,
            @RequestParam LocalDate end,
            @RequestParam(defaultValue = "") String city,
            @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "false") boolean other) {
        User u = key() == null ? null : role(false);
        return store.read(
                null,
                (db, now) -> {
                    Inventory.dates(start, end, now);
                    return db.hotels.stream()
                            .filter(
                                    h ->
                                            (city.isBlank() || city.equals(h.city))
                                                    && h.name.contains(q.strip()))
                            .map(
                                    h ->
                                            Views.hotel(
                                                    db,
                                                    h,
                                                    Terms.quote(
                                                            h.settings, start, end, u, other, now),
                                                    now))
                            .toList();
                });
    }

    @PostMapping("/orders")
    Object book(@RequestBody Booking b) {
        User u = role(false);
        return store.book(b, u);
    }

    @GetMapping("/orders")
    Object list() {
        User u = user();
        return store.read(
                u.hotelId(),
                (db, now) ->
                        db.orders.stream()
                                .filter(o -> o.visible(u))
                                .map(o -> Views.order(o, u.staff(), now))
                                .toList());
    }

    private Order find(Inventory db, User u, String id) {
        return db.orders.stream()
                .filter(o -> o.id.equals(id) && o.visible(u))
                .findFirst()
                .orElseThrow(() -> new Failure(404, "未找到订单"));
    }

    @GetMapping("/orders/by-request/{requestId}")
    Object byRequest(@PathVariable String requestId) {
        User u = user();
        if (u.staff()) throw new Failure(404, "未找到订单");
        return store.read(
                u.hotelId(),
                (db, now) ->
                        db.orders.stream()
                                .filter(
                                        o ->
                                                o.visible(u)
                                                        && o.request != null
                                                        && requestId.equals(o.request.requestId()))
                                .findFirst()
                                .map(o -> Views.order(o, false, now))
                                .orElseThrow(() -> new Failure(404, "未找到订单")));
    }

    @GetMapping("/orders/{id}")
    Object detail(@PathVariable String id) {
        User u = user();
        return store.read(u.hotelId(), (db, now) -> Views.order(find(db, u, id), u.staff(), now));
    }

    @GetMapping("/orders/{id}/rooms")
    Object rooms(@PathVariable String id) {
        User u = role(true);
        return store.read(u.hotelId(), (db, now) -> db.options(find(db, u, id), now));
    }

    @GetMapping("/board")
    Object board() {
        User u = role(true);
        return store.read(u.hotelId(), (db, now) -> db.board(db.hotel(u.hotelId()), now));
    }

    record SettingsUpdate(
            String checkIn,
            String checkOut,
            String hold,
            int lateHours,
            String cutoff,
            JsonNode version) {}

    @PutMapping("/settings")
    Object settings(@RequestBody SettingsUpdate input) {
        User u = role(true);
        JsonNode version = input.version();
        if (version == null
                || !version.isIntegralNumber()
                || !version.canConvertToInt()
                || version.intValue() < 0) throw new Failure(400, "请提供有效的设置版本");
        return store.write(
                u.hotelId(),
                (db, now) -> {
                    Hotel h = db.hotel(u.hotelId());
                    if (h.settings.version() != version.intValue())
                        throw new Failure("门店设置已修改，请刷新后核对");
                    var next =
                            new Settings(
                                    input.checkIn(),
                                    input.checkOut(),
                                    input.hold(),
                                    input.lateHours(),
                                    input.cutoff(),
                                    version.intValue() + 1);
                    next.validate();
                    h.settings = next;
                    return next;
                });
    }

    @PostMapping("/rooms/{roomNo}/clean")
    Object clean(@PathVariable String roomNo, @RequestBody Clean clean) {
        User u = role(true);
        return store.write(
                u.hotelId(),
                (db, now) -> {
                    Room r = db.hotel(u.hotelId()).room(roomNo);
                    if (!r.status.equals("DIRTY") || r.version != clean.version())
                        throw new Failure("房态已变化，请刷新后核实");
                    db.cleanings.add(
                            new Cleaning(u.hotelId(), roomNo, r.version, u.username(), now));
                    r.change("CLEAN");
                    return Map.of("ok", true);
                });
    }

    @PostMapping("/orders/{id}/{op:cancel|extend|check-in|check-out|wait}")
    Object act(@PathVariable String id, @PathVariable String op, @RequestBody Action a) {
        User u = op.equals("cancel") ? user() : role(true);
        return store.write(
                store.orderHotel(id, u),
                (db, now) -> {
                    Order o = find(db, u, id);
                    Hotel h = db.hotel(o.hotelId);
                    if (op.equals("check-out")) {
                        if (!o.status.equals("CHECKED_IN")) throw new Failure("仅在住订单可退房");
                        if (now.toLocalDate().isBefore(o.end)) throw new Failure("未到计划离店日");
                        o.checkedOutAt = now;
                        o.status = "COMPLETED";
                        h.room(o.roomNo).change("DIRTY");
                    } else {
                        if (!o.reserved()) throw new Failure("订单已非待入住，请刷新查看最新状态");
                        switch (op) {
                            case "cancel" -> {
                                if (u.staff()) {
                                    if ("NO_ARRIVAL".equals(a.intent())) {
                                        if (o.waiting()) throw new Failure("已登记到店，无法按超时取消");
                                        if (!o.overdue(now)) throw new Failure("尚在保留期内");
                                    } else if ("GUEST_GAVE_UP".equals(a.intent())) {
                                        if (!o.waiting()) throw new Failure("订单未登记到店待安排");
                                    } else {
                                        throw new Failure(400, "请明确取消类型");
                                    }
                                    o.cancelIntent = a.intent();
                                    o.cancelReason = reason(a);
                                } else {
                                    if (o.waiting()) throw new Failure("已到店，请联系前台");
                                    o.cancelIntent = "GUEST_CANCEL";
                                    o.cancelReason = "住客主动取消";
                                }
                                o.status = "CANCELLED";
                                o.cancelledAt = now;
                            }
                            case "extend" -> {
                                if (o.waiting() || a.holdUntil() == null)
                                    throw new Failure("不可延长保留");
                                var t = o.terms;
                                LocalDateTime until = LocalDateTime.parse(a.holdUntil());
                                if (!until.isAfter(now)
                                        || !until.isAfter(t.holdUntil())
                                        || until.isAfter(t.deadline())
                                        || until.getNano() != 0)
                                    throw new Failure("新保留时间须晚于当前时间及原保留，且不超过最终截止");
                                o.terms =
                                        new Terms(
                                                t.checkInAt(),
                                                t.checkOutAt(),
                                                until,
                                                t.deadline(),
                                                t.level(),
                                                t.reason());
                            }
                            case "check-in", "wait" -> {
                                if (!o.inWindow(now))
                                    throw new Failure(
                                            now.isBefore(o.terms.checkInAt())
                                                    ? "未到标准入住时间"
                                                    : "已至约定离店时间，请人工处理");
                                if (!Boolean.TRUE.equals(a.verified()))
                                    throw new Failure("请先核验实际住客");
                                if (!o.guestName.equals(a.guestName()))
                                    throw new Failure("入住人姓名不符");
                                var options = db.options(o, now);
                                if (op.equals("wait")) {
                                    if (o.waiting()) throw new Failure("已登记到店");
                                    if (!options.isEmpty()) throw new Failure("仍有可交付房间，请先尝试调整");
                                    o.arrivalReason = reason(a);
                                    o.arrivedAt = now;
                                } else {
                                    if (!options.contains(a.roomNo()))
                                        throw new Failure("房间非同型空净房或存在其他订单权益，请重新核对");
                                    o.roomNo = a.roomNo();
                                    o.checkedInAt = now;
                                    o.status = "CHECKED_IN";
                                    h.room(o.roomNo).change("OCCUPIED");
                                }
                            }
                        }
                    }
                    return Views.order(o, u.staff(), now);
                });
    }

    private String reason(Action a) {
        if (Inventory.blank(a.reason()) || a.reason().length() > 500)
            throw new Failure("请填写原因（最多500字）");
        return a.reason().strip();
    }

    @ExceptionHandler(Failure.class)
    ResponseEntity<?> failure(Failure f) {
        return ResponseEntity.status(f.code).body(Map.of("message", f.getMessage()));
    }

    @ExceptionHandler({
        java.time.DateTimeException.class,
        org.springframework.web.bind.ServletRequestBindingException.class,
        org.springframework.http.converter.HttpMessageNotReadableException.class,
        org.springframework.beans.TypeMismatchException.class
    })
    ResponseEntity<?> invalid() {
        return ResponseEntity.badRequest().body(Map.of("message", "请核对参数、日期和时间格式"));
    }
}
