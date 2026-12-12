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
                    { "id": "taco-al-pastor", "name": "Tacos Al Pastor (3)", "quantity": 2, "unitPrice": 11.50 }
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
}
