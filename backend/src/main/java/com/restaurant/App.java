package com.restaurant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.InetSocketAddress;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;

/** REST API for the restaurant: menu management, ordering and kitchen order status. */
public final class App {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final List<String> ORDER_STATUSES = List.of("PENDING", "PREPARING", "READY", "SERVED", "CANCELLED");
    private static final BigDecimal MAX_PRICE = new BigDecimal("99999999.99");

    private App() {}

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(env("PORT", "8080"));
        Database db = new Database(
                env("DATABASE_URL", "jdbc:postgresql://localhost:5432/restaurant"),
                env("DB_USER", "restaurant"),
                env("DB_PASSWORD", "restaurant"));
        db.initialize();

        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/api/", exchange -> handle(exchange, db));
        server.setExecutor(Executors.newFixedThreadPool(8));
        server.start();
        System.out.println("Restaurant API listening on port " + port);
    }

    private static void handle(HttpExchange exchange, Database db) {
        try {
            route(exchange, db);
        } catch (ApiException e) {
            sendError(exchange, e.status, e.getMessage());
        } catch (IOException | IllegalArgumentException e) {
            sendError(exchange, 400, e instanceof IllegalArgumentException ? e.getMessage() : "Invalid JSON body");
        } catch (SQLException e) {
            System.err.println("Database error: " + e.getMessage());
            sendError(exchange, 500, "Database error");
        } catch (RuntimeException e) {
            e.printStackTrace();
            sendError(exchange, 500, "Internal server error");
        }
    }

    private static void route(HttpExchange exchange, Database db) throws IOException, SQLException {
        String method = exchange.getRequestMethod();
        String[] parts = Arrays.stream(exchange.getRequestURI().getPath().split("/"))
                .filter(s -> !s.isEmpty())
                .toArray(String[]::new);
        // parts[0] is always "api" because of the "/api/" context.

        if (parts.length == 2 && parts[1].equals("health") && method.equals("GET")) {
            send(exchange, 200, Map.of("status", "ok"));
        } else if (parts.length >= 2 && parts[1].equals("menu")) {
            handleMenu(exchange, db, parts);
        } else if (parts.length >= 2 && parts[1].equals("orders")) {
            handleOrders(exchange, db, parts);
        } else {
            throw new ApiException(404, "Not found");
        }
    }

    private static void handleMenu(HttpExchange exchange, Database db, String[] parts) throws IOException, SQLException {
        String method = exchange.getRequestMethod();

        if (parts.length == 2 && method.equals("GET")) {
            send(exchange, 200, db.listMenu());
            return;
        }
        if (parts.length == 2 && method.equals("POST")) {
            JsonNode body = readBody(exchange);
            String name = requiredText(body, "name", 120);
            String category = requiredText(body, "category", 60);
            String description = optionalText(body, "description", 500);
            String emoji = optionalText(body, "emoji", 16);
            JsonNode priceNode = body.get("price");
            if (priceNode == null || !priceNode.isNumber()) {
                throw new IllegalArgumentException("price must be a number");
            }
            BigDecimal price = priceNode.decimalValue().setScale(2, RoundingMode.HALF_UP);
            if (price.signum() < 0 || price.compareTo(MAX_PRICE) > 0) {
                throw new IllegalArgumentException("price must be between 0 and " + MAX_PRICE);
            }
            long id = db.addMenuItem(name, category, description, price, emoji);
            send(exchange, 201, Map.of("id", id, "name", name, "price", price));
            return;
        }
        if (parts.length == 4 && parts[3].equals("availability") && method.equals("PATCH")) {
            long id = parseId(parts[2]);
            JsonNode available = readBody(exchange).get("available");
            if (available == null || !available.isBoolean()) {
                throw new IllegalArgumentException("available must be true or false");
            }
            if (!db.setMenuAvailability(id, available.booleanValue())) {
                throw new ApiException(404, "Menu item not found");
            }
            send(exchange, 200, Map.of("id", id, "available", available.booleanValue()));
            return;
        }
        throw new ApiException(404, "Not found");
    }

    private static void handleOrders(HttpExchange exchange, Database db, String[] parts) throws IOException, SQLException {
        String method = exchange.getRequestMethod();

        if (parts.length == 2 && method.equals("GET")) {
            send(exchange, 200, db.listOrders());
            return;
        }
        if (parts.length == 2 && method.equals("POST")) {
            JsonNode body = readBody(exchange);
            String customerName = requiredText(body, "customerName", 120);

            Integer tableNumber = null;
            JsonNode tableNode = body.get("tableNumber");
            if (tableNode != null && !tableNode.isNull()) {
                if (!tableNode.isIntegralNumber() || tableNode.intValue() <= 0) {
                    throw new IllegalArgumentException("tableNumber must be a positive integer");
                }
                tableNumber = tableNode.intValue();
            }

            JsonNode itemsNode = body.get("items");
            if (itemsNode == null || !itemsNode.isArray() || itemsNode.isEmpty()) {
                throw new IllegalArgumentException("items must be a non-empty array");
            }
            List<Database.OrderLine> lines = new ArrayList<>();
            for (JsonNode item : itemsNode) {
                JsonNode menuItemId = item.get("menuItemId");
                JsonNode quantity = item.get("quantity");
                if (menuItemId == null || !menuItemId.isIntegralNumber()
                        || quantity == null || !quantity.isIntegralNumber()
                        || quantity.intValue() < 1 || quantity.intValue() > 50) {
                    throw new IllegalArgumentException("Each item needs menuItemId and quantity (1-50)");
                }
                lines.add(new Database.OrderLine(menuItemId.intValue(), quantity.intValue()));
            }

            long orderId = db.createOrder(customerName, tableNumber, lines);
            send(exchange, 201, db.getOrder(orderId));
            return;
        }
        if (parts.length == 4 && parts[3].equals("status") && method.equals("PATCH")) {
            long id = parseId(parts[2]);
            String status = requiredText(readBody(exchange), "status", 20).toUpperCase();
            if (!ORDER_STATUSES.contains(status)) {
                throw new IllegalArgumentException("status must be one of " + ORDER_STATUSES);
            }
            if (!db.updateOrderStatus(id, status)) {
                throw new ApiException(404, "Order not found");
            }
            send(exchange, 200, db.getOrder(id));
            return;
        }
        throw new ApiException(404, "Not found");
    }

    private static JsonNode readBody(HttpExchange exchange) throws IOException {
        JsonNode node = JSON.readTree(exchange.getRequestBody());
        if (node == null || !node.isObject()) {
            throw new IllegalArgumentException("Request body must be a JSON object");
        }
        return node;
    }

    private static String requiredText(JsonNode body, String field, int maxLength) {
        String value = optionalText(body, field, maxLength);
        if (value == null) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value;
    }

    private static String optionalText(JsonNode body, String field, int maxLength) {
        JsonNode node = body.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isTextual()) {
            throw new IllegalArgumentException(field + " must be text");
        }
        String value = node.textValue().trim();
        if (value.length() > maxLength) {
            throw new IllegalArgumentException(field + " must be at most " + maxLength + " characters");
        }
        return value.isEmpty() ? null : value;
    }

    private static long parseId(String raw) {
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid id: " + raw);
        }
    }

    private static void send(HttpExchange exchange, int status, Object body) throws IOException {
        byte[] bytes = body == null ? new byte[0] : JSON.writeValueAsBytes(body);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static void sendError(HttpExchange exchange, int status, String message) {
        try {
            send(exchange, status, Map.of("error", message == null ? "Request failed" : message));
        } catch (IOException ignored) {
            exchange.close();
        }
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static final class ApiException extends RuntimeException {
        private final int status;

        ApiException(int status, String message) {
            super(message);
            this.status = status;
        }
    }
}
