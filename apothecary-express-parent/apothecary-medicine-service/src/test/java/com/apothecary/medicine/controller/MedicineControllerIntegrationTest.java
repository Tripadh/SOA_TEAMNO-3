package com.apothecary.medicine.controller;

import com.apothecary.medicine.repository.MedicineRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "eureka.client.enabled=false")
class MedicineControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MedicineRepository medicineRepository;

    @BeforeEach
    void setUp() {
        medicineRepository.deleteAll();
    }

    @Test
    void medicineCrudAndAtomicStockLifecycle() throws Exception {
        String createBody = """
                {
                  "name": "Ibuprofen 400mg",
                  "category": "Pain Relief",
                  "price": 45.00,
                  "stockQuantity": 20,
                  "prescriptionRequired": false
                }
                """;

        MvcResult createResult = mockMvc.perform(post("/api/medicines")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name", is("Ibuprofen 400mg")))
                .andExpect(jsonPath("$.stockQuantity", is(20)))
                .andReturn();

        JsonNode created = objectMapper.readTree(createResult.getResponse().getContentAsString());
        long medId = created.get("medicineId").asLong();

        mockMvc.perform(get("/api/medicines"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));

        mockMvc.perform(get("/api/medicines/" + medId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name", is("Ibuprofen 400mg")));

        // Reserve 15 units atomically -> remaining 5
        mockMvc.perform(post("/api/medicines/" + medId + "/reserve").param("quantity", "15"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/medicines/" + medId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stockQuantity", is(5)));

        // Reserve 10 units -> 409 Insufficient stock, stock stays 5
        mockMvc.perform(post("/api/medicines/" + medId + "/reserve").param("quantity", "10"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error", is("INSUFFICIENT_STOCK")));

        mockMvc.perform(get("/api/medicines/" + medId))
                .andExpect(jsonPath("$.stockQuantity", is(5)));

        // Non-positive reserve quantity -> 400 Bad Request
        mockMvc.perform(post("/api/medicines/" + medId + "/reserve").param("quantity", "-5"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", is("INVALID_ARGUMENT")));

        // Restore 5 units -> stock becomes 10
        mockMvc.perform(post("/api/medicines/" + medId + "/restore").param("quantity", "5"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/medicines/" + medId))
                .andExpect(jsonPath("$.stockQuantity", is(10)));

        // Admin stock update -> 50
        mockMvc.perform(patch("/api/medicines/" + medId + "/stock")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stockQuantity\": 50}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stockQuantity", is(50)));

        // Unknown medicine -> 404
        mockMvc.perform(get("/api/medicines/99999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error", is("MEDICINE_NOT_FOUND")));
    }

    @Test
    void invalidMedicinePayloadReturnsBadRequest() throws Exception {
        String invalidBody = """
                {
                  "name": "",
                  "category": "",
                  "price": -10,
                  "stockQuantity": -1,
                  "prescriptionRequired": null
                }
                """;
        mockMvc.perform(post("/api/medicines")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", is("VALIDATION_FAILED")));
    }
}
