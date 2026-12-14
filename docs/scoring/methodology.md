# Health scoring methodology (v1)

Scores are 0–100 per dimension and a weighted overall score. Missing data lowers confidence, not invents values.

## Dimensions

| Dimension | Weight | Signals |
|-----------|--------|---------|
| Maintenance | 0.35 | pushed_at freshness, open issues ratio |
| Release consistency | 0.25 | release count, days since latest release |
| Community | 0.20 | stars/forks as weak signals, contributor count |
| Documentation & CI | 0.20 | description, issues, wiki, pages, a mapped SPDX id (+10; `NOASSERTION` adds none); README (+10) and SECURITY.md (+5) when the GitHub community profile is available |

Popularity alone is never treated as health.

Each report includes: definition, inputs, formula notes, missing fields, analyzedAt, modelVersion=`health-v1`.

## Risk flags

| Flag | When |
|------|------|
| `archived` | `archived=true` (maintenance score also capped at 15) |
| `missing_license` | no license object, or the SPDX id is null or blank |
| `license_spdx_unknown` | SPDX id is `NOASSERTION` (GitHub saw a license it could not map). This does not also set `missing_license` |
| `stale_commit` | `pushed_at` is more than 365 days before analysis |
| `missing_readme` | community profile `files.readme` is null |
| `missing_security_policy` | community profile `files.security` is null |
| `open_issues_risk` | `open_issues_count` is 100 or more (GitHub includes open pull requests in this field) |
| `inactive_fork` | `fork=true` and `pushed_at` is missing, or the last push is more than 180 days old |
| `bus_factor` | the contributor sample contains exactly one person. An empty sample does not set this flag |
| `missing_ci` | the `.github/workflows` listing was fetched and has no `.yml` or `.yaml` file |
| `empty_topics` | the repository payload includes a `topics` array and every entry is blank or the array is empty. A payload without `topics` does not set this flag. Evidence `topicCount` is the number of non-blank names |
| `no_recent_release` | the release sample is empty, the latest item has neither `published_at` nor `created_at`, or that date is more than 365 days before analysis. A release from exactly 365 days ago does not set this flag. Evidence `daysSinceRelease` is present only when a date was parsed |
| `license_copyleft` | the SPDX id starts with `GPL-`, `LGPL-`, or `AGPL-`, or is a known weak-copyleft id (`MPL-2.0`, `EUPL-1.2`, `EPL-2.0`, `CDDL-1.0`, `OSL-3.0`, `CPL-1.0`, and the other versions of those families listed in code). MIT, Apache-2.0, a blank id, and `NOASSERTION` do not set this flag. The documentation score is unchanged |
| `no_contributors` | the contributor sample was fetched and contains nobody. A null sample does not set this flag. A sample of one person sets `bus_factor` and does not also set `no_contributors` |
| `default_branch_uncommon` | `default_branch` is present and is neither `main` nor `master`. Comparison is case-sensitive. A missing, null, or blank field does not set this flag. Evidence `defaultBranch` is recorded only for a non-blank name. The score is unchanged |
| `missing_codeowners` | the community profile `files` object contains `codeowners` and the value is null. A profile that omits the field does not set this flag. Evidence `codeownersPresent` is recorded only when the field is present. The score is unchanged |
| `few_open_prs_stale` | `pulls` is an array of 1 to 3 objects and every object has `updated_at` or `created_at` more than 90 days before analysis. A missing field, an empty array, four or more items, an item with no date, or an item from exactly 90 days ago does not set this flag. Evidence `openPullCount` is recorded only when `pulls` is an array. The score is unchanged |
| `description_empty` | `description` is missing, null, or blank. A non-blank description does not set this flag. Evidence `descriptionPresent` records that fact. The documentation score already omits description points and is not changed again |
| `homepage_missing` | `homepage` is missing, null, or blank. A non-blank value does not set this flag. Evidence `homepage` is recorded only for a non-blank value. The score is unchanged |
| `mirror_or_fork_of_fork` | `mirror_url` is non-blank, or `fork` is true and both `parent.full_name` and `source.full_name` are non-blank and different. A normal fork whose parent and source names match, a fork missing either name, and a blank `mirror_url` do not set this flag. Evidence records only the non-blank names that were present. The score is unchanged |

A 404 from the community profile omits the README and security-policy flags. It does not invent them. A workflows listing that was not fetched omits `missing_ci`. A 404 from that listing sets `missing_ci`. A repository payload without `topics` omits `empty_topics`.
