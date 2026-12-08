package com.cinex.catalog;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(CatalogController.class)
class CatalogControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void returnsAllFiveCities() throws Exception {
        mockMvc.perform(get("/api/catalog/cities"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(5));
    }

    @Test
    void searchesCitiesByQuery() throws Exception {
        mockMvc.perform(get("/api/catalog/cities/search").param("q", "mum"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Mumbai"));
    }

    @Test
    void discoversExperiencesByCategory() throws Exception {
        mockMvc.perform(get("/api/catalog/discover").param("city", "Mumbai").param("category", "events"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.items[0].category").value("events"));
    }
}
