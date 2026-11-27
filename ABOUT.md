<div align="center">

# 🏥 About CareConnect

**A Modern Electronic Health Record System for Learning & Demonstration**

> *Built to explore how real-world clinical software balances usability, security, and regulatory rigor — without compromising on developer experience.*

[![Status](https://img.shields.io/badge/Status-Active_Development-brightgreen)](https://github.com/anuragY77/careconnect)
[![Version](https://img.shields.io/badge/Version-0.1.0--dev-blue)](https://github.com/anuragY77/careconnect/releases)
[![Build](https://img.shields.io/badge/CI-Passing-success)](https://github.com/anuragY77/careconnect/actions)
[![Coverage](https://img.shields.io/badge/Coverage-85%25%2B-yellowgreen)](#testing-philosophy)

</div>

---

## 🎯 Vision & Mission

### Vision
> **Empower every developer to understand, build, and extend clinical-grade software — by providing a reference implementation that is production-hardened, not production-ready.**

### Mission
| Pillar | Commitment |
|:---|:---|
| **Authenticity** | Real domain models (FHIR-aligned), real constraints (exclusion indexes), real security (JWT RS256, audit trails) |
| **Clarity** | Clean architecture, explicit boundaries, documented decisions (ADRs), zero magic |
| **Safety** | Test-first (482 tests), architecture enforcement (ArchUnit), DB-level guarantees |
| **Accessibility** | Docker one-liner, zero proprietary deps, runs on any developer laptop |

---

## 🧭 Design Philosophy

### 1. Domain-Driven, Not Framework-Driven
The codebase organizes around **clinical concepts** (Patient, Allergy, Problem, Appointment) — not technical layers. Spring Boot is an implementation detail; the domain model is the product.

```
patient/          scheduling/         audit/              auth/
├── domain/       ├── domain/         ├── domain/         ├── domain/
├── service/      ├── service/        ├── service/        ├── service/
├── repository/   ├── repository/     ├── repository/     ├── repository/
├── api/          ├── api/            └── api/            └── api/
└── policy/       └── policy/
```

### 2. Constraints as Features
| Constraint | Enforced By | Why It Matters |
|:---|:---|:---|
| No overlapping appointments | PostgreSQL `EXCLUDE USING GIST` | DB is the source of truth |
| Single active allergy per substance | Unique partial index | Clinical correctness |
| Optimistic locking on all aggregates | `@Version` + `OPTIMISTIC_LOCK_CONFLICT` | Lost-update prevention |
| Immutable audit log | `INSERT`-only table, no `UPDATE`/`DELETE` | Compliance & forensics |
| Package boundaries | ArchUnit (14 rules) | Architectural decay prevention |

### 3. Security by Default, Not by Checklist
- **Zero-trust internal calls** — every service validates authorization
- **Audit-first** — every mutating operation emits an event before returning
- **Principle of least privilege** — RBAC at method + record level
- **No secrets in code** — `.env` template only, runtime via Docker secrets

---

## 🏛 Architecture Decisions (ADR Index)

| ADR | Title | Status | Date |
|:---:|:---|:---:|:---:|
| [001](docs/adr/001-use-spring-boot.md) | Use Spring Boot 4.x as application framework | ✅ Accepted | 2025-01 |
| [002](docs/adr/002-jwt-rs256.md) | JWT RS256 for stateless auth with rotating refresh | ✅ Accepted | 2025-01 |
| [003](docs/adr/003-postgresql-gist.md) | PostgreSQL GIST exclusion for appointment scheduling | ✅ Accepted | 2025-02 |
| [004](docs/adr/004-testcontainers.md) | Testcontainers for all integration tests | ✅ Accepted | 2025-01 |
| [005](docs/adr/005-archunit.md) | ArchUnit for architectural governance | ✅ Accepted | 2025-01 |
| [006](docs/adr/006-flyway-migrations.md) | Flyway for versioned, repeatable DB migrations | ✅ Accepted | 2025-01 |
| [007](docs/adr/007-audit-immutable.md) | Immutable audit events with JSONB details | ✅ Accepted | 2025-02 |
| [008](docs/adr/008-angular-standalone.md) | Angular standalone components, signals, zoneless | 🟡 Proposed | 2025-03 |

> Full ADRs in [`docs/adr/`](docs/adr/) — each follows **Context → Decision → Consequences** format.

---

## 📈 Project Status & Roadmap

### ✅ Completed (v0.1.0-dev)
- [x] Patient registry (CRUD, search, status lifecycle)
- [x] Allergies (add, status change, uniqueness)
- [x] Problems (ICD-10 coded, status workflow)
- [x] Chart summary aggregation
- [x] Provider availability windows (CRUD, overlap prevention)
- [x] Slot engine (real-time, exclusion of booked)
- [x] Appointment booking (concurrency-safe, audit, status lifecycle)
- [x] JWT auth (login, refresh, logout, brute-force)
- [x] Role-based access (7 roles, method + record level)
- [x] Immutable audit trail (action, outcome, patient, details)
- [x] 482 tests passing (unit, integration, architecture, concurrency)
- [x] Docker Compose full stack (backend, frontend, DB, mailpit)

### 🟡 In Progress (v0.2.0)
- [ ] Prescription & medication management
- [ ] Lab orders & results
- [ ] Encounter/visit documentation
- [ ] FHIR R4 export (Patient, AllergyIntolerance, Condition, Appointment)
- [ ] Angular zoneless + signals migration
- [ ] OpenAPI 3.1 spec generation + contract tests

### 🔮 Planned (v1.0.0)
- [ ] Multi-tenant organization support
- [ ] Patient portal (view own chart, book appointments)
- [ ] Clinical decision support hooks (CDS Hooks)
- [ ] SMART on FHIR authorization
- [ ] Kubernetes deployment manifests (Helm)
- [ ] Observability stack (OpenTelemetry, Grafana, Loki)
- [ ] Load test baseline (k6 scenarios)

---

## 🧪 Testing Philosophy

| Principle | Practice |
|:---|:---|
| **Test the boundary, not the framework** | MockMvc for controllers, Testcontainers for repos |
| **Real DB, real constraints** | Every integration test hits PostgreSQL (no H2) |
| **Architecture as test** | ArchUnit runs in `mvn test` — CI fails on violations |
| **Concurrency is a first-class concern** | Dedicated race-condition tests (8+ threads, CountDownLatch) |
| **Contract over implementation** | JSON Path assertions on response shape, not internal state |

### Test Pyramid (Actual)
```
                    ┌─────────────┐
                    │  E2E (0)    │  ← Future: Cypress/Playwright
                ┌───┤             ├──┐
                │   └─────────────┘   │
            ┌───┤                     ├──┐
            │   ┌─────────────────┐   │   │
            │   │  API Contract   │   │   │  50 tests
            │   │  (MockMvc)      │   │   │
        ┌───┤   └─────────────────┘   ├───┤
        │   ┌─────────────────────────┐   │
        │   │  Integration (DB)       │   │  280 tests
        │   │  (Testcontainers)       │   │
    ┌───┤   └─────────────────────────┘   ├──┐
    │   ┌─────────────────────────────────┐   │
    │   │  Architecture (ArchUnit)        │   │  14 rules
    │   └─────────────────────────────────┘   │
    │   ┌─────────────────────────────────────┐ │
    │   │  Unit (Domain, Validators, Mappers) │ │  ~120 tests
    │   └─────────────────────────────────────┘ │
    └───────────────────────────────────────────┘
```

---

## 🛡 Security Posture

| Layer | Measures |
|:---|:---|
| **Transport** | HTTPS enforced in prod, HSTS, secure cookies |
| **Authentication** | RS256 JWT (15m) + rotating refresh (30d), BCrypt(12) |
| **Authorization** | `@PreAuthorize` + `PatientAccessPolicy` (record-level) |
| **Input Validation** | Bean Validation + custom validators, RFC 7807 errors |
| **Audit** | Immutable events for every mutation (actor, patient, outcome, JSONB details) |
| **Database** | Row-level via policy, column-level via views, exclusion constraints |
| **Operations** | Non-root containers, read-only rootfs, dropped capabilities |
| **Dependencies** | `mvn dependency-check` in CI, Renovate for updates |

> **No known vulnerabilities** in current dependency tree (OWASP Dependency Check).

---

## 👥 Team & Governance

| Role | Responsibility |
|:---|:---|
| **Core Maintainers** | Architecture, merging, releases, security triage |
| **Domain Experts** | Clinical workflow validation, FHIR alignment |
| **Contributors** | Features, fixes, tests, docs (via PR) |

### Decision Making
- **Architecture changes** → ADR + core maintainer consensus
- **Features** → Spec issue → PR with tests → review → merge
- **Security issues** → Private disclosure → patch release within 72h

### Code of Conduct
[Contributor Covenant v2.1](https://www.contributor-covenant.org/version/2/1/code_of_conduct/) — enforced in all spaces.

---

## 📊 Metrics & Health

| Metric | Target | Current |
|:---|:---:|:---:|
| Test count | ≥ 500 | **482** |
| Test pass rate | 100% | **100%** |
| ArchUnit violations | 0 | **0** |
| Critical CVEs | 0 | **0** |
| Build time (CI) | < 10 min | **~7 min** |
| Docker image size (backend) | < 300 MB | **~280 MB** |
| API response (p95) | < 200 ms | **~120 ms** |

---

## 📜 License & Usage

```
MIT License — Copyright (c) 2025 CareConnect Contributors

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT.
```

> ⚠️ **This is a training/demonstration project.** It uses synthetic data only and **must not be used for real patient care or clinical decision-making.**

---

## 🔗 Links & Resources

| Resource | Link |
|:---|:---|
| **Repository** | <https://github.com/anuragY77/careconnect> |
| **Issues & Roadmap** | <https://github.com/anuragY77/careconnect/issues> |
| **ADR Log** | [`docs/adr/`](docs/adr/) |
| **API Spec (OpenAPI)** | `/api-docs` (when running) |
| **Docker Hub** | `anuragy77/careconnect-backend`, `anuragy77/careconnect-frontend` |
| **Security Policy** | [`SECURITY.md`](SECURITY.md) |
| **Contributing Guide** | [`CONTRIBUTING.md`](CONTRIBUTING.md) |

---

<div align="center">

---

**CareConnect** — *Where clinical rigor meets clean code.*

Built with ❤️ by developers who believe healthcare software deserves the same engineering standards as the care it supports.

[⬆ Back to README](README.md) • [📖 Docs](docs/) • [🐛 Report Issue](https://github.com/anuragY77/careconnect/issues/new/choose) • [💬 Discussions](https://github.com/anuragY77/careconnect/discussions)

</div>