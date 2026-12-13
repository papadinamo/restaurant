package com.example.student.restaurant;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class RestaurantService {
    private static final BigDecimal MAX_MENU_PRICE = new BigDecimal("99999999.99");

    private final JdbcClient db;

    public record Restaurant(String name, String address) {}
    public record Dish(long restaurantId, String name, String category, BigDecimal price) {}
    public record Product(long restaurantId, String name, String unit, BigDecimal quantity) {}
    public record Table(long restaurantId, int number, int seats) {}
    public record Item(long dishId, int quantity) {}
    public record Order(List<Item> items) {}
    public record Booking(long tableId, OffsetDateTime startsAt, OffsetDateTime endsAt, int guests) {}

    public List<Map<String, Object>> restaurants() {
        return db.sql("SELECT id, name, address FROM restaurants ORDER BY name, id").query().listOfRows();
    }

    public List<Map<String, Object>> dishes(String search, String category, BigDecimal max, String sort) {
        String ordering = switch (sort) {
            case "price" -> "d.price, d.id";
            case "price-desc" -> "d.price DESC, d.id";
            default -> "d.name, d.id";
        };
        return db.sql("""
                SELECT d.id, d.restaurant_id, r.name AS restaurant, d.name, d.category, d.price
                FROM dishes d JOIN restaurants r ON r.id=d.restaurant_id
                WHERE POSITION(LOWER(:search) IN LOWER(d.name)) > 0
                  AND POSITION(LOWER(:category) IN LOWER(d.category)) > 0 AND d.price <= :max
                ORDER BY """ + " " + ordering)
                .param("search", search).param("category", category)
                .param("max", max == null ? MAX_MENU_PRICE : max)
                .query().listOfRows();
    }

    public List<Map<String, Object>> tables() {
        return db.sql("""
                SELECT t.id, t.restaurant_id, r.name AS restaurant, t.number, t.seats
                FROM dining_tables t JOIN restaurants r ON r.id=t.restaurant_id ORDER BY r.name,t.number
                """).query().listOfRows();
    }

    public List<Map<String, Object>> products() {
        return db.sql("""
                SELECT p.id,p.restaurant_id,r.name AS restaurant,p.name,p.unit,p.quantity
                FROM products p JOIN restaurants r ON r.id=p.restaurant_id ORDER BY p.name,p.id
                """).query().listOfRows();
    }

    public void saveRestaurant(Long id, Restaurant value) {
        var query = db.sql(id == null ? "INSERT INTO restaurants(name,address) VALUES(:name,:address)"
                : "UPDATE restaurants SET name=:name,address=:address WHERE id=:id")
                .param("name", required(value.name(), 120)).param("address", required(value.address(), 255));
        changed((id == null ? query : query.param("id", id)).update());
    }

    public void saveDish(Long id, Dish value) {
        var query = db.sql(id == null
                ? "INSERT INTO dishes(restaurant_id,name,category,price) VALUES(:restaurant,:name,:category,:price)"
                : "UPDATE dishes SET name=:name,category=:category,price=:price WHERE id=:id AND restaurant_id=:restaurant")
                .param("restaurant", value.restaurantId()).param("name", required(value.name(),120))
                .param("category", required(value.category(),80)).param("price", decimal(value.price(),2,8,true));
        changed((id == null ? query : query.param("id", id)).update());
    }

    public void saveProduct(Long id, Product value) {
        var query = db.sql(id == null
                ? "INSERT INTO products(restaurant_id,name,unit,quantity) VALUES(:restaurant,:name,:unit,:quantity)"
                : "UPDATE products SET restaurant_id=:restaurant,name=:name,unit=:unit,quantity=:quantity WHERE id=:id")
                .param("restaurant", value.restaurantId()).param("name", required(value.name(),120))
                .param("unit", required(value.unit(),30)).param("quantity", decimal(value.quantity(),3,9,false));
        changed((id == null ? query : query.param("id", id)).update());
    }

    @Transactional
    public void saveTable(Long id, Table value) {
        check(value.number() > 0 && value.seats() > 0, "Номер и вместимость должны быть положительными");
        if (id == null) {
            db.sql("INSERT INTO dining_tables(restaurant_id,number,seats) VALUES(:r,:n,:s)")
                    .param("r",value.restaurantId()).param("n",value.number()).param("s",value.seats()).update();
            return;
        }
        Table current = lockTable(id);
        check(current.restaurantId() == value.restaurantId(), "Столик закреплён за рестораном");
        boolean occupied = db.sql("""
                SELECT COUNT(*) FROM reservations WHERE table_id=:id AND status <> 'CANCELLED'
                  AND ends_at > CURRENT_TIMESTAMP AND guests > :s
                """).param("id",id).param("s",value.seats()).query(Long.class).single() > 0;
        if (occupied) throw conflict("Вместимость меньше числа гостей в действующей брони");
        changed(db.sql("UPDATE dining_tables SET number=:n,seats=:s WHERE id=:id")
                .param("id",id).param("n",value.number()).param("s",value.seats()).update());
    }

    public void delete(String collection, long id) {
        String table = switch (collection) {
            case "restaurants" -> "restaurants";
            case "dishes" -> "dishes";
            case "tables" -> "dining_tables";
            case "products" -> "products";
            default -> throw new IllegalArgumentException("Unknown collection");
        };
        changed(db.sql("DELETE FROM " + table + " WHERE id=:id").param("id",id).update());
    }

    @Transactional
    public long order(String email, Order value) {
        check(value.items() != null && !value.items().isEmpty() && value.items().size() <= 30,
                "Добавьте от 1 до 30 разных блюд");
        var dishes = new ArrayList<Dish>();
        var seen = new java.util.HashSet<Long>();
        for (Item item : value.items()) {
            check(item != null && item.quantity() >= 1 && item.quantity() <= 100 && seen.add(item.dishId()),
                    "Количество блюда должно быть от 1 до 100, позиции должны быть уникальны");
            dishes.add(db.sql("SELECT restaurant_id,name,category,price FROM dishes WHERE id=:id")
                    .param("id",item.dishId()).query((rs,row) -> new Dish(rs.getLong(1),rs.getString(2),
                            rs.getString(3),rs.getBigDecimal(4))).optional()
                    .orElseThrow(() -> missing("Блюдо не найдено")));
        }
        long restaurant = dishes.getFirst().restaurantId();
        check(dishes.stream().allMatch(dish -> dish.restaurantId() == restaurant),
                "В одном заказе можно выбрать блюда одного ресторана");
        long id = db.sql("INSERT INTO restaurant_orders(restaurant_id,customer_id) VALUES(:r,:u) RETURNING id")
                .param("r",restaurant).param("u",userId(email)).query(Long.class).single();
        for (int i = 0; i < dishes.size(); i++) {
            Item item = value.items().get(i);
            Dish dish = dishes.get(i);
            db.sql("INSERT INTO order_items VALUES(:id,:dish,:name,:price,:quantity)")
                    .param("id",id).param("dish",item.dishId()).param("name",dish.name())
                    .param("price",dish.price()).param("quantity",item.quantity()).update();
        }
        return id;
    }

    public List<Map<String, Object>> orders(String email, boolean staff) {
        return db.sql("""
                SELECT o.id,r.name AS restaurant,u.email,o.status,o.created_at,
                       (SELECT SUM(i.quantity*i.unit_price) FROM order_items i WHERE i.order_id=o.id) AS total
                FROM restaurant_orders o JOIN restaurants r ON r.id=o.restaurant_id
                JOIN users u ON u.id=o.customer_id WHERE (:staff OR u.email=:email) ORDER BY o.id DESC
                """).param("staff",staff).param("email",email).query().listOfRows();
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> items(long id, String email, boolean staff) {
        return db.sql("""
                SELECT i.dish_name,i.unit_price,i.quantity FROM order_items i
                JOIN restaurant_orders o ON o.id=i.order_id JOIN users u ON u.id=o.customer_id
                WHERE o.id=:id AND (:staff OR u.email=:email) ORDER BY i.dish_name
                """).param("id",id).param("staff",staff).param("email",email).query().listOfRows();
    }

    public void orderStatus(long id, String status) {
        check(status != null && Set.of("ACCEPTED","COMPLETED","CANCELLED").contains(status), "Недопустимый статус");
        int modified = db.sql("""
                UPDATE restaurant_orders SET status=:status,
                    accepted_at=CASE WHEN :status='ACCEPTED' THEN CURRENT_TIMESTAMP ELSE accepted_at END
                WHERE id=:id AND ((status='NEW' AND :status IN ('ACCEPTED','CANCELLED'))
                    OR (status='ACCEPTED' AND :status IN ('COMPLETED','CANCELLED')))
                """).param("status",status).param("id",id).update();
        if (modified == 0) throw conflict("Заказ не найден или переход статуса недопустим");
    }

    @Transactional
    public long book(String email, Booking value) {
        OffsetDateTime start = value.startsAt();
        OffsetDateTime end = value.endsAt();
        check(start != null && end != null && start.isAfter(OffsetDateTime.now())
                && end.isAfter(start) && !end.isAfter(start.plusHours(6)), "Введите будущий интервал до шести часов");
        Table table = lockTable(value.tableId());
        check(value.guests() > 0 && value.guests() <= table.seats(), "Проверьте вместимость столика");
        boolean busy = db.sql("""
                SELECT COUNT(*) FROM reservations WHERE table_id=:table AND status<>'CANCELLED'
                   AND starts_at < :ends AND ends_at > :starts
                """).param("table",value.tableId()).param("starts",start).param("ends",end)
                .query(Long.class).single() > 0;
        if (busy) throw conflict("Столик уже забронирован на это время");
        return db.sql("""
                INSERT INTO reservations(table_id,customer_id,starts_at,ends_at,guests)
                VALUES(:table,:user,:starts,:ends,:guests) RETURNING id
                """).param("table",value.tableId()).param("user",userId(email)).param("starts",start)
                .param("ends",end).param("guests",value.guests()).query(Long.class).single();
    }

    public List<Map<String, Object>> bookings(String email, boolean staff) {
        return db.sql("""
                SELECT b.id,r.name AS restaurant,t.number,u.email,b.starts_at,b.ends_at,b.guests,b.status
                FROM reservations b JOIN dining_tables t ON t.id=b.table_id
                JOIN restaurants r ON r.id=t.restaurant_id JOIN users u ON u.id=b.customer_id
                WHERE (:staff OR u.email=:email) ORDER BY b.starts_at,b.id
                """).param("staff",staff).param("email",email).query().listOfRows();
    }

    public void bookingStatus(long id, String status) {
        check(status != null && Set.of("CONFIRMED","CANCELLED").contains(status), "Недопустимый статус");
        int modified = db.sql("""
                UPDATE reservations SET status=:status WHERE id=:id AND ends_at > CURRENT_TIMESTAMP
                AND (status='NEW' OR (status='CONFIRMED' AND :status='CANCELLED'))
                """).param("status",status).param("id",id).update();
        if (modified == 0) throw conflict("Бронь завершена, отсутствует или переход статуса недопустим");
    }

    public Map<String,Object> stats() {
        return db.sql("""
                SELECT (SELECT COUNT(*) FROM users) AS users, COUNT(*) AS orders,
                COUNT(*) FILTER (WHERE status='COMPLETED') AS completed,
                ROUND(AVG(EXTRACT(EPOCH FROM (accepted_at-created_at))/60), 2) AS average_minutes
                FROM restaurant_orders
                """).query().singleRow();
    }

    private Table lockTable(long id) {
        return db.sql("SELECT restaurant_id,number,seats FROM dining_tables WHERE id=:id FOR UPDATE")
                .param("id",id).query((rs,row) -> new Table(rs.getLong(1),rs.getInt(2),rs.getInt(3)))
                .optional().orElseThrow(() -> missing("Столик не найден"));
    }

    private long userId(String email) {
        return db.sql("SELECT id FROM users WHERE email=:email").param("email",email)
                .query(Long.class).single();
    }

    private static BigDecimal decimal(BigDecimal value, int scale, int digits, boolean positive) {
        check(value != null && value.scale() <= scale && value.compareTo(BigDecimal.TEN.pow(digits)) < 0
                && value.signum() >= (positive ? 1 : 0), "Число вне допустимого диапазона или слишком много знаков после запятой");
        return value;
    }

    private static String required(String value, int max) {
        check(value != null && !value.isBlank() && value.strip().length() <= max,
                "Заполните текстовое поле, максимум " + max + " символов");
        return value.strip();
    }

    private static void changed(int count) {
        if (count == 0) throw missing("Запись не найдена");
    }

    private static void check(boolean valid, String message) {
        if (!valid) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,message);
    }

    private static ResponseStatusException missing(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND,message);
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT,message);
    }
}
