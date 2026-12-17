package com.restaurant;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** JDBC access layer for menu items and orders. */
public class Database {

    public record OrderLine(int menuItemId, int quantity) {}

    private static final int CONNECT_ATTEMPTS = 30;

    // name, category, description, price, emoji
    private static final String[][] SEED_MENU = {
        {"Paneer Tikka", "Starters", "Char-grilled cottage cheese with mint chutney", "220", "🧀"},
        {"Chicken 65", "Starters", "Crispy Chennai-style spicy chicken bites", "240", "🍗"},
        {"Veg Samosa", "Starters", "Golden pastry with spiced potato filling", "60", "🥟"},
        {"Gobi Manchurian", "Starters", "Cauliflower tossed in tangy soy-garlic sauce", "180", "🥦"},
        {"Butter Chicken", "Main Course", "Tender chicken in creamy tomato makhani gravy", "320", "🍛"},
        {"Paneer Butter Masala", "Main Course", "Cottage cheese in rich buttery gravy", "280", "🧈"},
        {"Dal Tadka", "Main Course", "Slow-cooked lentils finished with ghee tempering", "180", "🥣"},
        {"Hyderabadi Chicken Biryani", "Biryani", "Dum-cooked basmati with saffron and chicken", "260", "🍚"},
        {"Veg Dum Biryani", "Biryani", "Fragrant vegetable biryani with fried onions", "220", "🥘"},
        {"Mutton Biryani", "Biryani", "Slow-cooked mutton layered with aromatic rice", "340", "🍖"},
        {"Butter Naan", "Breads", "Soft leavened bread brushed with butter", "50", "🍞"},
        {"Tandoori Roti", "Breads", "Whole wheat bread baked in clay oven", "25", "🫓"},
        {"Gulab Jamun", "Desserts", "Milk-solid dumplings soaked in rose syrup", "90", "🍮"},
        {"Double Ka Meetha", "Desserts", "Hyderabadi bread pudding with nuts", "120", "🍯"},
        {"Masala Chai", "Drinks", "Spiced milk tea brewed fresh", "40", "🍵"},
        {"Mango Lassi", "Drinks", "Chilled yogurt drink with Alphonso mango", "110", "🥭"},
        {"Fresh Lime Soda", "Drinks", "Sweet or salted soda with lime", "80", "🍋"},
    };

    private final String url;
    private final String user;
    private final String password;

    public Database(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
    }

    private Connection connect() throws SQLException {
        return DriverManager.getConnection(url, user, password);
    }

    /** Waits for PostgreSQL to accept connections, then creates the schema and seeds the menu. */
    public void initialize() throws SQLException, InterruptedException {
        SQLException last = null;
        for (int attempt = 1; attempt <= CONNECT_ATTEMPTS; attempt++) {
            try (Connection c = connect()) {
                createSchema(c);
                seedMenu(c);
                System.out.println("Database ready");
                return;
            } catch (SQLException e) {
                last = e;
                System.err.println("Database not ready (attempt " + attempt + "/" + CONNECT_ATTEMPTS + "): " + e.getMessage());
                Thread.sleep(2000);
            }
        }
        throw last;
    }

    private static void createSchema(Connection c) throws SQLException {
        String[] statements = {
            """
            CREATE TABLE IF NOT EXISTS menu_items (
                id          SERIAL PRIMARY KEY,
                name        VARCHAR(120) NOT NULL,
                category    VARCHAR(60)  NOT NULL,
                description VARCHAR(500),
                price       NUMERIC(10,2) NOT NULL CHECK (price >= 0),
                emoji       VARCHAR(16),
                available   BOOLEAN NOT NULL DEFAULT TRUE
            )""",
            """
            CREATE TABLE IF NOT EXISTS orders (
                id            SERIAL PRIMARY KEY,
                customer_name VARCHAR(120) NOT NULL,
                table_number  INTEGER,
                status        VARCHAR(20)  NOT NULL DEFAULT 'PENDING',
                total         NUMERIC(10,2) NOT NULL,
                created_at    TIMESTAMP NOT NULL DEFAULT NOW()
            )""",
            """
            CREATE TABLE IF NOT EXISTS order_items (
                id           SERIAL PRIMARY KEY,
                order_id     INTEGER NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
                menu_item_id INTEGER NOT NULL REFERENCES menu_items(id),
                item_name    VARCHAR(120) NOT NULL,
                unit_price   NUMERIC(10,2) NOT NULL,
                quantity     INTEGER NOT NULL CHECK (quantity > 0)
            )""",
        };
        try (Statement s = c.createStatement()) {
            for (String sql : statements) {
                s.execute(sql);
            }
        }
    }

