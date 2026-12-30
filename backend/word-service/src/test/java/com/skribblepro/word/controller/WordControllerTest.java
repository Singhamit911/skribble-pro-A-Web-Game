package com.skribblepro.word.controller;

import com.skribblepro.word.service.WordService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WordControllerTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        WordController controller = new WordController(new WordService());
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    @DisplayName("GET /words returns category and requested count of words")
    void testGetWordsEndpoint() throws Exception {
        mockMvc.perform(get("/words")
                        .param("category", "Gaming")
                        .param("count", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.category").value("Gaming"))
                .andExpect(jsonPath("$.words", hasSize(3)));
    }

    @Test
    @DisplayName("GET /words/categories returns all 6 curated categories")
    void testGetCategoriesEndpoint() throws Exception {
        mockMvc.perform(get("/words/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(6)))
                .andExpect(jsonPath("$[4]").value("Tech"))
                .andExpect(jsonPath("$[5]").value("Movies"));
    }
}
