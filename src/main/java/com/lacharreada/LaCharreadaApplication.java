package com.lacharreada;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@SpringBootApplication
@RestController
@RequestMapping("/api")
public class LaCharreadaApplication {

    public record MenuItem(
            String id,
            String name,
            String category,
            String spiceLevel,
            BigDecimal price,
            int calories
    ) {}

    public record OrderItemRequest(String id, int quantity) {}

    public record OrderRequest(String customerName, List<OrderItemRequest> items, String promoCode) {}

    public record OrderResponse(
            String orderId,
            String customerName,
            String status,
            BigDecimal total,
            Instant createdAt
    ) {}

    private static final List<MenuItem> MENU = List.of(
            new MenuItem("taco-al-pastor", "Tacos Al Pastor (3)", "Tacos", "Medium", new BigDecimal("11.50"), 540),
            new MenuItem("quesabirria-plate", "Crispy Quesabirria & Consome", "Quesabirria", "Medium", new BigDecimal("14.95"), 760),
            new MenuItem("california-burrito", "La Charreada Super Burrito", "Burritos & Bowls", "Mild", new BigDecimal("13.75"), 890),
            new MenuItem("street-elote", "Charred Street Elote", "Sides & Elote", "Mild", new BigDecimal("5.50"), 320),
            new MenuItem("carne-asada-tacos", "Mesquite Carne Asada Tacos (3)", "Tacos", "Mild", new BigDecimal("12.25"), 580),
            new MenuItem("habanero-diabla-burrito", "Diabla Birria Crunchwrap", "Quesabirria", "Fuego", new BigDecimal("13.50"), 790),
            new MenuItem("horchata-grande", "Cinnamon Horchata (24 oz)", "Aguas Frescas", "Mild", new BigDecimal("4.50"), 240),
            new MenuItem("jamaica-agua", "Hibiscus Agua de Jamaica (24 oz)", "Aguas Frescas", "Mild", new BigDecimal("4.25"), 140)
    );

    private static final Set<String> FREE_SALSA_CUPS =
            Set.of("salsa-verde", "salsa-roja", "salsa-macha", "salsa-habanero");

    // Custom plates. Keep these in step with BUILDER_OPTIONS in index.html.
    private static final Map<String, BigDecimal> BASES = Map.of(
            "tacos", new BigDecimal("9.00"), "burrito", new BigDecimal("10.50"), "bowl", new BigDecimal("10.25"));
    private static final Map<String, BigDecimal> PROTEINS = Map.of(
            "pastor", new BigDecimal("2.50"), "asada", new BigDecimal("3.25"), "birria", new BigDecimal("3.50"),
            "pollo", new BigDecimal("2.00"), "rajas", new BigDecimal("1.50"));
    private static final Set<String> BUILDER_SALSAS = Set.of("verde", "roja", "habanero");
    private static final Map<String, BigDecimal> EXTRAS = Map.of(
            "guac", new BigDecimal("1.75"), "queso", new BigDecimal("1.50"),
            "pineapple", new BigDecimal("0.75"), "consome", new BigDecimal("2.25"));

    private final Map<String, OrderResponse> orders = new ConcurrentHashMap<>();
    private final AtomicInteger orderSeq = new AtomicInteger(1000);

    public static void main(String[] args) {
        SpringApplication.run(LaCharreadaApplication.class, args);
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of(
                "status", "UP",
                "service", "la-charreada-webapp",
                "javaVersion", System.getProperty("java.version")
        );
    }

    @GetMapping("/menu")
    public List<MenuItem> getMenu(@RequestParam(required = false) String category) {
        if (category == null || category.isBlank() || category.equalsIgnoreCase("All")) {
            return MENU;
        }
        return MENU.stream()
                .filter(item -> item.category().equalsIgnoreCase(category))
                .toList();
    }

    @PostMapping("/orders")
    public ResponseEntity<OrderResponse> createOrder(@RequestBody OrderRequest request) {
        if (request == null || request.items() == null || request.items().isEmpty()) {
            return ResponseEntity.badRequest().build();
        }

        // Prices come from the server. A price sent by the browser could be anything.
        if (!request.items().stream().allMatch(i -> i != null && priceOf(i.id()) != null)) {
            return ResponseEntity.badRequest().build();
        }

        BigDecimal subtotal = request.items().stream()
                .map(i -> priceOf(i.id()).multiply(BigDecimal.valueOf(Math.max(1, i.quantity()))))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal discount = "CHARRO10".equalsIgnoreCase(request.promoCode())
                ? subtotal.multiply(new BigDecimal("0.10"))
                : BigDecimal.ZERO;

        BigDecimal taxed = subtotal.subtract(discount).max(BigDecimal.ZERO);
        BigDecimal total = taxed.multiply(new BigDecimal("1.085")).setScale(2, RoundingMode.HALF_UP);

        String orderId = "LC-" + orderSeq.incrementAndGet();
        String customer = (request.customerName() == null || request.customerName().isBlank())
                ? "Amigo"
                : request.customerName().trim();

        OrderResponse response = new OrderResponse(orderId, customer, "ON_THE_COMAL", total, Instant.now());
        orders.put(orderId, response);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /** Unit price of an item, or null when the shop does not sell it. */
    private static BigDecimal priceOf(String id) {
        if (id == null) {
            return null;
        }
        if (FREE_SALSA_CUPS.contains(id)) {
            return BigDecimal.ZERO;
        }
        if (id.startsWith("custom-")) {
            return customPlatePrice(id);
        }
        return MENU.stream().filter(m -> m.id().equals(id)).map(MenuItem::price).findFirst().orElse(null);
    }

    /** The page builds these ids as custom-base-protein-salsa-extra_extra; the extras can be empty. */
    private static BigDecimal customPlatePrice(String id) {
        String[] part = id.split("-", -1);
        if (part.length != 5 || !BUILDER_SALSAS.contains(part[3])) {
            return null;
        }
        List<BigDecimal> prices = new ArrayList<>();
        prices.add(BASES.get(part[1]));
        prices.add(PROTEINS.get(part[2]));
        if (!part[4].isEmpty()) {
            for (String extra : part[4].split("_")) {
                prices.add(EXTRAS.get(extra));
            }
        }
        return prices.contains(null) ? null : prices.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @GetMapping("/orders/{orderId}")
    public ResponseEntity<OrderResponse> getOrder(@PathVariable String orderId) {
        OrderResponse order = orders.get(orderId);
        return order != null ? ResponseEntity.ok(order) : ResponseEntity.notFound().build();
    }
}