    private static void seedMenu(Connection c) throws SQLException {
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM menu_items")) {
            rs.next();
            if (rs.getLong(1) > 0) {
                return;
            }
        }
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO menu_items (name, category, description, price, emoji) VALUES (?, ?, ?, ?, ?)")) {
            for (String[] item : SEED_MENU) {
                ps.setString(1, item[0]);
                ps.setString(2, item[1]);
                ps.setString(3, item[2]);
                ps.setBigDecimal(4, new BigDecimal(item[3]));
                ps.setString(5, item[4]);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    public List<Map<String, Object>> listMenu() throws SQLException {
        List<Map<String, Object>> items = new ArrayList<>();
        String sql = "SELECT id, name, category, description, price, emoji, available FROM menu_items ORDER BY category, id";
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", rs.getLong("id"));
                item.put("name", rs.getString("name"));
                item.put("category", rs.getString("category"));
                item.put("description", rs.getString("description"));
                item.put("price", rs.getBigDecimal("price"));
                item.put("emoji", rs.getString("emoji"));
                item.put("available", rs.getBoolean("available"));
                items.add(item);
            }
        }
        return items;
    }

    public long addMenuItem(String name, String category, String description, BigDecimal price, String emoji) throws SQLException {
        String sql = "INSERT INTO menu_items (name, category, description, price, emoji) VALUES (?, ?, ?, ?, ?) RETURNING id";
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, name);
            ps.setString(2, category);
            ps.setString(3, description);
            ps.setBigDecimal(4, price);
            ps.setString(5, emoji);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    public boolean setMenuAvailability(long id, boolean available) throws SQLException {
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement("UPDATE menu_items SET available = ? WHERE id = ?")) {
            ps.setBoolean(1, available);
            ps.setLong(2, id);
            return ps.executeUpdate() > 0;
        }
    }

    /** Creates an order. Prices are always read from the database, never trusted from the client. */
    public long createOrder(String customerName, Integer tableNumber, List<OrderLine> lines) throws SQLException {
        try (Connection c = connect()) {
            c.setAutoCommit(false);
            try {
                List<Object[]> priced = new ArrayList<>();
                BigDecimal total = BigDecimal.ZERO;
                try (PreparedStatement ps = c.prepareStatement("SELECT name, price FROM menu_items WHERE id = ? AND available")) {
                    for (OrderLine line : lines) {
                        ps.setInt(1, line.menuItemId());
                        try (ResultSet rs = ps.executeQuery()) {
                            if (!rs.next()) {
                                throw new IllegalArgumentException("Menu item " + line.menuItemId() + " is not available");
                            }
                            String name = rs.getString("name");
                            BigDecimal price = rs.getBigDecimal("price");
                            total = total.add(price.multiply(BigDecimal.valueOf(line.quantity())));
                            priced.add(new Object[] {line.menuItemId(), name, price, line.quantity()});
                        }
                    }
                }

                long orderId;
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO orders (customer_name, table_number, total) VALUES (?, ?, ?) RETURNING id")) {
                    ps.setString(1, customerName);
                    if (tableNumber == null) {
                        ps.setNull(2, Types.INTEGER);
                    } else {
                        ps.setInt(2, tableNumber);
                    }
                    ps.setBigDecimal(3, total);
                    try (ResultSet rs = ps.executeQuery()) {
                        rs.next();
                        orderId = rs.getLong(1);
                    }
                }

                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO order_items (order_id, menu_item_id, item_name, unit_price, quantity) VALUES (?, ?, ?, ?, ?)")) {
                    for (Object[] p : priced) {
                        ps.setLong(1, orderId);
                        ps.setInt(2, (Integer) p[0]);
                        ps.setString(3, (String) p[1]);
                        ps.setBigDecimal(4, (BigDecimal) p[2]);
                        ps.setInt(5, (Integer) p[3]);
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }

                c.commit();
                return orderId;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        }
    }

    public List<Map<String, Object>> listOrders() throws SQLException {
        try (Connection c = connect()) {
            return queryOrders(c, null);
        }
    }

    public Map<String, Object> getOrder(long id) throws SQLException {
        try (Connection c = connect()) {
            List<Map<String, Object>> orders = queryOrders(c, id);
            return orders.isEmpty() ? null : orders.get(0);
        }
    }

    public boolean updateOrderStatus(long id, String status) throws SQLException {
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement("UPDATE orders SET status = ? WHERE id = ?")) {
            ps.setString(1, status);
            ps.setLong(2, id);
            return ps.executeUpdate() > 0;
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> queryOrders(Connection c, Long id) throws SQLException {
        String where = id == null ? "" : "WHERE id = ? ";
        String sql = "SELECT id, customer_name, table_number, status, total, created_at FROM orders "
                + where + "ORDER BY created_at DESC, id DESC";
        Map<Long, Map<String, Object>> orders = new LinkedHashMap<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            if (id != null) {
                ps.setLong(1, id);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long orderId = rs.getLong("id");
                    Map<String, Object> order = new LinkedHashMap<>();
                    order.put("id", orderId);
                    order.put("customerName", rs.getString("customer_name"));
                    int table = rs.getInt("table_number");
                    order.put("tableNumber", rs.wasNull() ? null : table);
                    order.put("status", rs.getString("status"));
                    order.put("total", rs.getBigDecimal("total"));
                    Timestamp createdAt = rs.getTimestamp("created_at");
                    order.put("createdAt", createdAt.toLocalDateTime().toString());
                    order.put("items", new ArrayList<Map<String, Object>>());
                    orders.put(orderId, order);
                }
            }
        }
        if (orders.isEmpty()) {
            return new ArrayList<>();
        }

        String itemSql = "SELECT order_id, menu_item_id, item_name, unit_price, quantity FROM order_items "
                + "WHERE order_id = ANY(?) ORDER BY id";
        try (PreparedStatement ps = c.prepareStatement(itemSql)) {
            ps.setArray(1, c.createArrayOf("bigint", orders.keySet().toArray(new Long[0])));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("menuItemId", rs.getLong("menu_item_id"));
                    item.put("name", rs.getString("item_name"));
                    item.put("unitPrice", rs.getBigDecimal("unit_price"));
                    item.put("quantity", rs.getInt("quantity"));
                    ((List<Map<String, Object>>) orders.get(rs.getLong("order_id")).get("items")).add(item);
                }
            }
        }
        return new ArrayList<>(orders.values());
    }
}
