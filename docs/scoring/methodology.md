# Health scoring methodology (v1)

Scores are 0–100 per dimension and a weighted overall score. Missing data lowers confidence, not invents values.

## Dimensions

| Dimension | Weight | Signals |
|-----------|--------|---------|
| Maintenance | 0.35 | pushed_at freshness, open issues ratio |
| Release consistency | 0.25 | release count, days since latest release |
| Community | 0.20 | stars/forks as weak signals, contributor count |
| Documentation & CI | 0.20 | description, issues, wiki, pages, license; README (+10) and SECURITY.md (+5) when the GitHub community profile is available |

Popularity alone is never treated as health.

Each report includes: definition, inputs, formula notes, missing fields, analyzedAt, modelVersion=`health-v1`.

## Risk flags

| Flag | When |
|------|------|
| `archived` | `archived=true` (maintenance score also capped at 15) |
| `missing_license` | no SPDX id, or `NOASSERTION` |
| `stale_commit` | `pushed_at` is more than 365 days before analysis |
| `missing_readme` | community profile `files.readme` is null |
| `missing_security_policy` | community profile `files.security` is null |

A 404 from the community profile omits the README and security-policy flags. It does not invent them.
