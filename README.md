# OSS Radar

Open Source Intelligence, Repository Health, Dependency Risk & Ecosystem Analytics.

OSS Radar helps teams evaluate open-source projects with **evidence-based** metrics. Scores are explainable: every dimension shows definition, calculation, sources, missing data, analysis date and model version.

## What works in 0.1.0

- GitHub repository search and profiles
- Transparent health scoring (maintenance, releases, community, docs/CI signals). Archived repositories cap the maintenance score at 15. Reports list risk flags for an archived repository, a missing SPDX license (`missing_license`), an unmapped SPDX id `NOASSERTION` (`license_spdx_unknown`), a last push older than 365 days (`stale_commit`), and—when the GitHub community profile is available—a missing README or SECURITY.md. They also flag 100 or more open issues (`open_issues_risk`), a fork with no push in 180 days (`inactive_fork`), a contributor sample of exactly one person (`bus_factor`), and a `.github/workflows` directory with no workflow yaml (`missing_ci`). An empty `topics` array sets `empty_topics`; a repository payload without `topics` does not. An empty release sample, a release without a date, or a latest release older than 365 days sets `no_recent_release`. A GPL, LGPL, AGPL, or known weak-copyleft SPDX id such as MPL-2.0 sets `license_copyleft`. MIT, Apache-2.0, and `NOASSERTION` do not. A fetched contributor sample with nobody in it sets `no_contributors`. A missing sample does not. A `default_branch` other than `main` or `master` sets `default_branch_uncommon`. A missing, null, or blank branch does not, and the score stays the same. `files.codeowners` set to null sets `missing_codeowners`. A community profile that omits `codeowners` does not, and the score stays the same. A `pulls` array of 1 to 3 items, each older than 90 days, sets `few_open_prs_stale`. A missing array, an empty array, four or more items, or an item with no date does not, and the score stays the same. A missing, null, or blank `description` sets `description_empty`. A non-blank description does not. The score is not adjusted a second time. A missing, null, or blank `homepage` sets `homepage_missing`. A non-blank homepage does not, and the score stays the same. A non-blank `mirror_url`, or `fork=true` with different non-blank `parent.full_name` and `source.full_name`, sets `mirror_or_fork_of_fork`. A normal fork or a missing parent or source does not, and the score stays the same.
- Contributor and release summaries
- Watchlist CRUD
- Compare repositories
- JSON / Markdown reports. Missing or invalid push dates use the neutral maintenance baseline. Unusable release publication dates fall back to creation dates; if neither is usable, reports mark the release date missing instead of inventing its age. Markdown exports explain each dimension score and its calculation, and list risk flags and missing inputs before the evidence block, using the same identifiers as the JSON report.
- MCP-style tools under `/api/mcp/tools`
- English + zh-CN UI

AI features are optional and disabled by default. Core analysis works without AI credentials.

## Stack

- Java 17 + Spring Boot 3.2 (ADR: JDK 17 available locally)
- React + TypeScript + Vite + Recharts
- H2 / PostgreSQL + Flyway

## Quick start

```bash
cd backend
mvn spring-boot:run
```

Optional: set `GITHUB_TOKEN` for higher GitHub API rate limits.

UI: `cd frontend && npm install && npm run dev`  
API: http://localhost:8081

## Scoring

See [docs/scoring/methodology.md](docs/scoring/methodology.md).

## License

Apache-2.0
