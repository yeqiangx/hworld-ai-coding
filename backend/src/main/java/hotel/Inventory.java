package hotel;

import java.security.SecureRandom;
import java.time.*;
import java.util.*;

class Inventory {
    // Short enough to read at the desk. Access checks still use account and hotel ownership.
    private static final SecureRandom ORDER_NUMBERS = new SecureRandom();
    public List<Hotel> hotels = new ArrayList<>();
    public List<Order> orders = new ArrayList<>();
    public List<Cleaning> cleanings = new ArrayList<>();

    Hotel hotel(String id) {
        return hotels.stream()
                .filter(h -> h.id.equals(id))
                .findFirst()
                .orElseThrow(() -> new Failure("门店不存在"));
    }

    boolean expire(LocalDateTime now) {
        boolean changed = false;
        for (Order o : orders) {
            if (o.reserved() && !o.waiting() && !now.isBefore(o.terms.deadline())) {
                o.status = "NO_SHOW";
                changed = true;
            }
        }
        return changed;
    }

    List<Order> allocations(Hotel h, Room r, Order exclude) {
        return orders.stream()
                .filter(
                        o ->
                                o != exclude
                                        && o.active()
                                        && o.hotelId.equals(h.id)
                                        && o.roomNo.equals(r.roomNo))
                .toList();
    }

    // Keep the original interval even for an arrival on the next calendar day.
    List<String> available(Hotel h, String type, Terms t, Order moving, LocalDateTime now) {
        boolean today = t.checkInAt().toLocalDate().equals(now.toLocalDate());
        boolean immediate = moving != null || today && !now.isBefore(t.checkInAt());
        List<Room> result = new ArrayList<>();
        rooms:
        for (Room r : h.rooms) {
            if (!r.typeId.equals(type) || immediate && !r.status.equals("CLEAN")) continue;
            for (Order o : allocations(h, r, moving)) {
                boolean previous = o.terms.checkOutAt().isBefore(t.checkInAt());
                boolean next = t.checkOutAt().isBefore(o.terms.checkInAt());
                if (!previous && !next) continue rooms;
                if (previous && immediate && (!o.waiting() || now.isBefore(o.terms.checkOutAt())))
                    continue rooms;
                if (today && o.status.equals("CHECKED_IN") && o.overdue(now)) continue rooms;
            }
            result.add(r);
        }
        result.sort(Comparator.comparing(r -> !r.status.equals("CLEAN")));
        return result.stream().map(r -> r.roomNo).toList();
    }

    List<String> options(Order o, LocalDateTime now) {
        return o.inWindow(now) ? available(hotel(o.hotelId), o.typeId, o.terms, o, now) : List.of();
    }

    Object board(Hotel h, LocalDateTime now) {
        List<LocalDate> days = now.toLocalDate().datesUntil(now.toLocalDate().plusDays(7)).toList();
        List<Object> daily = new ArrayList<>();
        for (Type type : h.types)
            for (LocalDate day : days) {
                var terms = Terms.quote(h.settings, day, day.plusDays(1), null, false, now);
                long free =
                        h.rooms.stream()
                                .filter(
                                        r ->
                                                r.typeId.equals(type.id())
                                                        && allocations(h, r, null).stream()
                                                                .noneMatch(
                                                                        o ->
                                                                                !day.isBefore(
                                                                                                o.start)
                                                                                        && day
                                                                                                .isBefore(
                                                                                                        o.end)))
                                .count();
                daily.add(
                        Map.of(
                                "date",
                                day,
                                "typeId",
                                type.id(),
                                "unassigned",
                                free,
                                "available",
                                available(h, type.id(), terms, null, now).size()));
            }
        return Map.of(
                "now",
                now,
                "hotelId",
                h.id,
                "hotelName",
                h.name,
                "settings",
                h.settings,
                "rooms",
                h.rooms,
                "days",
                days,
                "daily",
                daily,
                "orders",
                orders.stream()
                        .filter(o -> o.hotelId.equals(h.id))
                        .map(o -> Views.order(o, true, now))
                        .toList());
    }

    Object book(Booking b, User user, LocalDateTime now) {
        if (blank(b.requestId()) || b.requestId().length() > 128) throw new Failure("请提供有效请求编号");
        for (Order o : orders)
            if (o.visible(user)
                    && o.request != null
                    && b.requestId().equals(o.request.requestId())) {
                if (!b.equals(o.request)) throw new Failure("请求编号已使用，请核对原单");
                return Views.order(o, false, now);
            }
        dates(b.start(), b.end(), now);
        if (b.other() == null
                || blank(b.guestName())
                || b.guestName().length() > 60
                || b.guestPhone() == null
                || !b.guestPhone().matches("1[3-9][0-9]{9}")) throw new Failure("请核对入住人姓名和手机号");
        if (!b.other()
                && (!user.name().equals(b.guestName().strip())
                        || !user.phone().equals(b.guestPhone())))
            throw new Failure("更换入住人请切换为他人预订");
        for (Hotel h : hotels)
            for (Type type : h.types)
                if (type.id().equals(b.typeId())) {
                    var t = Terms.quote(h.settings, b.start(), b.end(), user, b.other(), now);
                    if (type.price() != b.price()
                            || !Views.time(t.checkInAt()).equals(b.checkInAt())
                            || !Views.time(t.checkOutAt()).equals(b.checkOutAt())
                            || !Views.time(t.deadline()).equals(b.deadline())
                            || !Views.time(t.holdUntil()).equals(b.holdUntil()))
                        throw new Failure("报价或时间已变，请刷新后重新确认");
                    var choices = available(h, type.id(), t, null, now);
                    if (choices.isEmpty()) throw new Failure("该房型全程无房，请重新选择");
                    Order o =
                            create(
                                    h,
                                    type,
                                    user,
                                    b.start(),
                                    b.end(),
                                    b.other(),
                                    choices.getFirst(),
                                    now);
                    o.request = b;
                    o.guestName = b.guestName().strip();
                    o.guestPhone = b.guestPhone();
                    return Views.order(o, false, now);
                }
        throw new Failure("请选择有效房型");
    }

    static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    static void dates(LocalDate start, LocalDate end, LocalDateTime now) {
        if (start == null
                || end == null
                || start.isBefore(now.toLocalDate())
                || !end.isAfter(start)
                || end.getYear() > 9999) throw new Failure(400, "入住不得早于今天，离店须晚于入住");
    }

    Order create(
            Hotel h,
            Type type,
            User user,
            LocalDate start,
            LocalDate end,
            boolean other,
            String room,
            LocalDateTime now) {
        Order o = new Order();
        o.id = "Q" + ORDER_NUMBERS.nextLong(1_000_000_000_000_000L, 10_000_000_000_000_000L);
        o.createdAt = now;
        o.hotelId = h.id;
        o.hotelName = h.name;
        o.typeId = type.id();
        o.typeName = type.name();
        o.price = type.price();
        o.start = start;
        o.end = end;
        o.total = Math.toIntExact((end.toEpochDay() - start.toEpochDay()) * o.price);
        o.owner = user.username();
        o.bookerName = o.guestName = user.name();
        o.bookerPhone = o.guestPhone = user.phone();
        o.roomNo = room;
        o.other = other;
        o.rules = h.settings;
        o.terms = Terms.quote(h.settings, start, end, user, other, now);
        orders.addFirst(o);
        return o;
    }
}
