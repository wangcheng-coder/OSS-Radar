package com.ossradar.compare;

import com.fasterxml.jackson.databind.JsonNode;
import com.ossradar.github.GitHubClient;
import com.ossradar.health.HealthScoreService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/compare")
public class CompareController {
    private final GitHubClient gitHubClient;
    private final HealthScoreService healthScoreService = new HealthScoreService();

    public CompareController(GitHubClient gitHubClient) {
        this.gitHubClient = gitHubClient;
    }

    @PostMapping
    public Map<String, Object> compare(@RequestBody CompareRequest req) {
        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, Map<String, Object>> evidenceByName = new HashMap<>();
        if (req == null || req.repositories() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "repositories array is required");
        }
        var parsed = req.repositories().stream().map(GitHubClient::splitFullName).toList();
        for (int i = 0; i < parsed.size(); i++) {
            String fullName = req.repositories().get(i);
            String[] parts = parsed.get(i);
            var evidence = evidenceByName.computeIfAbsent(fullName.toLowerCase(Locale.ROOT),
                    key -> loadEvidence(parts[0], parts[1]));
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("fullName", fullName);
            row.putAll(evidence);
            rows.add(row);
        }
        return Map.of(
                "note", "Comparison is evidence-based; ranking by stars alone is intentionally avoided.",
                "repositories", rows);
    }

    private Map<String, Object> loadEvidence(String owner, String name) {
        JsonNode repo = gitHubClient.getRepository(owner, name);
        var health = healthScoreService.score(
                repo,
                gitHubClient.listReleases(owner, name),
                gitHubClient.listContributors(owner, name),
                gitHubClient.getCommunityProfile(owner, name),
                gitHubClient.hasWorkflows(owner, name));
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("stars", reportedCount(repo, "stargazers_count"));
        row.put("forks", reportedCount(repo, "forks_count"));
        row.put("openIssues", reportedCount(repo, "open_issues_count"));
        row.put("license", repo.path("license").path("spdx_id").asText(null));
        row.put("language", repo.path("language").asText(null));
        row.put("health", health);
        return row;
    }

    private static Number reportedCount(JsonNode repository, String field) {
        JsonNode value = repository.path(field);
        return value.isIntegralNumber() ? value.numberValue() : null;
    }

    public record CompareRequest(List<String> repositories) {}
}
