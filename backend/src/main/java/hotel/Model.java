package hotel;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

record User(
        String username,
        String role,
        String name,
        String phone,
        String level,
        String hotelId,
        String hotelName) {
    boolean staff() {
        return "STAFF".equals(role);
    }
}

record Settings(
        String checkIn, String checkOut, String hold, int lateHours, String cutoff, int version) {
    Settings(String checkIn, String checkOut, String hold, int lateHours, String cutoff) {
        this(checkIn, checkOut, hold, lateHours, cutoff, 0);
    }

    void validate() {
        for (String s : new String[] {checkIn, checkOut, hold, cutoff})
            if (s == null || !s.matches("([01][0-9]|2[0-3]):[0-5][0-9]"))
                throw new Failure("请填写有效时刻");
        if (hold.compareTo(checkIn) <= 0 || lateHours <= 0) throw new Failure("保留须晚于入住，时长须为正整数");
    }
}

record Type(String id, String name, int area, String bed, int price) {}

record Cleaning(String hotelId, String roomNo, int version, String employee, LocalDateTime at) {}

record Booking(
        String typeId,
        LocalDate start,
        LocalDate end,
        Boolean other,
        String guestName,
        String guestPhone,
        String requestId,
        int price,
        String holdUntil,
        String checkInAt,
        String checkOutAt,
        String deadline) {}

class Room {
    public String roomNo, typeId, typeName, status = "CLEAN";
    public int floor, version;

    void change(String next) {
        status = next;
        version++;
    }
}

class Hotel {
    public String id, name, city, address, description, tagline;
    public Settings settings = new Settings("14:00", "12:00", "18:00", 2, "12:00");
    public List<Type> types = new ArrayList<>();
    public List<Room> rooms = new ArrayList<>();

    Room room(String number) {
        return rooms.stream()
                .filter(r -> r.roomNo.equals(number))
                .findFirst()
                .orElseThrow(() -> new Failure("本店无该房间"));
    }
}

record Terms(
        LocalDateTime checkInAt,
        LocalDateTime checkOutAt,
        LocalDateTime holdUntil,
        LocalDateTime deadline,
        String level,
        String reason) {
    static Terms quote(
            Settings s,
            LocalDate start,
            LocalDate end,
            User user,
            boolean other,
            LocalDateTime now) {
        String level = user == null || other ? "门店标准" : user.level();
        int extra =
                switch (level) {
                    case "银", "玫瑰金" -> 1;
                    case "金", "铂金" -> 2;
                    default -> 0;
                };
        LocalTime hold = LocalTime.parse(s.hold()), out = LocalTime.parse(s.checkOut());
        if (!level.equals("门店标准")) {
            hold = Collections.max(List.of(hold, LocalTime.of(18 + extra, 0)));
            out = Collections.max(List.of(out, LocalTime.of(12 + extra, 0)));
        }
        var departure = end.atTime(out);
        var limit =
                Collections.min(
                        List.of(departure, start.plusDays(1).atTime(LocalTime.parse(s.cutoff()))));
        var until = start.atTime(hold);
        if (!now.isBefore(until))
            until = now.truncatedTo(ChronoUnit.MINUTES).plusHours(s.lateHours());
        return new Terms(
                start.atTime(LocalTime.parse(s.checkIn())),
                departure,
                until.isAfter(limit) ? limit : until,
                limit,
                level,
                other ? "为他人预订，采用门店标准" : user == null ? "未登录，采用门店标准" : "本人入住，按会员与门店较晚时间");
    }
}

class Order {
    public String id,
            hotelId,
            hotelName,
            typeId,
            typeName,
            bookerName,
            bookerPhone,
            guestName,
            guestPhone,
            roomNo;
    public String status = "RESERVED", arrivalReason, cancelReason, cancelIntent, owner;
    public LocalDate start, end;
    public LocalDateTime createdAt, arrivedAt, checkedInAt, checkedOutAt, cancelledAt;
    public boolean other;
    public int price, total;
    public Terms terms;
    public Booking request;
    public Settings rules;

    boolean reserved() {
        return status.equals("RESERVED");
    }

    boolean active() {
        return reserved() || status.equals("CHECKED_IN");
    }

    boolean waiting() {
        return reserved() && arrivedAt != null;
    }

    boolean overdue(LocalDateTime now) {
        return reserved() && !waiting() && !now.isBefore(terms.holdUntil())
                || status.equals("CHECKED_IN") && now.isAfter(terms.checkOutAt());
    }

    boolean inWindow(LocalDateTime now) {
        return reserved()
                && !now.isBefore(terms.checkInAt())
                && now.isBefore(waiting() ? terms.checkOutAt() : terms.deadline());
    }

    boolean visible(User user) {
        return user.staff() ? hotelId.equals(user.hotelId()) : owner.equals(user.username());
    }
}

class Failure extends RuntimeException {
    final int code;

    Failure(String message) {
        this(409, message);
    }

    Failure(int code, String message) {
        super(message);
        this.code = code;
    }
}
