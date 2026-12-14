package com.ossradar;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.ossradar.github.GitHubClient;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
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
    void missingCommunityProfileReturnsNull() {
        RestTemplate rest = mock(RestTemplate.class);
        when(rest.getForEntity(any(URI.class), eq(JsonNode.class)))
                .thenThrow(new RestClientResponseException(
                        "missing", 404, "Not Found", null, new byte[0], StandardCharsets.UTF_8));
        GitHubClient client = new GitHubClient(rest, "https://api.github.com");
        assertNull(client.getCommunityProfile("acme", "none"));
    }
}
