package hotel;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

class Views {
    static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");

    static String time(LocalDateTime t) {
        return FORMAT.format(t);
    }

    static Object hotel(Inventory db, Hotel h, Terms terms, LocalDateTime now) {
        var types =
                h.types.stream()
                        .map(
                                t ->
                                        Map.of(
                                                "id",
                                                t.id(),
                                                "name",
                                                t.name(),
                                                "area",
                                                t.area(),
                                                "bed",
                                                t.bed(),
                                                "price",
                                                t.price(),
                                                "available",
                                                db.available(h, t.id(), terms, null, now).size()))
                        .toList();
        return Map.of(
                "id",
                h.id,
                "name",
                h.name,
                "city",
                h.city,
                "address",
                h.address,
                "description",
                h.description,
                "tagline",
                h.tagline,
                "settings",
                h.settings,
                "terms",
                terms,
                "types",
                types);
    }

    static Object order(Order o, boolean staff, LocalDateTime now) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", o.id);
        v.put("hotelId", o.hotelId);
        v.put("hotelName", o.hotelName);
        v.put("typeId", o.typeId);
        v.put("typeName", o.typeName);
        v.put("start", o.start);
        v.put("end", o.end);
        v.put("price", o.price);
        v.put("total", o.total);
        v.put("bookerName", o.bookerName);
        v.put("bookerPhone", o.bookerPhone);
        v.put("guestName", o.guestName);
        v.put("guestPhone", o.guestPhone);
        v.put("other", o.other);
        v.put("status", o.status);
        v.put("overdue", o.overdue(now));
        v.put("waiting", o.waiting());
        v.put("createdAt", o.createdAt);
        v.put("arrivedAt", o.arrivedAt);
        if (staff) v.put("arrivalReason", o.arrivalReason);
        v.put("checkedInAt", o.checkedInAt);
        v.put("checkedOutAt", o.checkedOutAt);
        v.put("cancelledAt", o.cancelledAt);
        v.put("cancelReason", staff ? o.cancelReason : publicCancellation(o));
        v.put("checkInAt", o.terms.checkInAt());
        v.put("checkOutAt", o.terms.checkOutAt());
        v.put("holdUntil", o.terms.holdUntil());
        v.put("deadline", o.terms.deadline());
        v.put("level", o.terms.level());
        v.put("reason", o.terms.reason());
        if (staff) v.put("roomNo", o.roomNo);
        v.values().removeIf(Objects::isNull);
        return v;
    }

    private static String publicCancellation(Order o) {
        if (!"CANCELLED".equals(o.status)) return null;
        // Legacy orders have only the arrival timestamp and the guest cancellation marker.
        if (o.arrivedAt != null) return "到店后客人放弃";
        if ("GUEST_CANCEL".equals(o.cancelIntent)
                || (o.cancelIntent == null && "住客主动取消".equals(o.cancelReason))) return "住客主动取消";
        return "超保留未到店";
    }
}
