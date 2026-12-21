package com.ossradar;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ossradar.compare.CompareController;
import com.ossradar.github.GitHubClient;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class CompareControllerTest {
    @Test
    void comparisonDistinguishesUnreportedCountersFromRealZero() {
        var client = mock(GitHubClient.class);
        var repo = new ObjectMapper().createObjectNode().put("stargazers_count", 0).putNull("forks_count");
        when(client.getRepository("Owner", "A")).thenReturn(repo);
        var response = new CompareController(client).compare(new CompareController.CompareRequest(List.of("Owner/A")));
        var row = (Map<?, ?>) ((List<?>) response.get("repositories")).get(0);
        assertEquals(0, row.get("stars"));
        for (String field : List.of("forks", "openIssues")) {
            org.junit.jupiter.api.Assertions.assertTrue(row.containsKey(field));
            org.junit.jupiter.api.Assertions.assertNull(row.get(field));
        }
    }

    @Test
    void rejectsAnInvalidBatchBeforeLoadingAnyRepository() {
        var client = mock(GitHubClient.class);
        var controller = new CompareController(client);
        for (String bad : java.util.Arrays.asList(null, "/repo", "owner/repo/", "owner/ ")) {
            var input = new CompareController.CompareRequest(java.util.Arrays.asList("owner/valid", bad));
            var error = org.junit.jupiter.api.Assertions.assertThrows(
                    org.springframework.web.server.ResponseStatusException.class, () -> controller.compare(input));
            assertEquals(400, error.getStatusCode().value());
        }
        verifyNoInteractions(client);
    }

    @Test
    void repeatedRepositoryKeepsRequestedRowsButLoadsEvidenceOnlyOncePerRequest() {
        GitHubClient client = mock(GitHubClient.class);
        var node = new ObjectMapper().createObjectNode().put("stargazers_count", 7);
        when(client.getRepository(anyString(), anyString())).thenReturn(node);
        var controller = new CompareController(client);
        var request = new CompareController.CompareRequest(List.of("Owner/A", "Owner/B", "owner/a"));
        var result = controller.compare(request);
        var rows = (List<?>) result.get("repositories");
        assertEquals(request.repositories(), rows.stream().map(row -> ((Map<?, ?>) row).get("fullName")).toList());
        verify(client, times(2)).getRepository(anyString(), anyString());
        verify(client, times(2)).listReleases(anyString(), anyString());
        verify(client, times(2)).listContributors(anyString(), anyString());
        verify(client, times(2)).getCommunityProfile(anyString(), anyString());
        verify(client, times(2)).hasWorkflows(anyString(), anyString());
        controller.compare(new CompareController.CompareRequest(List.of("Owner/A")));
        verify(client, times(2)).getRepository("Owner", "A");
    }
}
