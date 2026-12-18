package com.ragnews.search.api;

import com.ragnews.common.model.Sentiment;
import com.ragnews.search.config.SearchProperties;
import com.ragnews.search.service.NewsSearchService;
import com.ragnews.search.service.SearchPage;
import com.ragnews.search.service.SearchResult;
import com.ragnews.search.service.SearchUnavailableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SearchControllerTest {

    private final NewsSearchService searchService = mock(NewsSearchService.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        SearchController controller = new SearchController(searchService, new SearchProperties(10, 50, 200, 500));
        mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new ApiExceptionHandler()).build();
    }

    @Test
    void returnsRankedResults() throws Exception {
        when(searchService.search("stock market crash", 1, 10)).thenReturn(new SearchPage(1, List.of(
                new SearchResult("id1", "Shares plunge on Wall Street", "Markets fell sharply.",
                        "https://example.com/1", "NewsAPI", Instant.parse("2025-01-15T08:00:00Z"),
                        Sentiment.NEGATIVE, 0.83))));

        mvc.perform(get("/search").param("q", "  stock market crash "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.query").value("stock market crash"))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.hasNext").value(false))
                .andExpect(jsonPath("$.results[0].title").value("Shares plunge on Wall Street"))
                .andExpect(jsonPath("$.results[0].sentiment").value("negative"))
                .andExpect(jsonPath("$.results[0].score").value(0.83))
                .andExpect(jsonPath("$.results[0].timestamp").value("2025-01-15T08:00:00Z"));
    }

    @Test
    void passesPageAndSizeAndReportsPaging() throws Exception {
        when(searchService.search(anyString(), anyInt(), anyInt())).thenReturn(new SearchPage(7, List.of()));

        mvc.perform(get("/search").param("q", "elections").param("page", "2").param("size", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.hasNext").value(true));
        verify(searchService).search("elections", 2, 3);

        mvc.perform(get("/search").param("q", "elections").param("page", "3").param("size", "3"))
                .andExpect(jsonPath("$.hasNext").value(false));
    }

    @Test
    void rejectsInvalidPagesWith400() throws Exception {
        mvc.perform(get("/search").param("q", "x").param("page", "0")).andExpect(status().isBadRequest());
        mvc.perform(get("/search").param("q", "x").param("page", "abc")).andExpect(status().isBadRequest());
        // 200 reachable results at size 10 = 20 pages
        mvc.perform(get("/search").param("q", "x").param("page", "21")).andExpect(status().isBadRequest());
        mvc.perform(get("/search").param("q", "x").param("page", "2147483647")).andExpect(status().isBadRequest());
        verifyNoInteractions(searchService);
    }

    @Test
    void rejectsInvalidRequestsWith400() throws Exception {
        mvc.perform(get("/search")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Missing required parameter 'q'"));
        mvc.perform(get("/search").param("q", "   ")).andExpect(status().isBadRequest());
        mvc.perform(get("/search").param("q", "x").param("size", "0")).andExpect(status().isBadRequest());
        mvc.perform(get("/search").param("q", "x").param("size", "51")).andExpect(status().isBadRequest());
        mvc.perform(get("/search").param("q", "x").param("size", "abc")).andExpect(status().isBadRequest());
        mvc.perform(get("/search").param("q", "x".repeat(501))).andExpect(status().isBadRequest());
        verifyNoInteractions(searchService);
    }

    @Test
    void returns503WhenOpenSearchIsDown() throws Exception {
        when(searchService.search(anyString(), anyInt(), anyInt()))
                .thenThrow(new SearchUnavailableException("down", null));
        mvc.perform(get("/search").param("q", "anything")).andExpect(status().isServiceUnavailable());
    }
}
