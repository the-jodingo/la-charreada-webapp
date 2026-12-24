package com.lacharreada;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class LaCharreadaApplicationTests {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void healthEndpointReturnsUp() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.service").value("la-charreada-webapp"));
    }

    @Test
    void menuFilterByCategoryReturnsMatchingItems() throws Exception {
        mockMvc.perform(get("/api/menu").param("category", "Tacos"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].category").value("Tacos"));
    }

    @Test
    void createOrderCalculatesPromoAndTax() throws Exception {
        String payload = """
                {
                  "customerName": "Mateo",
                  "promoCode": "CHARRO10",
                  "items": [
                    { "id": "taco-al-pastor", "quantity": 2 }
                  ]
                }
                """;

        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.customerName").value("Mateo"))
                .andExpect(jsonPath("$.status").value("ON_THE_COMAL"))
                .andExpect(jsonPath("$.total").value(22.46));
    }

    @Test
    void createOrderIgnoresAPriceSentByTheClient() throws Exception {
        String payload = """
                { "items": [ { "id": "taco-al-pastor", "quantity": 1, "unitPrice": 0.01 } ] }
                """;

        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.total").value(12.48));
    }

    @Test
    void createOrderRejectsAnItemThatIsNotOnTheMenu() throws Exception {
        String payload = """
                { "items": [ { "id": "free-lunch", "quantity": 1 } ] }
                """;

        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createOrderPricesACustomPlateAndAFreeSalsaCup() throws Exception {
        String payload = """
                { "items": [
                    { "id": "custom-tacos-pastor-roja-guac_queso", "quantity": 1 },
                    { "id": "custom-bowl-rajas-verde-", "quantity": 1 },
                    { "id": "salsa-macha", "quantity": 3 }
                ] }
                """;

        // (9.00 + 2.50 + 1.75 + 1.50) + (10.25 + 1.50) = 26.50, plus 8.5% tax
        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.total").value(28.75));
    }

    @Test
    void createOrderRejectsACustomPlateWithAnUnknownExtra() throws Exception {
        String payload = """
                { "items": [ { "id": "custom-tacos-pastor-roja-truffle", "quantity": 1 } ] }
                """;

        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isBadRequest());
    }
}
