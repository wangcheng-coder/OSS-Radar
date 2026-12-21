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
    void nullReleaseSampleIsReportedAsMissing() {
        var report = service.score(baseRepo(), null, List.of());
        assertEquals(0, ((Map<?, ?>) report.get("evidence")).get("releaseCountSample"));
        assertTrue(((List<?>) report.get("missingData")).contains("releases"));
        assertTrue(((List<?>) report.get("riskFlags")).contains("no_recent_release"));
    }

    @Test
    void releaseRecencyIsIndependentOfSampleOrder() {
        var outdated = mapper.createObjectNode().put("published_at", Instant.now().minus(500, ChronoUnit.DAYS).toString());
        var current = mapper.createObjectNode().put("created_at", Instant.now().minus(2, ChronoUnit.DAYS).toString());
        var undated = mapper.createObjectNode().put("published_at", "invalid");
        var repo = baseRepo();
        var first = service.score(repo, List.of(undated, outdated, current), List.of());
        var second = service.score(repo, List.of(current, outdated, undated), List.of());
        assertEquals(2L, ((Map<?, ?>) first.get("evidence")).get("daysSinceRelease"));
        assertFalse(((List<?>) first.get("missingData")).contains("release_date"));
        assertFalse(((List<?>) first.get("riskFlags")).contains("no_recent_release"));
        assertEquals(second.get("dimensions"), first.get("dimensions"));
        assertEquals(second.get("overallScore"), first.get("overallScore"));
    }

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
        assertFalse(((List<?>) score.get("riskFlags")).contains("license_spdx_unknown"));
        assertEquals("Apache-2.0", ((Map<?, ?>) score.get("evidence")).get("licenseSpdx"));
    }

    @Test
    void splitsUnmappedSpdxFromAMissingLicense() {
        ObjectNode missing = baseRepo();
        missing.remove("license");
        Map<String, Object> noLicense = service.score(missing, List.of(), List.of());
        assertTrue(((List<?>) noLicense.get("riskFlags")).contains("missing_license"));
        assertFalse(((List<?>) noLicense.get("riskFlags")).contains("license_spdx_unknown"));
        assertEquals(null, ((Map<?, ?>) noLicense.get("evidence")).get("licenseSpdx"));

        ObjectNode blank = baseRepo();
        blank.putObject("license").put("spdx_id", "  ");
        Map<String, Object> blankId = service.score(blank, List.of(), List.of());
        assertTrue(((List<?>) blankId.get("riskFlags")).contains("missing_license"));
        assertFalse(((List<?>) blankId.get("riskFlags")).contains("license_spdx_unknown"));

        ObjectNode unknown = baseRepo();
        unknown.putObject("license").put("spdx_id", "NOASSERTION");
        Map<String, Object> unmapped = service.score(unknown, List.of(), List.of());
        assertTrue(((List<?>) unmapped.get("riskFlags")).contains("license_spdx_unknown"));
        assertFalse(((List<?>) unmapped.get("riskFlags")).contains("missing_license"));
        assertEquals("NOASSERTION", ((Map<?, ?>) unmapped.get("evidence")).get("licenseSpdx"));
        assertFalse(((List<?>) unmapped.get("missingData")).contains("license"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> unmappedDimensions = (List<Map<String, Object>>) unmapped.get("dimensions");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> missingDimensions = (List<Map<String, Object>>) noLicense.get("dimensions");
        Map<String, Object> mit = service.score(baseRepo(), List.of(), List.of());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> mitDimensions = (List<Map<String, Object>>) mit.get("dimensions");
        double unmappedDocs = ((Number) unmappedDimensions.get(3).get("score")).doubleValue();
        double missingDocs = ((Number) missingDimensions.get(3).get("score")).doubleValue();
        double mitDocs = ((Number) mitDimensions.get(3).get("score")).doubleValue();
        assertEquals(missingDocs, unmappedDocs);
        assertEquals(10.0, mitDocs - unmappedDocs);
        assertTrue(((List<?>) ((Map<?, ?>) unmappedDimensions.get(3)).get("inputs")).contains("license_spdx_unknown"));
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
        assertFalse(((List<?>) score.get("missingData")).contains("archived"));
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

    @Test
    void flagsOneHundredOpenIssuesAndASingleContributor() {
        ObjectNode repo = baseRepo();
        repo.put("open_issues_count", HealthScoreService.OPEN_ISSUES_RISK_THRESHOLD - 1);
        ObjectNode person = mapper.createObjectNode().put("login", "solo");
        Map<String, Object> below = service.score(repo, List.of(), List.of(person));
        assertFalse(((List<?>) below.get("riskFlags")).contains("open_issues_risk"));
        assertTrue(((List<?>) below.get("riskFlags")).contains("bus_factor"));
        assertEquals(1, ((Number) ((Map<?, ?>) below.get("evidence")).get("contributorCountSample")).intValue());

        repo.put("open_issues_count", HealthScoreService.OPEN_ISSUES_RISK_THRESHOLD);
        Map<String, Object> atThreshold = service.score(repo, List.of(), List.of(person, person));
        assertTrue(((List<?>) atThreshold.get("riskFlags")).contains("open_issues_risk"));
        assertFalse(((List<?>) atThreshold.get("riskFlags")).contains("bus_factor"));

        Map<String, Object> emptySample = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) emptySample.get("riskFlags")).contains("bus_factor"));
        Map<String, Object> unknownSample = service.score(repo, List.of(), null);
        assertFalse(((List<?>) unknownSample.get("riskFlags")).contains("bus_factor"));
    }

    @Test
    void flagsInactiveForkAndMissingWorkflowYaml() {
        ObjectNode repo = baseRepo();
        repo.put("fork", true);
        repo.put("pushed_at", Instant.now().minus(HealthScoreService.INACTIVE_FORK_AFTER_DAYS, ChronoUnit.DAYS).toString());
        Map<String, Object> boundary = service.score(repo, List.of(), List.of(), null, true);
        assertFalse(((List<?>) boundary.get("riskFlags")).contains("inactive_fork"));
        assertFalse(((List<?>) boundary.get("riskFlags")).contains("missing_ci"));
        assertEquals(true, ((Map<?, ?>) boundary.get("evidence")).get("ciWorkflowPresent"));
        assertEquals(true, ((Map<?, ?>) boundary.get("evidence")).get("fork"));

        repo.put("pushed_at", Instant.now().minus(HealthScoreService.INACTIVE_FORK_AFTER_DAYS + 1, ChronoUnit.DAYS).toString());
        Map<String, Object> idle = service.score(repo, List.of(), List.of(), null, false);
        assertTrue(((List<?>) idle.get("riskFlags")).contains("inactive_fork"));
        assertFalse(((List<?>) idle.get("riskFlags")).contains("stale_commit"));
        assertTrue(((List<?>) idle.get("riskFlags")).contains("missing_ci"));
        assertTrue(((List<?>) idle.get("missingData")).contains("workflows"));
        assertEquals(false, ((Map<?, ?>) idle.get("evidence")).get("ciWorkflowPresent"));

        repo.put("fork", false);
        repo.put("pushed_at", Instant.now().minus(400, ChronoUnit.DAYS).toString());
        Map<String, Object> notAFork = service.score(repo, List.of(), List.of());
        assertTrue(((List<?>) notAFork.get("riskFlags")).contains("stale_commit"));
        assertFalse(((List<?>) notAFork.get("riskFlags")).contains("inactive_fork"));
        assertFalse(((List<?>) notAFork.get("riskFlags")).contains("missing_ci"));
        assertFalse(((Map<?, ?>) notAFork.get("evidence")).containsKey("ciWorkflowPresent"));
    }

    @Test
    void flagsAnEmptyTopicsArrayOnlyWhenTheFieldIsPresent() {
        ObjectNode repo = baseRepo();
        Map<String, Object> absent = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) absent.get("riskFlags")).contains("empty_topics"));
        assertFalse(((Map<?, ?>) absent.get("evidence")).containsKey("topicCount"));

        repo.putArray("topics");
        Map<String, Object> empty = service.score(repo, List.of(), List.of());
        assertTrue(((List<?>) empty.get("riskFlags")).contains("empty_topics"));
        assertEquals(0, ((Number) ((Map<?, ?>) empty.get("evidence")).get("topicCount")).intValue());

        repo.putArray("topics").add("  ");
        Map<String, Object> blankName = service.score(repo, List.of(), List.of());
        assertTrue(((List<?>) blankName.get("riskFlags")).contains("empty_topics"));
        assertEquals(0, ((Number) ((Map<?, ?>) blankName.get("evidence")).get("topicCount")).intValue());

        repo.putArray("topics").add("java").add(" ");
        Map<String, Object> named = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) named.get("riskFlags")).contains("empty_topics"));
        assertEquals(1, ((Number) ((Map<?, ?>) named.get("evidence")).get("topicCount")).intValue());
    }

    @Test
    void flagsAReleaseSampleThatIsMissingOrOlderThan365Days() {
        ObjectNode repo = baseRepo();
        ObjectNode recent = mapper.createObjectNode();
        recent.put("published_at", Instant.now().minus(10, ChronoUnit.DAYS).toString());
        Map<String, Object> fresh = service.score(repo, List.of(recent), List.of());
        assertFalse(((List<?>) fresh.get("riskFlags")).contains("no_recent_release"));
        assertEquals(10L, ((Number) ((Map<?, ?>) fresh.get("evidence")).get("daysSinceRelease")).longValue());

        ObjectNode boundaryRelease = mapper.createObjectNode();
        boundaryRelease.put("published_at", Instant.now().minus(HealthScoreService.STALE_RELEASE_AFTER_DAYS, ChronoUnit.DAYS).toString());
        Map<String, Object> boundary = service.score(repo, List.of(boundaryRelease), List.of());
        assertFalse(((List<?>) boundary.get("riskFlags")).contains("no_recent_release"));

        ObjectNode old = mapper.createObjectNode();
        old.put("created_at", Instant.now().minus(HealthScoreService.STALE_RELEASE_AFTER_DAYS + 1, ChronoUnit.DAYS).toString());
        Map<String, Object> stale = service.score(repo, List.of(old), List.of());
        assertTrue(((List<?>) stale.get("riskFlags")).contains("no_recent_release"));
        assertEquals(366L, ((Number) ((Map<?, ?>) stale.get("evidence")).get("daysSinceRelease")).longValue());

        Map<String, Object> empty = service.score(repo, List.of(), List.of());
        assertTrue(((List<?>) empty.get("riskFlags")).contains("no_recent_release"));
        assertFalse(((Map<?, ?>) empty.get("evidence")).containsKey("daysSinceRelease"));
        assertTrue(((List<?>) empty.get("missingData")).contains("releases"));

        ObjectNode undated = mapper.createObjectNode();
        undated.put("name", "draft");
        Map<String, Object> noDate = service.score(repo, List.of(undated), List.of());
        assertTrue(((List<?>) noDate.get("riskFlags")).contains("no_recent_release"));
        assertFalse(((Map<?, ?>) noDate.get("evidence")).containsKey("daysSinceRelease"));
    }

    @Test
    void flagsCopyleftSpdxIdsWithoutTreatingPermissiveOrUnknownAsCopyleft() {
        ObjectNode repo = baseRepo();
        Map<String, Object> mit = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) mit.get("riskFlags")).contains("license_copyleft"));

        repo.putObject("license").put("spdx_id", "Apache-2.0");
        assertFalse(((List<?>) service.score(repo, List.of(), List.of()).get("riskFlags")).contains("license_copyleft"));

        repo.putObject("license").put("spdx_id", "GPL-3.0-only");
        Map<String, Object> gpl = service.score(repo, List.of(), List.of());
        assertTrue(((List<?>) gpl.get("riskFlags")).contains("license_copyleft"));
        assertFalse(((List<?>) gpl.get("riskFlags")).contains("missing_license"));
        assertFalse(((List<?>) gpl.get("riskFlags")).contains("license_spdx_unknown"));

        repo.putObject("license").put("spdx_id", "lgpl-2.1-or-later");
        assertTrue(((List<?>) service.score(repo, List.of(), List.of()).get("riskFlags")).contains("license_copyleft"));
        repo.putObject("license").put("spdx_id", "AGPL-3.0-only");
        assertTrue(((List<?>) service.score(repo, List.of(), List.of()).get("riskFlags")).contains("license_copyleft"));
        repo.putObject("license").put("spdx_id", "MPL-2.0");
        assertTrue(((List<?>) service.score(repo, List.of(), List.of()).get("riskFlags")).contains("license_copyleft"));

        repo.putObject("license").put("spdx_id", "NOASSERTION");
        Map<String, Object> unknown = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) unknown.get("riskFlags")).contains("license_copyleft"));
        assertTrue(((List<?>) unknown.get("riskFlags")).contains("license_spdx_unknown"));

        repo.remove("license");
        Map<String, Object> missing = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) missing.get("riskFlags")).contains("license_copyleft"));
        assertTrue(((List<?>) missing.get("riskFlags")).contains("missing_license"));
    }

    @Test
    void flagsAnEmptyContributorSampleWithoutInventingOneForAMissingList() {
        ObjectNode repo = baseRepo();
        Map<String, Object> empty = service.score(repo, List.of(), List.of());
        assertTrue(((List<?>) empty.get("riskFlags")).contains("no_contributors"));
        assertFalse(((List<?>) empty.get("riskFlags")).contains("bus_factor"));
        assertEquals(0, ((Number) ((Map<?, ?>) empty.get("evidence")).get("contributorCountSample")).intValue());

        Map<String, Object> unknown = service.score(repo, List.of(), null);
        assertFalse(((List<?>) unknown.get("riskFlags")).contains("no_contributors"));
        assertFalse(((List<?>) unknown.get("riskFlags")).contains("bus_factor"));

        ObjectNode person = mapper.createObjectNode().put("login", "solo");
        Map<String, Object> one = service.score(repo, List.of(), List.of(person));
        assertFalse(((List<?>) one.get("riskFlags")).contains("no_contributors"));
        assertTrue(((List<?>) one.get("riskFlags")).contains("bus_factor"));

        Map<String, Object> two = service.score(repo, List.of(), List.of(person, person));
        assertFalse(((List<?>) two.get("riskFlags")).contains("no_contributors"));
        assertFalse(((List<?>) two.get("riskFlags")).contains("bus_factor"));
    }

    @Test
    void flagsADefaultBranchOtherThanMainOrMasterWithoutChangingTheScore() {
        ObjectNode repo = baseRepo();
        Map<String, Object> missing = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) missing.get("riskFlags")).contains("default_branch_uncommon"));
        assertFalse(((Map<?, ?>) missing.get("evidence")).containsKey("defaultBranch"));
        double overall = ((Number) missing.get("overallScore")).doubleValue();
        double docs = dimensionScore(missing, "documentation_ci");

        repo.put("default_branch", "main");
        Map<String, Object> mainBranch = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) mainBranch.get("riskFlags")).contains("default_branch_uncommon"));
        assertEquals("main", ((Map<?, ?>) mainBranch.get("evidence")).get("defaultBranch"));

        repo.put("default_branch", "master");
        Map<String, Object> master = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) master.get("riskFlags")).contains("default_branch_uncommon"));
        assertEquals("master", ((Map<?, ?>) master.get("evidence")).get("defaultBranch"));

        repo.put("default_branch", "develop");
        Map<String, Object> develop = service.score(repo, List.of(), List.of());
        assertTrue(((List<?>) develop.get("riskFlags")).contains("default_branch_uncommon"));
        assertEquals("develop", ((Map<?, ?>) develop.get("evidence")).get("defaultBranch"));
        assertEquals(overall, ((Number) develop.get("overallScore")).doubleValue());
        assertEquals(docs, dimensionScore(develop, "documentation_ci"));

        repo.put("default_branch", "Main");
        assertTrue(((List<?>) service.score(repo, List.of(), List.of()).get("riskFlags")).contains("default_branch_uncommon"));

        repo.put("default_branch", " ");
        Map<String, Object> blank = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) blank.get("riskFlags")).contains("default_branch_uncommon"));
        assertFalse(((Map<?, ?>) blank.get("evidence")).containsKey("defaultBranch"));

        repo.putNull("default_branch");
        Map<String, Object> absent = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) absent.get("riskFlags")).contains("default_branch_uncommon"));
        assertFalse(((Map<?, ?>) absent.get("evidence")).containsKey("defaultBranch"));
    }

    @Test
    void flagsMissingCodeownersOnlyWhenThePayloadFieldIsPresent() {
        ObjectNode repo = baseRepo();
        Map<String, Object> noProfile = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) noProfile.get("riskFlags")).contains("missing_codeowners"));
        double overall = ((Number) noProfile.get("overallScore")).doubleValue();

        ObjectNode omitted = mapper.createObjectNode();
        omitted.putObject("files").putNull("readme");
        Map<String, Object> withoutField = service.score(repo, List.of(), List.of(), omitted);
        assertFalse(((List<?>) withoutField.get("riskFlags")).contains("missing_codeowners"));
        assertFalse(((Map<?, ?>) withoutField.get("evidence")).containsKey("codeownersPresent"));

        ObjectNode missing = mapper.createObjectNode();
        ObjectNode missingFiles = missing.putObject("files");
        missingFiles.putNull("readme");
        missingFiles.putNull("codeowners");
        Map<String, Object> flagged = service.score(repo, List.of(), List.of(), missing);
        assertTrue(((List<?>) flagged.get("riskFlags")).contains("missing_codeowners"));
        assertEquals(false, ((Map<?, ?>) flagged.get("evidence")).get("codeownersPresent"));
        assertEquals(((Number) withoutField.get("overallScore")).doubleValue(), ((Number) flagged.get("overallScore")).doubleValue());

        ObjectNode present = mapper.createObjectNode();
        ObjectNode presentFiles = present.putObject("files");
        presentFiles.putNull("readme");
        presentFiles.putObject("codeowners").put("html_url", "https://github.com/acme/risk/blob/main/CODEOWNERS");
        Map<String, Object> found = service.score(repo, List.of(), List.of(), present);
        assertFalse(((List<?>) found.get("riskFlags")).contains("missing_codeowners"));
        assertEquals(true, ((Map<?, ?>) found.get("evidence")).get("codeownersPresent"));
        assertEquals(((Number) flagged.get("overallScore")).doubleValue(), ((Number) found.get("overallScore")).doubleValue());
        assertEquals(overall, ((Number) noProfile.get("overallScore")).doubleValue());
    }

    @Test
    void flagsAMissingLicenseFileOnlyWhenThePayloadFieldIsPresent() {
        ObjectNode repo = baseRepo();
        Map<String, Object> noProfile = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) noProfile.get("riskFlags")).contains("license_file_missing"));
        double overall = ((Number) noProfile.get("overallScore")).doubleValue();

        ObjectNode omitted = mapper.createObjectNode();
        omitted.putObject("files").putNull("readme");
        Map<String, Object> withoutField = service.score(repo, List.of(), List.of(), omitted);
        assertFalse(((List<?>) withoutField.get("riskFlags")).contains("license_file_missing"));
        assertFalse(((Map<?, ?>) withoutField.get("evidence")).containsKey("licenseFilePresent"));

        ObjectNode missing = mapper.createObjectNode();
        ObjectNode missingFiles = missing.putObject("files");
        missingFiles.putNull("readme");
        missingFiles.putNull("license");
        Map<String, Object> flagged = service.score(repo, List.of(), List.of(), missing);
        assertTrue(((List<?>) flagged.get("riskFlags")).contains("license_file_missing"));
        assertEquals(false, ((Map<?, ?>) flagged.get("evidence")).get("licenseFilePresent"));
        assertEquals(((Number) withoutField.get("overallScore")).doubleValue(), ((Number) flagged.get("overallScore")).doubleValue());

        ObjectNode present = mapper.createObjectNode();
        ObjectNode presentFiles = present.putObject("files");
        presentFiles.putNull("readme");
        presentFiles.putObject("license").put("html_url", "https://github.com/acme/risk/blob/main/LICENSE");
        Map<String, Object> found = service.score(repo, List.of(), List.of(), present);
        assertFalse(((List<?>) found.get("riskFlags")).contains("license_file_missing"));
        assertEquals(true, ((Map<?, ?>) found.get("evidence")).get("licenseFilePresent"));
        assertEquals(((Number) flagged.get("overallScore")).doubleValue(), ((Number) found.get("overallScore")).doubleValue());
        assertEquals(overall, ((Number) noProfile.get("overallScore")).doubleValue());
    }

    @Test
    void partialCommunityFileDataDoesNotClaimAnUnobservedFileIsMissing() {
        ObjectNode profile = mapper.createObjectNode();
        profile.putObject("files").putNull("readme");
        var report = service.score(baseRepo(), List.of(), List.of(), profile);
        var evidence = (Map<?, ?>) report.get("evidence");
        assertEquals(false, evidence.get("readmePresent"));
        assertFalse(evidence.containsKey("securityPolicyPresent"));
        assertTrue(((List<?>) report.get("riskFlags")).contains("missing_readme"));
        assertFalse(((List<?>) report.get("riskFlags")).contains("missing_security_policy"));
        assertFalse(report.get("dimensions").toString().contains("security_policy_absent"));
    }

    @Test
    void flagsAFewOpenPullsOnlyWhenEveryDatedItemIsOlderThan90Days() {
        ObjectNode repo = baseRepo();
        Map<String, Object> missing = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) missing.get("riskFlags")).contains("few_open_prs_stale"));
        assertFalse(((Map<?, ?>) missing.get("evidence")).containsKey("openPullCount"));
        double overall = ((Number) missing.get("overallScore")).doubleValue();

        repo.putArray("pulls");
        Map<String, Object> empty = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) empty.get("riskFlags")).contains("few_open_prs_stale"));
        assertEquals(0, ((Number) ((Map<?, ?>) empty.get("evidence")).get("openPullCount")).intValue());

        ObjectNode stale = pull("updated_at", Instant.now().minus(91, ChronoUnit.DAYS));
        ObjectNode exact = pull("updated_at", Instant.now().minus(90, ChronoUnit.DAYS));
        ObjectNode fresh = pull("created_at", Instant.now().minus(1, ChronoUnit.DAYS));
        repo.putArray("pulls").add(stale);
        Map<String, Object> one = service.score(repo, List.of(), List.of());
        assertTrue(((List<?>) one.get("riskFlags")).contains("few_open_prs_stale"));
        assertEquals(1, ((Number) ((Map<?, ?>) one.get("evidence")).get("openPullCount")).intValue());
        assertEquals(overall, ((Number) one.get("overallScore")).doubleValue());

        repo.putArray("pulls").add(exact);
        assertFalse(((List<?>) service.score(repo, List.of(), List.of()).get("riskFlags")).contains("few_open_prs_stale"));

        repo.putArray("pulls").add(stale).add(fresh);
        assertFalse(((List<?>) service.score(repo, List.of(), List.of()).get("riskFlags")).contains("few_open_prs_stale"));

        repo.putArray("pulls").add(pull("title", "undated"));
        assertFalse(((List<?>) service.score(repo, List.of(), List.of()).get("riskFlags")).contains("few_open_prs_stale"));

        var many = repo.putArray("pulls");
        for (int i = 0; i < 4; i++) {
            many.add(stale);
        }
        Map<String, Object> four = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) four.get("riskFlags")).contains("few_open_prs_stale"));
        assertEquals(4, ((Number) ((Map<?, ?>) four.get("evidence")).get("openPullCount")).intValue());
    }

    @Test
    void flagsABlankDescriptionWithoutChangingTheScoreASecondTime() {
        ObjectNode repo = baseRepo();
        Map<String, Object> present = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) present.get("riskFlags")).contains("description_empty"));
        assertEquals(true, ((Map<?, ?>) present.get("evidence")).get("descriptionPresent"));
        double docs = dimensionScore(present, "documentation_ci");

        repo.put("description", "  ");
        Map<String, Object> blank = service.score(repo, List.of(), List.of());
        assertTrue(((List<?>) blank.get("riskFlags")).contains("description_empty"));
        assertEquals(false, ((Map<?, ?>) blank.get("evidence")).get("descriptionPresent"));

        repo.putNull("description");
        Map<String, Object> nil = service.score(repo, List.of(), List.of());
        assertTrue(((List<?>) nil.get("riskFlags")).contains("description_empty"));
        assertEquals(((Number) blank.get("overallScore")).doubleValue(), ((Number) nil.get("overallScore")).doubleValue());
        assertEquals(dimensionScore(blank, "documentation_ci"), dimensionScore(nil, "documentation_ci"));

        repo.remove("description");
        Map<String, Object> gone = service.score(repo, List.of(), List.of());
        assertTrue(((List<?>) gone.get("riskFlags")).contains("description_empty"));
        assertEquals(dimensionScore(nil, "documentation_ci"), dimensionScore(gone, "documentation_ci"));
        assertTrue(docs > dimensionScore(gone, "documentation_ci"));
    }

    @Test
    void flagsAMissingHomepageWithoutChangingTheScore() {
        ObjectNode repo = baseRepo();
        Map<String, Object> missing = service.score(repo, List.of(), List.of());
        assertTrue(((List<?>) missing.get("riskFlags")).contains("homepage_missing"));
        assertFalse(((Map<?, ?>) missing.get("evidence")).containsKey("homepage"));
        double overall = ((Number) missing.get("overallScore")).doubleValue();

        repo.put("homepage", " ");
        Map<String, Object> blank = service.score(repo, List.of(), List.of());
        assertTrue(((List<?>) blank.get("riskFlags")).contains("homepage_missing"));
        assertEquals(overall, ((Number) blank.get("overallScore")).doubleValue());

        repo.putNull("homepage");
        assertTrue(((List<?>) service.score(repo, List.of(), List.of()).get("riskFlags")).contains("homepage_missing"));

        repo.put("homepage", "https://example.com");
        Map<String, Object> found = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) found.get("riskFlags")).contains("homepage_missing"));
        assertEquals("https://example.com", ((Map<?, ?>) found.get("evidence")).get("homepage"));
        assertEquals(overall, ((Number) found.get("overallScore")).doubleValue());
        assertEquals(dimensionScore(missing, "documentation_ci"), dimensionScore(found, "documentation_ci"));
    }

    @Test
    void flagsAMirrorOrAForkOfAForkFromPayloadFieldsOnly() {
        ObjectNode repo = baseRepo();
        Map<String, Object> plain = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) plain.get("riskFlags")).contains("mirror_or_fork_of_fork"));
        double overall = ((Number) plain.get("overallScore")).doubleValue();
        double docs = dimensionScore(plain, "documentation_ci");

        repo.put("fork", true);
        Map<String, Object> forkOnly = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) forkOnly.get("riskFlags")).contains("mirror_or_fork_of_fork"));

        repo.putObject("parent").put("full_name", "acme/root");
        repo.putObject("source").put("full_name", "acme/root");
        Map<String, Object> normalFork = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) normalFork.get("riskFlags")).contains("mirror_or_fork_of_fork"));
        assertEquals("acme/root", ((Map<?, ?>) normalFork.get("evidence")).get("parentFullName"));
        assertEquals("acme/root", ((Map<?, ?>) normalFork.get("evidence")).get("sourceFullName"));

        repo.putObject("parent").put("full_name", "acme/mid");
        Map<String, Object> nested = service.score(repo, List.of(), List.of());
        assertTrue(((List<?>) nested.get("riskFlags")).contains("mirror_or_fork_of_fork"));
        assertEquals("acme/mid", ((Map<?, ?>) nested.get("evidence")).get("parentFullName"));
        assertEquals(overall, ((Number) nested.get("overallScore")).doubleValue());
        assertEquals(docs, dimensionScore(nested, "documentation_ci"));

        repo.remove("parent");
        repo.remove("source");
        repo.put("fork", false);
        repo.put("mirror_url", " ");
        Map<String, Object> blankMirror = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) blankMirror.get("riskFlags")).contains("mirror_or_fork_of_fork"));
        assertFalse(((Map<?, ?>) blankMirror.get("evidence")).containsKey("mirrorUrl"));

        repo.put("mirror_url", "https://git.example/acme/risk.git");
        Map<String, Object> mirror = service.score(repo, List.of(), List.of());
        assertTrue(((List<?>) mirror.get("riskFlags")).contains("mirror_or_fork_of_fork"));
        assertEquals("https://git.example/acme/risk.git", ((Map<?, ?>) mirror.get("evidence")).get("mirrorUrl"));
        assertEquals(overall, ((Number) mirror.get("overallScore")).doubleValue());
    }

    @Test
    void flagsDisabledIssuesWithoutChangingTheScore() {
        ObjectNode repo = baseRepo();
        Map<String, Object> missing = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) missing.get("riskFlags")).contains("issues_disabled"));
        assertFalse(((Map<?, ?>) missing.get("evidence")).containsKey("issuesEnabled"));
        double overall = ((Number) missing.get("overallScore")).doubleValue();

        repo.put("has_issues", true);
        Map<String, Object> enabled = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) enabled.get("riskFlags")).contains("issues_disabled"));
        assertEquals(true, ((Map<?, ?>) enabled.get("evidence")).get("issuesEnabled"));

        repo.put("has_issues", false);
        Map<String, Object> disabled = service.score(repo, List.of(), List.of());
        assertTrue(((List<?>) disabled.get("riskFlags")).contains("issues_disabled"));
        assertEquals(false, ((Map<?, ?>) disabled.get("evidence")).get("issuesEnabled"));
        assertEquals(overall, ((Number) disabled.get("overallScore")).doubleValue());
        assertEquals(dimensionScore(missing, "documentation_ci"), dimensionScore(disabled, "documentation_ci"));
        assertTrue(dimensionScore(enabled, "documentation_ci") > dimensionScore(disabled, "documentation_ci"));

        repo.put("has_issues", "false");
        Map<String, Object> text = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) text.get("riskFlags")).contains("issues_disabled"));
        assertFalse(((Map<?, ?>) text.get("evidence")).containsKey("issuesEnabled"));

        repo.putNull("has_issues");
        Map<String, Object> nil = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) nil.get("riskFlags")).contains("issues_disabled"));
        assertEquals(overall, ((Number) nil.get("overallScore")).doubleValue());
    }

    @Test
    void flagsAnEnabledWikiWithoutChangingTheScoreAgain() {
        ObjectNode repo = baseRepo();
        Map<String, Object> missing = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) missing.get("riskFlags")).contains("wiki_enabled"));
        assertFalse(((Map<?, ?>) missing.get("evidence")).containsKey("wikiEnabled"));
        double overall = ((Number) missing.get("overallScore")).doubleValue();

        repo.put("has_wiki", false);
        Map<String, Object> disabled = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) disabled.get("riskFlags")).contains("wiki_enabled"));
        assertEquals(false, ((Map<?, ?>) disabled.get("evidence")).get("wikiEnabled"));
        assertEquals(overall, ((Number) disabled.get("overallScore")).doubleValue());
        assertEquals(dimensionScore(missing, "documentation_ci"), dimensionScore(disabled, "documentation_ci"));

        repo.put("has_wiki", true);
        Map<String, Object> enabled = service.score(repo, List.of(), List.of());
        assertTrue(((List<?>) enabled.get("riskFlags")).contains("wiki_enabled"));
        assertEquals(true, ((Map<?, ?>) enabled.get("evidence")).get("wikiEnabled"));
        assertTrue(dimensionScore(enabled, "documentation_ci") > dimensionScore(disabled, "documentation_ci"));

        repo.put("has_wiki", "true");
        Map<String, Object> text = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) text.get("riskFlags")).contains("wiki_enabled"));
        assertFalse(((Map<?, ?>) text.get("evidence")).containsKey("wikiEnabled"));
        assertEquals(((Number) enabled.get("overallScore")).doubleValue(), ((Number) text.get("overallScore")).doubleValue());

        repo.putNull("has_wiki");
        Map<String, Object> nil = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) nil.get("riskFlags")).contains("wiki_enabled"));
        assertEquals(overall, ((Number) nil.get("overallScore")).doubleValue());
    }

    @Test
    void flagsZeroDiscussionsWithoutChangingTheScore() {
        ObjectNode repo = baseRepo();
        Map<String, Object> missing = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) missing.get("riskFlags")).contains("discussions_count_zero"));
        assertFalse(((Map<?, ?>) missing.get("evidence")).containsKey("discussionsCount"));
        double overall = ((Number) missing.get("overallScore")).doubleValue();

        repo.put("discussions_count", 0);
        Map<String, Object> zero = service.score(repo, List.of(), List.of());
        assertTrue(((List<?>) zero.get("riskFlags")).contains("discussions_count_zero"));
        assertEquals(0, ((Number) ((Map<?, ?>) zero.get("evidence")).get("discussionsCount")).intValue());
        assertEquals(overall, ((Number) zero.get("overallScore")).doubleValue());

        repo.put("discussions_count", 4);
        Map<String, Object> some = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) some.get("riskFlags")).contains("discussions_count_zero"));
        assertEquals(4, ((Number) ((Map<?, ?>) some.get("evidence")).get("discussionsCount")).intValue());
        assertEquals(overall, ((Number) some.get("overallScore")).doubleValue());

        repo.put("discussions_count", 0.0);
        Map<String, Object> fraction = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) fraction.get("riskFlags")).contains("discussions_count_zero"));
        assertFalse(((Map<?, ?>) fraction.get("evidence")).containsKey("discussionsCount"));
        assertEquals(overall, ((Number) fraction.get("overallScore")).doubleValue());

        repo.putNull("discussions_count");
        assertFalse(((List<?>) service.score(repo, List.of(), List.of()).get("riskFlags")).contains("discussions_count_zero"));
    }

    @Test
    void flagsAMissingLanguageWithoutChangingTheScore() {
        ObjectNode repo = baseRepo();
        Map<String, Object> missing = service.score(repo, List.of(), List.of());
        assertTrue(((List<?>) missing.get("riskFlags")).contains("language_missing"));
        assertFalse(((Map<?, ?>) missing.get("evidence")).containsKey("language"));
        double overall = ((Number) missing.get("overallScore")).doubleValue();

        repo.put("language", " ");
        Map<String, Object> blank = service.score(repo, List.of(), List.of());
        assertTrue(((List<?>) blank.get("riskFlags")).contains("language_missing"));
        assertEquals(overall, ((Number) blank.get("overallScore")).doubleValue());

        repo.putNull("language");
        assertTrue(((List<?>) service.score(repo, List.of(), List.of()).get("riskFlags")).contains("language_missing"));

        repo.put("language", "Java");
        Map<String, Object> named = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) named.get("riskFlags")).contains("language_missing"));
        assertEquals("Java", ((Map<?, ?>) named.get("evidence")).get("language"));
        assertEquals(overall, ((Number) named.get("overallScore")).doubleValue());
        assertEquals(dimensionScore(missing, "documentation_ci"), dimensionScore(named, "documentation_ci"));
    }

    @Test
    void flagsDisabledForkingWithoutChangingTheScore() {
        ObjectNode repo = baseRepo();
        Map<String, Object> missing = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) missing.get("riskFlags")).contains("forking_disabled"));
        assertFalse(((Map<?, ?>) missing.get("evidence")).containsKey("forkingAllowed"));
        double overall = ((Number) missing.get("overallScore")).doubleValue();

        repo.put("allow_forking", false);
        Map<String, Object> disabled = service.score(repo, List.of(), List.of());
        assertTrue(((List<?>) disabled.get("riskFlags")).contains("forking_disabled"));
        assertEquals(false, ((Map<?, ?>) disabled.get("evidence")).get("forkingAllowed"));
        assertEquals(overall, ((Number) disabled.get("overallScore")).doubleValue());
        assertEquals(dimensionScore(missing, "documentation_ci"), dimensionScore(disabled, "documentation_ci"));

        repo.put("allow_forking", true);
        Map<String, Object> enabled = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) enabled.get("riskFlags")).contains("forking_disabled"));
        assertEquals(true, ((Map<?, ?>) enabled.get("evidence")).get("forkingAllowed"));
        assertEquals(overall, ((Number) enabled.get("overallScore")).doubleValue());

        repo.put("allow_forking", "false");
        Map<String, Object> text = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) text.get("riskFlags")).contains("forking_disabled"));
        assertFalse(((Map<?, ?>) text.get("evidence")).containsKey("forkingAllowed"));
        assertEquals(overall, ((Number) text.get("overallScore")).doubleValue());

        repo.putNull("allow_forking");
        Map<String, Object> nil = service.score(repo, List.of(), List.of());
        assertFalse(((List<?>) nil.get("riskFlags")).contains("forking_disabled"));
        assertEquals(overall, ((Number) nil.get("overallScore")).doubleValue());
    }

    private ObjectNode pull(String field, Object value) {
        ObjectNode node = mapper.createObjectNode();
        if (value instanceof Instant instant) {
            node.put(field, instant.toString());
        } else {
            node.put(field, String.valueOf(value));
        }
        return node;
    }

    private static double dimensionScore(Map<String, Object> report, String id) {
        for (Object item : (List<?>) report.get("dimensions")) {
            Map<?, ?> row = (Map<?, ?>) item;
            if (id.equals(row.get("id"))) {
                return ((Number) row.get("score")).doubleValue();
            }
        }
        throw new AssertionError(id);
    }

    @Test
    void missingOrMalformedTimestampsDoNotInvalidateTheReport() {
        ObjectNode repo = baseRepo();
        repo.put("pushed_at", "unknown");
        ObjectNode release = mapper.createObjectNode().put("published_at", "not-a-date");
        var report = service.score(repo, List.of(release), List.of());
        assertEquals(40.0, dimensionScore(report, "maintenance"));
        var missing = (List<?>) report.get("missingData");
        assertTrue(missing.contains("pushed_at"));
        assertTrue(missing.contains("release_date"));
        var evidence = (Map<?, ?>) report.get("evidence");
        assertFalse(evidence.containsKey("daysSincePush"));
        assertFalse(evidence.containsKey("daysSinceRelease"));
        assertTrue(((List<?>) report.get("riskFlags")).contains("no_recent_release"));
    }

    @Test
    void unusablePublishedDateFallsBackToTheReleaseCreationDate() {
        ObjectNode repo = baseRepo();
        ObjectNode release = mapper.createObjectNode().put("published_at", " ")
                .put("created_at", Instant.now().minus(8, ChronoUnit.DAYS).toString());
        var report = service.score(repo, List.of(release), List.of());
        assertEquals(8L, ((Map<?, ?>) report.get("evidence")).get("daysSinceRelease"));
        assertFalse(((List<?>) report.get("riskFlags")).contains("no_recent_release"));
        assertFalse(((List<?>) report.get("missingData")).contains("release_date"));
    }

    private ObjectNode baseRepo() {
        ObjectNode repo = mapper.createObjectNode();
        repo.put("full_name", "acme/risk");
        repo.put("html_url", "https://github.com/acme/risk");
        repo.put("pushed_at", Instant.now().minus(2, ChronoUnit.DAYS).toString());
        repo.put("open_issues_count", 0);
        repo.put("stargazers_count", 1);
        repo.put("forks_count", 0);
        repo.put("description", "Risk");
        repo.putObject("license").put("spdx_id", "MIT");
        return repo;
    }
}
