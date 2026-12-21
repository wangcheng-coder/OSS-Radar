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
