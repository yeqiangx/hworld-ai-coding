package hotel;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.springframework.jdbc.core.*;
import org.springframework.stereotype.Component;

import java.sql.*;
import java.time.*;
import java.util.*;

@Component
class Repository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    Repository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    // Only immutable input snapshots are serialized. Operational fields remain queryable.
    private String encode(Object value) {
        try {
            return value == null ? null : json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private <T> T decode(String value, Class<T> type) {
        try {
            return value == null ? null : json.readValue(value, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private Settings readRules(String snapshot) {
        // Old orders predate optimistic concurrency. Preserve the stored JSON and only
        // supply its missing version in memory, without relaxing validation for new input.
        ObjectNode fields = decode(snapshot, ObjectNode.class);
        if (!fields.has("version")) fields.put("version", 0);
        return json.convertValue(fields, Settings.class);
    }

    void seed(Inventory db) {
        for (Hotel h : db.hotels) {
            jdbc.update(
                    "insert into hotels values(?,?,?,?,?,?)",
                    h.id,
                    h.name,
                    h.city,
                    h.address,
                    h.description,
                    h.tagline);
            Settings s = h.settings;
            jdbc.update(
                    "insert into settings values(?,?,?,?,?,?,?)",
                    h.id,
                    s.checkIn(),
                    s.checkOut(),
                    s.hold(),
                    s.lateHours(),
                    s.cutoff(),
                    s.version());
            for (Type t : h.types)
                jdbc.update(
                        "insert into room_types values(?,?,?,?,?,?)",
                        t.id(),
                        h.id,
                        t.name(),
                        t.area(),
                        t.bed(),
                        t.price());
            for (Room r : h.rooms)
                jdbc.update(
                        "insert into rooms values(?,?,?,?,?,?)",
                        h.id,
                        r.roomNo,
                        r.typeId,
                        r.floor,
                        r.status,
                        r.version);
        }
        db.orders.forEach(this::insert);
        db.cleanings.forEach(this::clean);
    }

    private void insert(Order o) {
        Terms t = o.terms;
        jdbc.update(
                """
insert into orders(id,hotel_id,type_id,room_no,booker,request_id,request_snapshot,
    start_date,end_date,price,total,booker_name,booker_phone,guest_name,guest_phone,for_other,
    status,created_at,arrived_at,arrival_reason,checked_in_at,checked_out_at,cancelled_at,cancel_reason,cancel_intent,
    check_in_at,check_out_at,hold_until,deadline,member_level,benefit_reason,rules_snapshot)
values(?,?,?,?,?,?,?, ?,?,?,?,?,?,?,?,?, ?,?,?,?,?,?,?,?,?, ?,?,?,?,?,?,?)
""",
                o.id,
                o.hotelId,
                o.typeId,
                o.roomNo,
                o.owner,
                o.request == null ? null : o.request.requestId(),
                encode(o.request),
                o.start,
                o.end,
                o.price,
                o.total,
                o.bookerName,
                o.bookerPhone,
                o.guestName,
                o.guestPhone,
                o.other,
                o.status,
                o.createdAt,
                o.arrivedAt,
                o.arrivalReason,
                o.checkedInAt,
                o.checkedOutAt,
                o.cancelledAt,
                o.cancelReason,
                o.cancelIntent,
                t.checkInAt(),
                t.checkOutAt(),
                t.holdUntil(),
                t.deadline(),
                t.level(),
                t.reason(),
                encode(o.rules));
    }

    private void clean(Cleaning c) {
        jdbc.update(
                "insert into cleanings values(?,?,?,?,?)",
                c.hotelId(),
                c.roomNo(),
                c.version(),
                c.employee(),
                c.at());
    }

    private String time(ResultSet rs, String name) throws SQLException {
        return rs.getObject(name, LocalTime.class).toString();
    }

    Inventory load(String hotelId) {
        Inventory db = new Inventory();
        String where = hotelId == null ? "" : " where hotel_id=?";
        Object[] args = hotelId == null ? new Object[0] : new Object[] {hotelId};
        jdbc.query(
                "select * from hotels h join settings s on h.id=s.hotel_id"
                        + where
                        + " order by h.id",
                rs -> {
                    Hotel h = new Hotel();
                    h.id = rs.getString("id");
                    h.name = rs.getString("name");
                    h.city = rs.getString("city");
                    h.address = rs.getString("address");
                    h.description = rs.getString("description");
                    h.tagline = rs.getString("tagline");
                    h.settings =
                            new Settings(
                                    time(rs, "check_in"),
                                    time(rs, "check_out"),
                                    time(rs, "hold_at"),
                                    rs.getInt("late_hours"),
                                    time(rs, "cutoff"),
                                    rs.getInt("version"));
                    db.hotels.add(h);
                },
                args);
        jdbc.query(
                "select * from room_types" + where + " order by id",
                rs -> {
                    db.hotel(rs.getString("hotel_id"))
                            .types
                            .add(
                                    new Type(
                                            rs.getString("id"),
                                            rs.getString("name"),
                                            rs.getInt("area"),
                                            rs.getString("bed"),
                                            rs.getInt("price")));
                },
                args);
        jdbc.query(
                "select * from rooms" + where + " order by room_no",
                rs -> {
                    Hotel h = db.hotel(rs.getString("hotel_id"));
                    Room r = new Room();
                    r.roomNo = rs.getString("room_no");
                    r.typeId = rs.getString("type_id");
                    r.typeName =
                            h.types.stream()
                                    .filter(t -> t.id().equals(r.typeId))
                                    .findFirst()
                                    .orElseThrow()
                                    .name();
                    r.floor = rs.getInt("floor_no");
                    r.status = rs.getString("status");
                    r.version = rs.getInt("version");
                    h.rooms.add(r);
                },
                args);
        jdbc.query(
                "select * from orders" + where + " order by created_at desc,id",
                rs -> {
                    Order o = new Order();
                    o.id = rs.getString("id");
                    o.hotelId = rs.getString("hotel_id");
                    o.typeId = rs.getString("type_id");
                    Hotel h = db.hotel(o.hotelId);
                    o.hotelName = h.name;
                    o.roomNo = rs.getString("room_no");
                    o.typeName = h.room(o.roomNo).typeName;
                    o.owner = rs.getString("booker");
                    o.request = decode(rs.getString("request_snapshot"), Booking.class);
                    o.start = rs.getObject("start_date", LocalDate.class);
                    o.end = rs.getObject("end_date", LocalDate.class);
                    o.price = rs.getInt("price");
                    o.total = rs.getInt("total");
                    o.bookerName = rs.getString("booker_name");
                    o.bookerPhone = rs.getString("booker_phone");
                    o.guestName = rs.getString("guest_name");
                    o.guestPhone = rs.getString("guest_phone");
                    o.other = rs.getBoolean("for_other");
                    o.status = rs.getString("status");
                    o.createdAt = stamp(rs, "created_at");
                    o.arrivedAt = stamp(rs, "arrived_at");
                    o.arrivalReason = rs.getString("arrival_reason");
                    o.checkedInAt = stamp(rs, "checked_in_at");
                    o.checkedOutAt = stamp(rs, "checked_out_at");
                    o.cancelledAt = stamp(rs, "cancelled_at");
                    o.cancelReason = rs.getString("cancel_reason");
                    o.cancelIntent = rs.getString("cancel_intent");
                    o.terms =
                            new Terms(
                                    stamp(rs, "check_in_at"),
                                    stamp(rs, "check_out_at"),
                                    stamp(rs, "hold_until"),
                                    stamp(rs, "deadline"),
                                    rs.getString("member_level"),
                                    rs.getString("benefit_reason"));
                    o.rules = readRules(rs.getString("rules_snapshot"));
                    db.orders.add(o);
                },
                args);
        return db;
    }

    private LocalDateTime stamp(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, LocalDateTime.class);
    }

    record Mutable(
            String room,
            String status,
            LocalDateTime arrived,
            String reason,
            LocalDateTime in,
            LocalDateTime out,
            LocalDateTime cancelled,
            String cancellation,
            String cancelIntent,
            LocalDateTime hold) {
        Mutable(Order o) {
            this(
                    o.roomNo,
                    o.status,
                    o.arrivedAt,
                    o.arrivalReason,
                    o.checkedInAt,
                    o.checkedOutAt,
                    o.cancelledAt,
                    o.cancelReason,
                    o.cancelIntent,
                    o.terms.holdUntil());
        }
    }

    class Changes {
        private final Map<String, Mutable> before = new HashMap<>();
        private final Map<String, Integer> versions = new HashMap<>();
        private final Settings settings;

        Changes(Inventory db) {
            Hotel h = db.hotels.getFirst();
            settings = h.settings;
            h.rooms.forEach(r -> versions.put(r.roomNo, r.version));
            db.orders.forEach(o -> before.put(o.id, new Mutable(o)));
        }

        void save(Inventory db) {
            Hotel h = db.hotels.getFirst();
            Settings s = h.settings;
            if (!settings.equals(s))
                jdbc.update(
                        """
update settings set check_in=?,check_out=?,hold_at=?,late_hours=?,cutoff=?,version=? where hotel_id=?
""",
                        s.checkIn(),
                        s.checkOut(),
                        s.hold(),
                        s.lateHours(),
                        s.cutoff(),
                        s.version(),
                        h.id);
            for (Room r : h.rooms)
                if (versions.get(r.roomNo) != r.version)
                    jdbc.update(
                            "update rooms set status=?,version=? where hotel_id=? and room_no=?",
                            r.status,
                            r.version,
                            h.id,
                            r.roomNo);
            for (Order o : db.orders) {
                if (!before.containsKey(o.id)) insert(o);
                else if (!before.get(o.id).equals(new Mutable(o)))
                    jdbc.update(
                            """
update orders set room_no=?,status=?,arrived_at=?,arrival_reason=?,checked_in_at=?,
checked_out_at=?,cancelled_at=?,cancel_reason=?,cancel_intent=?,hold_until=? where hotel_id=? and id=?
""",
                            o.roomNo,
                            o.status,
                            o.arrivedAt,
                            o.arrivalReason,
                            o.checkedInAt,
                            o.checkedOutAt,
                            o.cancelledAt,
                            o.cancelReason,
                            o.cancelIntent,
                            o.terms.holdUntil(),
                            h.id,
                            o.id);
            }
            db.cleanings.forEach(Repository.this::clean);
        }
    }
}
