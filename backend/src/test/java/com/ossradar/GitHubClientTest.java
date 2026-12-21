package com.ossradar;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.ossradar.github.GitHubClient;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

class GitHubClientTest {
    @Test
    void emptyGitHubBodyDoesNotFail() {
        RestTemplate rest = mock(RestTemplate.class);
        when(rest.getForEntity(any(URI.class), eq(JsonNode.class)))
                .thenReturn(new ResponseEntity<>(null, HttpStatus.NO_CONTENT));
        GitHubClient client = new GitHubClient(rest, "https://api.github.com");
        assertTrue(client.listContributors("acme", "empty").isEmpty());
        assertTrue(client.listReleases("acme", "empty").isEmpty());
    }

    @Test
    void preservesAnUnlistedUpstreamStatus() {
        RestTemplate rest = mock(RestTemplate.class);
        when(rest.getForEntity(any(URI.class), eq(JsonNode.class)))
                .thenThrow(new RestClientResponseException(
                        "overloaded", 529, "Overloaded", null, new byte[0], StandardCharsets.UTF_8));
        var client = new GitHubClient(rest, "https://api.github.com");
        var problem = org.junit.jupiter.api.Assertions.assertThrows(
                org.springframework.web.server.ResponseStatusException.class,
                () -> client.getRepository("acme", "demo"));
        org.junit.jupiter.api.Assertions.assertEquals(529, problem.getStatusCode().value());
    }

    @Test
    void missingCommunityProfileReturnsNull() {
        RestTemplate rest = mock(RestTemplate.class);
        when(rest.getForEntity(any(URI.class), eq(JsonNode.class)))
                .thenThrow(new RestClientResponseException(
                        "missing", 404, "Not Found", null, new byte[0], StandardCharsets.UTF_8));
        GitHubClient client = new GitHubClient(rest, "https://api.github.com");
        assertNull(client.getCommunityProfile("acme", "none"));
    }

    @Test
    void workflowsDirectoryWithoutYamlIsNotCi() throws Exception {
        RestTemplate rest = mock(RestTemplate.class);
        when(rest.getForEntity(any(URI.class), eq(JsonNode.class)))
                .thenThrow(new RestClientResponseException(
                        "missing", 404, "Not Found", null, new byte[0], StandardCharsets.UTF_8));
        GitHubClient missing = new GitHubClient(rest, "https://api.github.com");
        assertFalse(missing.hasWorkflows("acme", "demo"));

        ObjectMapper mapper = new ObjectMapper();
        ArrayNode notesOnly = mapper.createArrayNode();
        notesOnly.addObject().put("name", "notes.txt").put("type", "file");
        RestTemplate notes = mock(RestTemplate.class);
        when(notes.getForEntity(any(URI.class), eq(JsonNode.class)))
                .thenReturn(new ResponseEntity<>(notesOnly, HttpStatus.OK));
        assertFalse(new GitHubClient(notes, "https://api.github.com").hasWorkflows("acme", "demo"));

        ArrayNode workflows = mapper.createArrayNode();
        workflows.addObject().put("name", "ci.yml").put("type", "file");
        RestTemplate present = mock(RestTemplate.class);
        when(present.getForEntity(any(URI.class), eq(JsonNode.class)))
                .thenReturn(new ResponseEntity<>(workflows, HttpStatus.OK));
        GitHubClient client = new GitHubClient(present, "https://api.github.com");
        assertTrue(client.hasWorkflows("acme", "demo"));
        ArgumentCaptor<URI> captor = ArgumentCaptor.forClass(URI.class);
        verify(present).getForEntity(captor.capture(), eq(JsonNode.class));
        assertTrue(captor.getValue().toString().endsWith("/repos/acme/demo/contents/.github/workflows"));
    }
}
