package com.ossradar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ossradar.health.HealthScoreService;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class HealthScoreServiceTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final HealthScoreService service = new HealthScoreService();

    @Test
    void scoresFixtureRepositoryWithEvidence() {
        ObjectNode repo = mapper.createObjectNode();
        repo.put("full_name", "acme/demo");
        repo.put("html_url", "https://github.com/acme/demo");
        repo.put("pushed_at", Instant.now().minus(3, ChronoUnit.DAYS).toString());
        repo.put("open_issues_count", 4);
        repo.put("stargazers_count", 120);
        repo.put("forks_count", 10);
        repo.put("has_issues", true);
        repo.put("has_wiki", true);
        repo.put("has_pages", false);
        repo.put("description", "Demo");
        repo.putObject("license").put("spdx_id", "Apache-2.0");

        ObjectNode release = mapper.createObjectNode();
        release.put("published_at", Instant.now().minus(10, ChronoUnit.DAYS).toString());
        ArrayNode contrib = mapper.createArrayNode();
        contrib.addObject().put("login", "a");
        contrib.addObject().put("login", "b");

        Map<String, Object> score = service.score(repo, List.of(release), List.of(contrib.get(0), contrib.get(1)));
        assertEquals(HealthScoreService.MODEL_VERSION, score.get("modelVersion"));
        assertTrue(((Number) score.get("overallScore")).doubleValue() > 50);
        assertTrue(score.containsKey("evidence"));
        assertTrue(score.containsKey("dimensions"));
        assertEquals(false, ((Map<?, ?>) score.get("evidence")).get("archived"));
        assertTrue(!((List<?>) score.get("riskFlags")).contains("missing_license"));
    }

    @Test
    void archivedRepositoryCapsMaintenance() {
        ObjectNode repo = mapper.createObjectNode();
        repo.put("full_name", "acme/old");
        repo.put("html_url", "https://github.com/acme/old");
        repo.put("pushed_at", Instant.now().minus(1, ChronoUnit.DAYS).toString());
        repo.put("archived", true);
        repo.put("open_issues_count", 0);
        repo.put("stargazers_count", 10);
        repo.put("forks_count", 1);
        repo.put("description", "Old");

        Map<String, Object> score = service.score(repo, List.of(), List.of());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> dimensions = (List<Map<String, Object>>) score.get("dimensions");
        assertEquals(15.0, ((Number) dimensions.get(0).get("score")).doubleValue());
        assertEquals(true, ((Map<?, ?>) score.get("evidence")).get("archived"));
        assertTrue(((List<?>) score.get("riskFlags")).contains("archived"));
        assertTrue(((List<?>) score.get("riskFlags")).contains("missing_license"));
        assertFalse(((List<?>) score.get("riskFlags")).contains("stale_commit"));
    }

    @Test
    void flagsPushOlderThan365Days() {
        ObjectNode repo = mapper.createObjectNode();
        repo.put("full_name", "acme/stale");
        repo.put("html_url", "https://github.com/acme/stale");
        repo.put("pushed_at", Instant.now().minus(366, ChronoUnit.DAYS).toString());
        repo.put("open_issues_count", 0);
        repo.put("stargazers_count", 1);
        repo.put("forks_count", 0);
        repo.put("description", "Quiet");
        repo.putObject("license").put("spdx_id", "MIT");

        Map<String, Object> stale = service.score(repo, List.of(), List.of());
        assertTrue(((List<?>) stale.get("riskFlags")).contains("stale_commit"));
        assertFalse(((List<?>) stale.get("riskFlags")).contains("missing_readme"));
        assertEquals(366L, ((Number) ((Map<?, ?>) stale.get("evidence")).get("daysSincePush")).longValue());

        repo.put("pushed_at", Instant.now().minus(365, ChronoUnit.DAYS).toString());
        Map<String, Object> boundary = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) boundary.get("riskFlags")).contains("stale_commit"));
    }

    @Test
    void communityProfileDetectsReadmeAndSecurityPolicy() {
        ObjectNode repo = mapper.createObjectNode();
        repo.put("full_name", "acme/docs");
        repo.put("html_url", "https://github.com/acme/docs");
        repo.put("pushed_at", Instant.now().minus(2, ChronoUnit.DAYS).toString());
        repo.put("open_issues_count", 0);
        repo.put("stargazers_count", 3);
        repo.put("forks_count", 1);
        repo.put("description", "Docs");
        repo.putObject("license").put("spdx_id", "Apache-2.0");

        ObjectNode missingFiles = mapper.createObjectNode();
        ObjectNode files = missingFiles.putObject("files");
        files.putNull("readme");
        files.putNull("security");
        Map<String, Object> absent = service.score(repo, List.of(), List.of(), missingFiles);
        assertTrue(((List<?>) absent.get("riskFlags")).contains("missing_readme"));
        assertTrue(((List<?>) absent.get("riskFlags")).contains("missing_security_policy"));
        assertEquals(false, ((Map<?, ?>) absent.get("evidence")).get("readmePresent"));
        assertEquals(false, ((Map<?, ?>) absent.get("evidence")).get("securityPolicyPresent"));

        ObjectNode present = mapper.createObjectNode();
        ObjectNode presentFiles = present.putObject("files");
        presentFiles.putObject("readme").put("html_url", "https://github.com/acme/docs/blob/main/README.md");
        presentFiles.putObject("security").put("html_url", "https://github.com/acme/docs/blob/main/SECURITY.md");
        Map<String, Object> found = service.score(repo, List.of(), List.of(), present);
        assertFalse(((List<?>) found.get("riskFlags")).contains("missing_readme"));
        assertFalse(((List<?>) found.get("riskFlags")).contains("missing_security_policy"));
        assertEquals(true, ((Map<?, ?>) found.get("evidence")).get("securityPolicyPresent"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> dimensions = (List<Map<String, Object>>) found.get("dimensions");
        double withFiles = ((Number) dimensions.get(3).get("score")).doubleValue();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> absentDimensions = (List<Map<String, Object>>) absent.get("dimensions");
        double withoutFiles = ((Number) absentDimensions.get(3).get("score")).doubleValue();
        assertEquals(15.0, withFiles - withoutFiles);
    }
}
