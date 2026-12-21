package com.ossradar;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ossradar.github.GitHubClient;
import com.ossradar.report.ReportController;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ReportMarkdownTest {
    @Test
    void exportExplainsEachDimensionUsingItsCalculatedScore() throws Exception {
        var client = mock(GitHubClient.class);
        var mapper = new ObjectMapper();
        when(client.getRepository("a", "b")).thenReturn(mapper.createObjectNode().put("archived", true));
        var mvc = MockMvcBuilders.standaloneSetup(new ReportController(client, mapper)).build();
        var json = mapper.readTree(mvc.perform(get("/api/reports/a/b.json"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        var md = mvc.perform(get("/api/reports/a/b.md"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(md.contains("## Score breakdown\n"));
        for (var dimension : json.path("dimensions")) {
            assertTrue(md.contains("- " + dimension.path("id").asText() + ": "
                    + dimension.path("score").asText() + "/100"), dimension.toString());
            assertTrue(md.contains(dimension.path("calculation").asText()));
        }
    }

    @Test
    void exportShowsTheSameFlagsAndMissingInputsAsJson() throws Exception {
        var mapper = new ObjectMapper();
        var repo = mapper.createObjectNode().put("archived", true).put("full_name", "example/sample");
        var client = mock(GitHubClient.class);
        when(client.getRepository("example", "sample")).thenReturn(repo);
        when(client.listReleases("example", "sample")).thenReturn(List.of());
        when(client.listContributors("example", "sample")).thenReturn(List.of());
        var mvc = MockMvcBuilders.standaloneSetup(new ReportController(client, mapper)).build();
        var json = mapper.readTree(mvc.perform(get("/api/reports/example/sample.json"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        var markdown = mvc.perform(get("/api/reports/example/sample.md"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(markdown.contains("## Evidence"));
        var flags = markdown.substring(markdown.indexOf("## Risk flags"), markdown.indexOf("## Missing data"));
        var missing = markdown.substring(markdown.indexOf("## Missing data"), markdown.indexOf("## Evidence"));
        assertFalse(json.path("riskFlags").isEmpty());
        assertFalse(json.path("missingData").isEmpty());
        json.path("riskFlags").forEach(flag -> assertTrue(flags.contains("- " + flag.asText() + "\n")));
        json.path("missingData").forEach(input -> assertTrue(missing.contains("- " + input.asText() + "\n")));
    }
}