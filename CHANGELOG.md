# Changelog

## 0.1.16 — 2026-12-14

### Added
- Health reports add `forking_disabled` only when `allow_forking` is the boolean false. A missing field, null, a non-boolean value, and true do not add the flag. Evidence records `forkingAllowed` only for a boolean. The score is unchanged.

## 0.1.15 — 2026-12-14

### Added
- Health reports add `language_missing` when `language` is missing, null, or blank. A non-blank language does not add the flag. Evidence records `language` only for a non-blank value. The score is unchanged.

## 0.1.14 — 2026-12-14

### Added
- Health reports add `discussions_count_zero` only when `discussions_count` is the integer 0. A missing field, null, a non-integer, and any other integer do not add the flag. Evidence records `discussionsCount` only for an integer. The score is unchanged.

## 0.1.13 — 2026-12-14

### Added
- Health reports add `wiki_enabled` only when `has_wiki` is the boolean true. A missing field, null, a non-boolean value, and false do not add the flag. Evidence records `wikiEnabled` only for a boolean. The documentation score already includes wiki points and is not changed again.

## 0.1.12 — 2026-12-14

### Added
- Health reports add `license_file_missing` only when the community profile `files` object contains `license` and that value is null. A profile that omits the field does not add the flag. The score is unchanged.

## 0.1.11 — 2026-12-14

### Added
- Health reports add `issues_disabled` only when `has_issues` is the boolean false. A missing field, null, a non-boolean value, and true do not add the flag. Evidence records `issuesEnabled` only for a boolean. The score is unchanged.

## 0.1.10 — 2026-12-14

### Added
- Health reports add `mirror_or_fork_of_fork` when `mirror_url` is non-blank, or when `fork` is true and both `parent.full_name` and `source.full_name` are non-blank and different. A normal fork, a missing parent or source, and a blank `mirror_url` do not add the flag. Only those payload fields are used. The score is unchanged.

## 0.1.9 — 2026-12-14

### Added
- Health reports add `homepage_missing` when `homepage` is missing, null, or blank. A non-blank homepage does not add the flag. Evidence records `homepage` only for a non-blank value. The score is unchanged.

## 0.1.8 — 2026-12-14

### Added
- Health reports add `description_empty` when `description` is missing, null, or blank. A non-blank description does not add the flag. Evidence records `descriptionPresent`. The documentation score already skips description points in this case and is not changed again.

## 0.1.7 — 2026-12-14

### Added
- Health reports add `few_open_prs_stale` when `pulls` is an array of 1 to 3 objects and every one has `updated_at` or `created_at` more than 90 days old. An empty array, a missing field, four or more pulls, a pull with no date, or a pull from exactly 90 days ago does not add the flag. The score is unchanged.

## 0.1.6 — 2026-12-14

### Added
- Health reports add `missing_codeowners` only when the community profile `files` object contains `codeowners` and that value is null. A profile that omits the field does not add the flag. The score is unchanged.

## 0.1.5 — 2026-12-14

### Added
- Health reports add `default_branch_uncommon` when `default_branch` is a non-blank value other than `main` or `master`. Comparison is case-sensitive. A missing, null, or blank field does not add the flag, and the score is unchanged.

## 0.1.4 — 2026-12-14

### Added
- Health reports add `no_contributors` when the contributor sample was fetched and is empty. A null sample does not add the flag. A sample of one person stays `bus_factor` and does not also add `no_contributors`.

## 0.1.3 — 2026-12-14

### Added
- Health reports add `license_copyleft` for SPDX ids that start with `GPL-`, `LGPL-`, or `AGPL-`, and for known weak-copyleft ids such as `MPL-2.0`, `EUPL-1.2`, `EPL-2.0`, `CDDL-1.0`, `OSL-3.0`, and `CPL-1.0`. Comparison ignores case. MIT, Apache-2.0, a blank id, and `NOASSERTION` do not add this flag, and the documentation score is unchanged.

## 0.1.2 — 2026-12-14

### Added
- Health reports add `no_recent_release` when the release sample is empty, the latest release has no `published_at` or `created_at`, or that date is more than 365 days old. A release from exactly 365 days ago does not add the flag. Evidence records `daysSinceRelease` only when a date was present.

## 0.1.1 — 2026-11-24

### Fixed
- CI workflow no longer starts with a UTF-8 BOM, and the frontend install step is a real step. Actions can start the backend test job and the frontend build job.
- An empty GitHub contributor or release response no longer fails the health report.
- Maintenance evidence notes that GitHub `open_issues_count` includes open pull requests. The score formula is unchanged.

## 0.1.0 — 2026-11-23

### Added
- Repository search/profile via GitHub API
- Transparent health scoring with evidence
- Watchlist, comparison, Markdown/JSON reports
- MCP-style tools API, React console, CI, Docker Compose
