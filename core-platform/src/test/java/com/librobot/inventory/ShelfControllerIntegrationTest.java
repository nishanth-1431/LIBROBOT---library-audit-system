package com.librobot.inventory;

import com.librobot.common.TenantContext;
import com.librobot.inventory.dto.UpdateShelfMapRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Testcontainers
class ShelfControllerIntegrationTest {

    @Container
    @ServiceConnection
    static MySQLContainer mysql = new MySQLContainer("mysql:8.0")
            .withDatabaseName("librobot_shelf_it")
            .withUsername("testuser")
            .withPassword("testpass");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ShelfRepository shelfRepository;

    @Autowired
    private BookRepository bookRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        shelfRepository.deleteAll();
        bookRepository.deleteAll();
    }

    @Test
    @DisplayName("PUT and GET /api/v1/shelves updates and returns shelf map and shelvesInUse")
    void updateAndGetShelves_Success() throws Exception {
        bookRepository.save(new Book("default-tenant", "CS-01", "Algorithms", "CLRS", "Computer Science", BookStatus.AVAILABLE, "C1"));

        Map<String, String> map = new LinkedHashMap<>();
        map.put("Computer Science", "C1");
        map.put("Electronics", "F1");

        mockMvc.perform(put("/api/v1/shelves")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateShelfMapRequest(map))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shelfMap['Computer Science']", is("C1")))
                .andExpect(jsonPath("$.shelfMap['Electronics']", is("F1")))
                .andExpect(jsonPath("$.shelvesInUse", contains("C1")));

        mockMvc.perform(get("/api/v1/shelves"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shelves", hasSize(2)));
    }

    @Test
    @DisplayName("PUT /api/v1/shelves rejects duplicate shelf codes with 400 Problem Details")
    void updateShelves_DuplicateCode_Returns400() throws Exception {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("Physics", "H1");
        map.put("Maths", "H1");

        mockMvc.perform(put("/api/v1/shelves")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateShelfMapRequest(map))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title", is("Invalid Argument")))
                .andExpect(jsonPath("$.stackTrace").doesNotExist());
    }
}
