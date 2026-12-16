package hotel;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

class InventoryTest {
    final Inventory store = new Inventory();
    final Hotel hotel = new Hotel();
    final Type type = new Type("t", "大床", 22, "大床", 259);
    final LocalDate day = LocalDate.of(2030, 1, 1);
    final User gold = new User("gold", "GUEST", "测试", "13800000001", "金", null, null);

    InventoryTest() {
        hotel.id = "1";
        hotel.types.add(type);
        for (String number : new String[] {"301", "302"}) {
            Room room = new Room();
            room.roomNo = number;
            room.typeId = type.id();
            hotel.rooms.add(room);
        }
        store.hotels.add(hotel);
    }

    void place(String room, int offset, boolean proxy) {
        store.create(
                hotel,
                type,
                gold,
                day.plusDays(offset),
                day.plusDays(offset + 1),
                proxy,
                room,
                day.atStartOfDay());
    }

    @Test
    void ac05_noStitchingAcrossRooms() {
        place("301", 0, true);
        place("302", 2, true);
        var now = day.atStartOfDay();
        var whole = Terms.quote(hotel.settings, day, day.plusDays(3), null, false, now);
        assertThat(store.available(hotel, type.id(), whole, null, now)).isEmpty();
        for (int i = 0; i < 3; i++) {
            var single =
                    Terms.quote(
                            hotel.settings, day.plusDays(i), day.plusDays(i + 1), null, false, now);
            assertThat(store.available(hotel, type.id(), single, null, now))
                    .hasSize(i == 1 ? 2 : 1);
        }
    }

    @Test
    void ac23_equalBoundaryInEitherDirection() {
        var now = day.atStartOfDay();
        var first = Terms.quote(hotel.settings, day, day.plusDays(1), gold, false, now);
        var next = Terms.quote(hotel.settings, day.plusDays(1), day.plusDays(2), null, false, now);
        place("301", 0, false);
        assertThat(store.available(hotel, type.id(), next, null, now)).containsExactly("302");
        store.orders.clear();
        place("301", 1, true);
        assertThat(store.available(hotel, type.id(), first, null, now)).containsExactly("302");
    }

    @Test
    void ac25_dirtyRoomBeforeAndAtOpening() {
        hotel.room("301").change("DIRTY");
        var today =
                Terms.quote(hotel.settings, day, day.plusDays(1), null, false, day.atStartOfDay());
        assertThat(store.available(hotel, type.id(), today, null, day.atTime(13, 59))).hasSize(2);
        assertThat(store.available(hotel, type.id(), today, null, day.atTime(14, 0)))
                .containsExactly("302");
    }

    @Test
    void ac18_previousNightStillBelongsToOriginalGuest() {
        place("301", 0, true);
        Order previous = store.orders.getFirst();
        place("301", 1, true);
        Order next = store.orders.getFirst();
        var night = day.plusDays(1);
        assertThat(previous.overdue(night.atTime(0, 30))).isTrue();
        assertThat(store.options(next, night.atTime(0, 30))).isEmpty();
        assertThat(store.options(previous, night.atTime(1, 0))).contains("301");
        var t = previous.terms;
        previous.terms =
                new Terms(
                        t.checkInAt(),
                        t.checkOutAt(),
                        night.atTime(2, 0),
                        t.deadline(),
                        t.level(),
                        t.reason());
        assertThat(previous.overdue(night.atTime(1, 0))).isFalse();
        assertThat(store.options(next, night.atTime(0, 30))).isEmpty();
        assertThat(store.options(previous, night.atTime(1, 0))).contains("301");
    }

    @Test
    void ac20_respectHotelOpeningToTheMinute() {
        for (int hour : new int[] {10, 15}) {
            hotel.settings = new Settings(hour + ":00", "12:00", "18:00", 2, "12:00");
            place("301", 0, true);
            var arrival = store.orders.getFirst();
            var opens = day.atTime(hour, 0);
            assertThat(store.options(arrival, opens.minusMinutes(1))).isEmpty();
            assertThat(store.options(arrival, opens)).contains("301");
            store.orders.clear();
        }
    }

    @Test
    void ac28_memberCheckoutTimeDoesNotReleaseRoom() {
        place("301", 0, false);
        var stay = store.orders.getFirst();
        stay.status = "CHECKED_IN";
        hotel.room("301").change("OCCUPIED");
        var departure = day.plusDays(1);
        assertThat(stay.terms.checkOutAt()).isEqualTo(departure.atTime(14, 0));
        assertThat(stay.overdue(departure.atTime(12, 30))).isFalse();
        assertThat(stay.overdue(departure.atTime(14, 0))).isFalse();
        assertThat(stay.overdue(departure.atTime(14, 1))).isTrue();
        store.expire(departure.atTime(14, 1));
        assertThat(hotel.room("301").status).isEqualTo("OCCUPIED");
        assertThat(stay.status).isEqualTo("CHECKED_IN");
    }
}
