package hotel;

import jakarta.annotation.PostConstruct;

import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.*;
import java.util.function.BiFunction;

@Component
@DependsOnDatabaseInitialization
class Store {
    private final Repository repo;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx, snapshot;
    private final Clock clock;

    Store(Repository repo, JdbcTemplate jdbc, PlatformTransactionManager manager, Clock clock) {
        this.repo = repo;
        this.jdbc = jdbc;
        this.clock = clock;
        tx = new TransactionTemplate(manager);
        snapshot = new TransactionTemplate(manager);
        snapshot.setReadOnly(true);
        snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
    }

    LocalDateTime now() {
        return LocalDateTime.now(clock).withNano(0);
    }

    @PostConstruct
    void initialize() {
        tx.executeWithoutResult(
                status -> {
                    if (jdbc.queryForObject("select count(*) from hotels", Integer.class) == 0)
                        repo.seed(Demo.seed(now()));
                });
    }

    Object read(String id, BiFunction<Inventory, LocalDateTime, Object> work) {
        return snapshot.execute(
                status -> {
                    Inventory db = repo.load(id);
                    LocalDateTime at = now();
                    db.expire(at);
                    return work.apply(db, at);
                });
    }

    private String lookup(String sql, Object key) {
        return jdbc.queryForList(sql, String.class, key).stream()
                .findFirst()
                .orElseThrow(() -> new Failure(404, "未找到记录"));
    }

    String orderHotel(String orderId, User u) {
        if (u.staff()) return u.hotelId();
        return jdbc
                .queryForList(
                        "select hotel_id from orders where id=? and booker=?",
                        String.class,
                        orderId,
                        u.username())
                .stream()
                .findFirst()
                .orElseThrow(() -> new Failure(404, "未找到订单"));
    }

    Object book(Booking b, User user) {
        String id = lookup("select hotel_id from room_types where id=?", b.typeId());
        try {
            return write(id, (db, at) -> db.book(b, user, at));
        } catch (DuplicateKeyException ex) {
            throw new Failure("请求编号已使用，请核对原单");
        }
    }

    Object write(String id, BiFunction<Inventory, LocalDateTime, Object> work) {
        return tx.execute(
                status -> {
                    lookup("select id from hotels where id=? for update", id);
                    LocalDateTime at = now();
                    Inventory db = repo.load(id);
                    var changes = repo.new Changes(db);
                    db.expire(at);
                    Object answer = work.apply(db, at);
                    changes.save(db);
                    return answer;
                });
    }

    @Scheduled(fixedDelay = 1000)
    void sweep() {
        for (String id :
                jdbc.queryForList(
                        """
select distinct hotel_id from orders where status='RESERVED' and arrived_at is null
and deadline<=? order by hotel_id
""",
                        String.class,
                        now())) {
            tx.executeWithoutResult(
                    status -> {
                        lookup("select id from hotels where id=? for update", id);
                        jdbc.update(
                                """
update orders set status='NO_SHOW' where hotel_id=? and status='RESERVED'
and arrived_at is null and deadline<=?
""",
                                id,
                                now());
                    });
        }
    }
}
