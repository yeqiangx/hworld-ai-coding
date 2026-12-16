package hotel;

import java.time.*;
import java.util.*;

class Demo {
    static final List<String> NAMES = List.of("栖序·外滩里", "栖序·静安庭", "栖序·西湖畔");

    static User account(String username) {
        if (username == null || !username.matches("guest[1-5]|desk[1-3]")) return null;
        int i = username.charAt(username.length() - 1) - '1';
        if (username.startsWith("desk"))
            return new User(
                    username,
                    "STAFF",
                    "前台" + (i + 1),
                    "1390000000" + (i + 1),
                    null,
                    "" + (i + 1),
                    NAMES.get(i));
        return new User(
                username,
                "GUEST",
                List.of("张三", "李四", "陈雨", "林夕", "周宁").get(i),
                "1380000000" + (i + 1),
                List.of("星", "银", "玫瑰金", "金", "铂金").get(i),
                null,
                null);
    }

    static Inventory seed(LocalDateTime now) {
        Inventory db = new Inventory();
        for (int i = 0; i < 3; i++) {
            Hotel h = new Hotel();
            db.hotels.add(h);
            h.id = "" + (i + 1);
            h.name = NAMES.get(i);
            h.city = i == 2 ? "杭州" : "上海";
            h.address = List.of("黄浦区中山东一路 18 号", "静安区愚园路 68 号", "西湖区北山街 36 号").get(i);
            h.tagline = List.of("江畔人文", "都市商务", "湖畔度假").get(i);
            h.description =
                    List.of("步行到外滩，漫游老城建筑群。", "静安商圈里的安静庭院，适合短途差旅。", "近西湖步道，清晨可沿湖散步。").get(i);
            for (int j = 0; j < 3; j++) {
                Type type =
                        new Type(
                                h.id + "-" + j,
                                List.of("舒适大床房", "雅致双床房", "景观套房").get(j),
                                24 + j * 9,
                                j == 1 ? "两张1.2米床" : "一张1.8米床",
                                List.of(259, 329, 459).get(j) + i * 30);
                h.types.add(type);
                for (int n = 1; n <= 4; n++) {
                    Room r = new Room();
                    r.typeId = type.id();
                    r.typeName = type.name();
                    r.floor = 3 + j;
                    r.roomNo = "" + (100 * r.floor + n);
                    h.rooms.add(r);
                }
            }
            LocalDate d = now.toLocalDate();
            var guest = account("guest1");
            Order stay =
                    db.create(
                            h,
                            h.types.getFirst(),
                            guest,
                            d.minusDays(1),
                            d,
                            false,
                            "301",
                            d.minusDays(2).atTime(9, 0));
            stay.status = "CHECKED_IN";
            stay.checkedInAt = d.minusDays(1).atTime(16, 0);
            h.room("301").change("OCCUPIED");
            db.create(
                    h,
                    h.types.getFirst(),
                    guest,
                    d,
                    d.plusDays(2),
                    false,
                    "301",
                    d.minusDays(1).atTime(10, 0));
            // A prior policy with a longer next-day cutoff covers the noon gap.
            LocalDate a = now.getHour() < 18 ? d.minusDays(1) : d;
            h.settings = new Settings("14:00", "12:00", "18:00", 2, "20:00");
            db.create(
                    h,
                    h.types.get(1),
                    guest,
                    a,
                    a.plusDays(2),
                    false,
                    "401",
                    a.minusDays(1).atTime(9, 0));
            h.settings = new Settings("14:00", "12:00", "18:00", 2, "12:00");
            int daysAgo = 3;
            for (String status : List.of("COMPLETED", "CANCELLED", "NO_SHOW")) {
                LocalDate start = d.minusDays(daysAgo);
                daysAgo += 3;
                Order o =
                        db.create(
                                h,
                                h.types.getLast(),
                                guest,
                                start,
                                start.plusDays(1),
                                false,
                                "501",
                                start.minusDays(1).atTime(9, 0));
                o.status = status;
                if (status.equals("COMPLETED")) {
                    o.checkedInAt = o.start.atTime(15, 0);
                    o.checkedOutAt = o.end.atTime(10, 0);
                    h.room("501").version = 3;
                    db.cleanings.add(
                            new Cleaning(h.id, "501", 2, "desk" + h.id, o.end.atTime(11, 0)));
                }
                if (status.equals("CANCELLED")) {
                    o.cancelReason = "住客主动取消";
                    o.cancelledAt = o.createdAt.plusMinutes(10);
                }
            }
        }
        return db;
    }
}
