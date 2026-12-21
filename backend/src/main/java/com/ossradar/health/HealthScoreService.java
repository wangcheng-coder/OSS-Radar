package com.ossradar.health;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class HealthScoreService {
    public static final String MODEL_VERSION = "health-v1";
    /** GitHub's open_issues_count includes open pull requests. */
    public static final int OPEN_ISSUES_RISK_THRESHOLD = 100;
    /** A fork with no push, or a push older than this many days, is inactive. */
    public static final long INACTIVE_FORK_AFTER_DAYS = 180;
    /** A missing release sample, or a latest release older than this many days, is not recent. */
    public static final long STALE_RELEASE_AFTER_DAYS = 365;
    /** One to this many open pull requests can be called few. */
    public static final int FEW_OPEN_PRS = 3;
    /** An open pull request older than this many days is stale. Exactly this age is not. */
    public static final long STALE_PR_AFTER_DAYS = 90;
    private static final Set<String> COPYLEFT_IDS = Set.of(
            "MPL-1.0", "MPL-1.1", "MPL-2.0",
            "EUPL-1.1", "EUPL-1.2",
            "OSL-1.0", "OSL-2.0", "OSL-2.1", "OSL-3.0",
            "CDDL-1.0", "CDDL-1.1",
            "EPL-1.0", "EPL-2.0",
            "CPL-1.0");

    public Map<String, Object> score(JsonNode repo, List<JsonNode> releases, List<JsonNode> contributors) {
        return score(repo, releases, contributors, null);
    }

    public Map<String, Object> score(
            JsonNode repo, List<JsonNode> releases, List<JsonNode> contributors, JsonNode communityProfile) {
        return score(repo, releases, contributors, communityProfile, null);
    }

    public Map<String, Object> score(
            JsonNode repo,
            List<JsonNode> releases,
            List<JsonNode> contributors,
            JsonNode communityProfile,
            Boolean workflowsPresent) {
        List<String> missing = new ArrayList<>();
        Instant now = Instant.now();

        Dimension maintenance = scoreMaintenance(repo, now, missing);
        boolean archived = repo.path("archived").asBoolean(false);
        if (archived) {
            maintenance = Dimension.of(
                    "maintenance",
                    Math.min(maintenance.score(), 15),
                    maintenance.definition(),
                    "archived=true; " + maintenance.calculation() + "; score capped at 15",
                    maintenance.inputs());
            missing.add("archived");
        }
        Instant latestRelease = latestReleaseInstant(releases);
        Dimension release = scoreRelease(releases, latestRelease, now, missing);
        Dimension community = scoreCommunity(repo, contributors, missing);
        Dimension docsCi = scoreDocsCi(repo, communityProfile, missing);

        double overall = maintenance.score() * 0.35
                + release.score() * 0.25
                + community.score() * 0.20
                + docsCi.score() * 0.20;

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("modelVersion", MODEL_VERSION);
        result.put("analyzedAt", now.toString());
        result.put("overallScore", Math.round(overall * 10.0) / 10.0);
        result.put("dimensions", List.of(maintenance.asMap(), release.asMap(), community.asMap(), docsCi.asMap()));
        result.put("missingData", missing);
        result.put("limitations", List.of(
                "Popularity is a weak signal and never dominates health.",
                "Contributor lists may be truncated by GitHub API pagination.",
                "Documentation/CI signals are heuristic without cloning the repository.",
                "An archived repository caps the maintenance score at 15.",
                "A push older than 365 days adds stale_commit. README and SECURITY.md come from the GitHub community profile; only a reported null file adds the corresponding missing flag, not an omitted field.",
                "open_issues_count at or above 100 adds open_issues_risk. A fork with no push, or a push older than 180 days, adds inactive_fork. A contributor sample of exactly one person adds bus_factor; an empty sample does not. missing_ci is set only when the .github/workflows listing was fetched and contains no workflow yaml.",
                "A null or blank SPDX id adds missing_license. SPDX id NOASSERTION adds license_spdx_unknown, does not add missing_license, and does not add the documentation license points.",
                "A topics array with no non-blank name adds empty_topics and evidence topicCount 0. A repository payload without a topics array does not add that flag.",
                "An empty release sample, a sample with no usable published_at or created_at, or a latest release older than 365 days adds no_recent_release. A release published exactly 365 days ago does not.",
                "A GPL, LGPL, or AGPL SPDX id, or a known weak-copyleft id such as MPL-2.0, adds license_copyleft. MIT, Apache-2.0, a blank id, and NOASSERTION do not.",
                "A fetched contributor sample with nobody in it adds no_contributors. A null sample does not, and a sample of one person stays bus_factor only.",
                "A non-blank default_branch other than main or master adds default_branch_uncommon. Comparison is case-sensitive. A missing, null, or blank field does not add the flag, and the score is unchanged.",
                "missing_codeowners is set only when the community profile files object contains a codeowners field and that field is null. A profile without the field does not add the flag, and the score is unchanged.",
                "few_open_prs_stale is set only when pulls is an array of 1 to 3 items and every item has updated_at or created_at older than 90 days. An empty array, a missing field, four or more items, an item with no date, or an item from exactly 90 days ago does not add the flag. The score is unchanged.",
                "A null, missing, or blank description adds description_empty. A non-blank description does not. The documentation score already omits description points in that case and is not changed again.",
                "A missing, null, or blank homepage adds homepage_missing. A non-blank homepage does not, and the score is unchanged.",
                "mirror_or_fork_of_fork is set when mirror_url is non-blank, or when fork is true and both parent.full_name and source.full_name are non-blank and different. A normal fork, a missing parent or source, and a blank mirror_url do not add the flag. The score is unchanged.",
                "issues_disabled is set only when has_issues is the boolean false. A missing field, null, a non-boolean value, and true do not add the flag. The score is unchanged.",
                "license_file_missing is set only when the community profile files object contains a license field and that field is null. A profile without the field does not add the flag, and the score is unchanged.",
                "wiki_enabled is set only when has_wiki is the boolean true. A missing field, null, a non-boolean value, and false do not add the flag. The documentation score already includes wiki points and is not changed again.",
                "discussions_count_zero is set only when discussions_count is the integer 0. A missing field, null, a non-integer, and any other integer do not add the flag. The score is unchanged.",
                "A null, missing, or blank language adds language_missing. A non-blank language does not, and the score is unchanged.",
                "forking_disabled is set only when allow_forking is the boolean false. A missing field, null, a non-boolean value, and true do not add the flag. The score is unchanged."));
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("fullName", text(repo, "full_name"));
        evidence.put("pushedAt", text(repo, "pushed_at"));
        evidence.put("openIssues", repo.path("open_issues_count").asInt(-1));
        evidence.put("stars", repo.path("stargazers_count").asInt(-1));
        evidence.put("forks", repo.path("forks_count").asInt(-1));
        evidence.put("releaseCountSample", releases == null ? 0 : releases.size());
        evidence.put("contributorCountSample", contributors == null ? 0 : contributors.size());
        evidence.put("fork", repo.path("fork").asBoolean(false));
        if (workflowsPresent != null) {
            evidence.put("ciWorkflowPresent", workflowsPresent);
        }
        evidence.put("htmlUrl", text(repo, "html_url"));
        evidence.put("archived", archived);
        Long daysSincePush = daysSincePush(repo, now);
        if (daysSincePush != null) {
            evidence.put("daysSincePush", daysSincePush);
        }
        if (communityFetched(communityProfile)) {
            if (communityProfile.path("files").has("readme")) {
                evidence.put("readmePresent", filePresent(communityProfile, "readme"));
            }
            if (communityProfile.path("files").has("security")) {
                evidence.put("securityPolicyPresent", filePresent(communityProfile, "security"));
            }
            if (communityProfile.path("files").has("codeowners")) {
                evidence.put("codeownersPresent", filePresent(communityProfile, "codeowners"));
            }
            if (communityProfile.path("files").has("license")) {
                evidence.put("licenseFilePresent", filePresent(communityProfile, "license"));
            }
        }
        String licenseSpdx = text(repo.path("license"), "spdx_id");
        evidence.put("licenseSpdx", licenseSpdx);
        if (topicsPresent(repo)) {
            evidence.put("topicCount", topicCount(repo));
        }
        result.put("evidence", evidence);
        List<String> riskFlags = new ArrayList<>();
        if (archived) {
            riskFlags.add("archived");
        }
        if (licenseSpdx == null || licenseSpdx.isBlank()) {
            riskFlags.add("missing_license");
        } else if ("NOASSERTION".equalsIgnoreCase(licenseSpdx)) {
            riskFlags.add("license_spdx_unknown");
        }
        if (daysSincePush != null && daysSincePush > 365) {
            riskFlags.add("stale_commit");
        }
        if (communityFetched(communityProfile)) {
            if (communityProfile.path("files").has("readme") && !filePresent(communityProfile, "readme")) {
                riskFlags.add("missing_readme");
            }
            if (communityProfile.path("files").has("security") && !filePresent(communityProfile, "security")) {
                riskFlags.add("missing_security_policy");
            }
            if (communityProfile.path("files").has("codeowners") && !filePresent(communityProfile, "codeowners")) {
                riskFlags.add("missing_codeowners");
            }
            if (communityProfile.path("files").has("license") && !filePresent(communityProfile, "license")) {
                riskFlags.add("license_file_missing");
            }
        }
        int openIssues = repo.path("open_issues_count").asInt(-1);
        if (openIssues >= OPEN_ISSUES_RISK_THRESHOLD) {
            riskFlags.add("open_issues_risk");
        }
        boolean fork = repo.path("fork").asBoolean(false);
        if (fork && (daysSincePush == null || daysSincePush > INACTIVE_FORK_AFTER_DAYS)) {
            riskFlags.add("inactive_fork");
        }
        if (contributors != null && contributors.size() == 1) {
            riskFlags.add("bus_factor");
        }
        if (Boolean.FALSE.equals(workflowsPresent)) {
            riskFlags.add("missing_ci");
            missing.add("workflows");
        }
        if (topicsPresent(repo) && topicCount(repo) == 0) {
            riskFlags.add("empty_topics");
        }
        Long daysSinceRelease = latestRelease == null ? null : ChronoUnit.DAYS.between(latestRelease, now);
        if (daysSinceRelease != null) {
            evidence.put("daysSinceRelease", daysSinceRelease);
        }
        if (daysSinceRelease == null || daysSinceRelease > STALE_RELEASE_AFTER_DAYS) {
            riskFlags.add("no_recent_release");
        }
        if (copyleftLicense(licenseSpdx)) {
            riskFlags.add("license_copyleft");
        }
        if (contributors != null && contributors.isEmpty()) {
            riskFlags.add("no_contributors");
        }
        JsonNode pulls = repo.get("pulls");
        if (pulls != null && pulls.isArray()) {
            int openPulls = 0;
            boolean allStale = true;
            boolean undated = false;
            for (JsonNode pull : pulls) {
                if (pull == null || pull.isNull() || !pull.isObject()) {
                    continue;
                }
                openPulls++;
                Long age = pullAgeDays(pull, now);
                if (age == null) {
                    undated = true;
                } else if (age <= STALE_PR_AFTER_DAYS) {
                    allStale = false;
                }
            }
            evidence.put("openPullCount", openPulls);
            if (openPulls >= 1 && openPulls <= FEW_OPEN_PRS && allStale && !undated) {
                riskFlags.add("few_open_prs_stale");
            }
        }
        String mirrorUrl = text(repo, "mirror_url");
        boolean mirror = mirrorUrl != null && !mirrorUrl.isBlank();
        if (mirror) {
            evidence.put("mirrorUrl", mirrorUrl);
        }
        String parentName = text(repo.path("parent"), "full_name");
        String sourceName = text(repo.path("source"), "full_name");
        boolean parentPresent = parentName != null && !parentName.isBlank();
        boolean sourcePresent = sourceName != null && !sourceName.isBlank();
        if (parentPresent) {
            evidence.put("parentFullName", parentName);
        }
        if (sourcePresent) {
            evidence.put("sourceFullName", sourceName);
        }
        boolean forkOfFork = repo.path("fork").asBoolean(false)
                && parentPresent
                && sourcePresent
                && !parentName.equals(sourceName);
        if (mirror || forkOfFork) {
            riskFlags.add("mirror_or_fork_of_fork");
        }
        String homepage = text(repo, "homepage");
        if (homepage != null && !homepage.isBlank()) {
            evidence.put("homepage", homepage);
        } else {
            riskFlags.add("homepage_missing");
        }
        String description = text(repo, "description");
        boolean descriptionPresent = description != null && !description.isBlank();
        evidence.put("descriptionPresent", descriptionPresent);
        if (!descriptionPresent) {
            riskFlags.add("description_empty");
        }
        JsonNode issuesNode = repo.get("has_issues");
        if (issuesNode != null && issuesNode.isBoolean()) {
            evidence.put("issuesEnabled", issuesNode.booleanValue());
            if (!issuesNode.booleanValue()) {
                riskFlags.add("issues_disabled");
            }
        }
        JsonNode wikiNode = repo.get("has_wiki");
        if (wikiNode != null && wikiNode.isBoolean()) {
            evidence.put("wikiEnabled", wikiNode.booleanValue());
            if (wikiNode.booleanValue()) {
                riskFlags.add("wiki_enabled");
            }
        }
        JsonNode discussions = repo.get("discussions_count");
        if (discussions != null && discussions.isIntegralNumber()) {
            evidence.put("discussionsCount", discussions.intValue());
            if (discussions.intValue() == 0) {
                riskFlags.add("discussions_count_zero");
            }
        }
        String language = text(repo, "language");
        if (language != null && !language.isBlank()) {
            evidence.put("language", language);
        } else {
            riskFlags.add("language_missing");
        }
        JsonNode forking = repo.get("allow_forking");
        if (forking != null && forking.isBoolean()) {
            evidence.put("forkingAllowed", forking.booleanValue());
            if (!forking.booleanValue()) {
                riskFlags.add("forking_disabled");
            }
        }
        String defaultBranch = text(repo, "default_branch");
        if (defaultBranch != null && !defaultBranch.isBlank()) {
            evidence.put("defaultBranch", defaultBranch);
            if (!"main".equals(defaultBranch) && !"master".equals(defaultBranch)) {
                riskFlags.add("default_branch_uncommon");
            }
        }
        result.put("riskFlags", riskFlags);
        result.put("kind", Map.of(
                "facts", "GitHub API fields used as-is",
                "inferred", "Dimension scores derived by health-v1 formulas",
                "ai", "Not used in this report"));
        return result;
    }

    private Dimension scoreMaintenance(JsonNode repo, Instant now, List<String> missing) {
        String pushed = text(repo, "pushed_at");
        Long days = ageDays(pushed, now);
        if (days == null) {
            missing.add("pushed_at");
            return Dimension.of("maintenance", 40, "Recent push activity and issue load", "missing pushed_at; neutral baseline", List.of());
        }
        double freshness = days <= 7 ? 100 : days <= 30 ? 85 : days <= 90 ? 65 : days <= 180 ? 45 : days <= 365 ? 25 : 10;
        int openIssues = repo.path("open_issues_count").asInt(0);
        double issuePenalty = Math.min(30, openIssues / 20.0);
        double score = Math.max(0, freshness - issuePenalty);
        return Dimension.of(
                "maintenance",
                score,
                "How recently the repository receives commits/pushes, adjusted by open issue load",
                "freshnessFromPushedAt - min(30, open_issues/20); daysSincePush=" + days,
                List.of("pushed_at=" + pushed, "open_issues_count=" + openIssues + " (includes open pull requests)"));
    }

    private Dimension scoreRelease(List<JsonNode> releases, Instant published, Instant now, List<String> missing) {
        if (releases == null || releases.isEmpty()) {
            missing.add("releases");
            return Dimension.of("release_consistency", 35, "Release cadence and recency", "no releases in sample", List.of("releaseCount=0"));
        }
        Long days = published == null ? null : ChronoUnit.DAYS.between(published, now);
        if (days == null) {
            missing.add("release_date");
        }
        double recency = days == null ? 20 : days <= 30 ? 100 : days <= 90 ? 80 : days <= 180 ? 60 : days <= 365 ? 40 : 20;
        double volume = Math.min(100, releases.size() * 12.0);
        double score = recency * 0.7 + volume * 0.3;
        return Dimension.of(
                "release_consistency",
                score,
                "Presence and freshness of GitHub releases",
                "0.7*recency + 0.3*volume(sample)",
                List.of("sampleSize=" + releases.size(), "latestPublishedAt=" + published));
    }

    private Dimension scoreCommunity(JsonNode repo, List<JsonNode> contributors, List<String> missing) {
        int stars = repo.path("stargazers_count").asInt(0);
        int forks = repo.path("forks_count").asInt(0);
        int contrib = contributors == null ? 0 : contributors.size();
        if (contributors == null) {
            missing.add("contributors");
        }
        // popularity is capped / weak
        double popularity = Math.min(40, Math.log10(stars + 1) * 15 + Math.log10(forks + 1) * 8);
        double diversity = Math.min(60, contrib * 8.0);
        double score = popularity + diversity;
        return Dimension.of(
                "community",
                Math.min(100, score),
                "Contributor sample size plus weak popularity signals",
                "min(40, log popularity) + min(60, contributors*8)",
                List.of("stars=" + stars, "forks=" + forks, "contributorSample=" + contrib));
    }

    private Dimension scoreDocsCi(JsonNode repo, JsonNode community, List<String> missing) {
        boolean hasWiki = repo.path("has_wiki").asBoolean(false);
        boolean hasPages = repo.path("has_pages").asBoolean(false);
        boolean hasIssues = repo.path("has_issues").asBoolean(false);
        String description = text(repo, "description");
        double score = 20;
        List<String> evidence = new ArrayList<>();
        if (description != null && !description.isBlank()) {
            score += 25;
            evidence.add("description_present");
        } else {
            missing.add("description");
        }
        if (hasIssues) {
            score += 15;
            evidence.add("has_issues");
        }
        if (hasWiki) {
            score += 15;
            evidence.add("has_wiki");
        }
        if (hasPages) {
            score += 15;
            evidence.add("has_pages");
        }
        String license = text(repo.path("license"), "spdx_id");
        if (license != null && !license.isBlank() && !"NOASSERTION".equalsIgnoreCase(license)) {
            score += 10;
            evidence.add("license=" + license);
        } else if (license != null && "NOASSERTION".equalsIgnoreCase(license)) {
            evidence.add("license_spdx_unknown");
        } else {
            missing.add("license");
        }
        if (communityFetched(community)) {
            if (filePresent(community, "readme")) {
                score += 10;
                evidence.add("readme");
            } else if (community.path("files").has("readme")) {
                evidence.add("readme_absent");
            }
            if (filePresent(community, "security")) {
                score += 5;
                evidence.add("security_policy");
            } else if (community.path("files").has("security")) {
                evidence.add("security_policy_absent");
            }
        }
        return Dimension.of(
                "documentation_ci",
                Math.min(100, score),
                "Lightweight documentation and project hygiene signals available from the GitHub repo API",
                "heuristic points for description/issues/wiki/pages/license; a mapped SPDX id is +10 and NOASSERTION is not; README +10 and SECURITY.md +5 when the community profile is present",
                evidence);
    }

    private static boolean topicsPresent(JsonNode repo) {
        JsonNode topics = repo.get("topics");
        return topics != null && topics.isArray();
    }

    private static int topicCount(JsonNode repo) {
        int count = 0;
        for (JsonNode topic : repo.get("topics")) {
            if (topic != null && !topic.isNull() && !topic.asText("").isBlank()) {
                count++;
            }
        }
        return count;
    }

    private static boolean copyleftLicense(String spdx) {
        if (spdx == null || spdx.isBlank()) {
            return false;
        }
        String id = spdx.trim().toUpperCase(Locale.ROOT);
        if ("NOASSERTION".equals(id)) {
            return false;
        }
        if (id.startsWith("GPL-") || id.startsWith("LGPL-") || id.startsWith("AGPL-")) {
            return true;
        }
        return COPYLEFT_IDS.contains(id);
    }

    private static Instant latestReleaseInstant(List<JsonNode> releases) {
        Instant latest = null;
        if (releases != null) {
            for (JsonNode release : releases) {
                Instant candidate = releaseInstant(release);
                if (candidate != null && (latest == null || candidate.isAfter(latest))) {
                    latest = candidate;
                }
            }
        }
        return latest;
    }

    private static Long pullAgeDays(JsonNode pull, Instant now) {
        String updated = text(pull, "updated_at");
        if (updated == null) {
            updated = text(pull, "created_at");
        }
        if (updated == null) {
            return null;
        }
        try {
            return ChronoUnit.DAYS.between(Instant.parse(updated), now);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static Long daysSincePush(JsonNode repo, Instant now) {
        return ageDays(text(repo, "pushed_at"), now);
    }

    private static Long ageDays(String date, Instant now) {
        Instant time = parseInstant(date);
        return time == null ? null : ChronoUnit.DAYS.between(time, now);
    }

    private static Instant releaseInstant(JsonNode release) {
        if (release == null) {
            return null;
        }
        Instant published = parseInstant(text(release, "published_at"));
        return published != null ? published : parseInstant(text(release, "created_at"));
    }

    private static Instant parseInstant(String date) {
        if (date == null || date.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(date);
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    private static boolean communityFetched(JsonNode community) {
        return community != null && !community.isNull() && !community.isMissingNode();
    }

    private static boolean filePresent(JsonNode community, String key) {
        JsonNode file = community.path("files").path(key);
        return !file.isMissingNode() && !file.isNull();
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    public record Dimension(String id, double score, String definition, String calculation, List<String> inputs) {
        static Dimension of(String id, double score, String definition, String calculation, List<String> inputs) {
            return new Dimension(id, Math.round(Math.max(0, Math.min(100, score)) * 10.0) / 10.0, definition, calculation, inputs);
        }

        Map<String, Object> asMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("score", score);
            m.put("definition", definition);
            m.put("calculation", calculation);
            m.put("inputs", inputs);
            return m;
        }
    }
}
