<div align="center">

# 🏥 CareConnect

**Patient–Provider Electronic Health Record System**

> ⚠️ **Training & Demonstration Project** — Uses synthetic data only. **Not for production clinical use.**

[![Java](https://img.shields.io/badge/Java-21-007396?logo=openjdk&logoColor=white)](https://openjdk.org/)
[![Spring Boot](https://img.shields.io/badge/Spring_Boot-4.1.x-6DB33F?logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![Angular](https://img.shields.io/badge/Angular-22+-DD0031?logo=angular&logoColor=white)](https://angular.dev/)
[![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16-4169E1?logo=postgresql&logoColor=white)](https://www.postgresql.org/)
[![Maven](https://img.shields.io/badge/Maven-3.9+-C71A36?logo=apachemaven&logoColor=white)](https://maven.apache.org/)
[![Node.js](https://img.shields.io/badge/Node.js-22-339933?logo=nodedotjs&logoColor=white)](https://nodejs.org/)
[![Docker](https://img.shields.io/badge/Docker-Compose-2496ED?logo=docker&logoColor=white)](https://docs.docker.com/compose/)
[![Tests](https://img.shields.io/badge/Tests-482_passing-brightgreen?logo=junit5&logoColor=white)](#testing-strategy)
[![License](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

</div>

---

## ✨ Overview

CareConnect is a **full-stack EHR system** built for learning and demonstration. It covers the complete clinical workflow — from patient registration through clinical documentation to provider scheduling — with enterprise-grade security, audit trails, and role-based access control.

| 🎯 **Core Capabilities** | 🔐 **Security & Compliance** | 🧪 **Quality Assurance** |
|:---|:---|:---|
| Patient demographics & registry | JWT (RS256) + rotating refresh tokens | 482 automated tests (unit + integration) |
| Allergies & reactions (severity/status) | BCrypt password hashing (strength 12) | ArchUnit architecture enforcement |
| ICD-10 coded problem list | IP-based brute-force protection | Testcontainers for real DB integration |
| Chart summary aggregation | Full audit trail (immutable events) | Concurrency stress tests |
| Provider availability windows | CORS/origin allowlist enforcement | RFC 7807 error responses |
| Computed slot engine (real-time) | Optimistic locking on all aggregates | Contract-first API design |
| Appointment booking & lifecycle | PostgreSQL exclusion constraints | CI-ready Maven/Gradle pipeline |

---

## 🏗 Architecture

```
┌─────────────────────────────────────────────────────────────────────────────┐
│                              CareConnect                                     │
├────────────────────────┬────────────────────────┬───────────────────────────┤
│      Backend API       │      Frontend UI       │       Data Layer          │
│   (Spring Boot 4.x)    │      (Angular 22+)     │      (PostgreSQL 16)      │
├────────────────────────┼────────────────────────┼───────────────────────────┤
│  🔐 Auth & JWT         │  👤 Patient Portal     │  📋 Patient Registry      │
│  🏥 Clinical Domain    │  🩺 Provider Dashboard │  💊 Allergies & Problems  │
│  📅 Scheduling Engine  │  📊 Chart & Reports    │  📅 Availability & Slots  │
│  📝 Audit & Security   │  ⚙️ Admin Console      │  🔗 Appointments & Links  │
│  🌐 REST + OpenAPI     │  🎨 Material Design    │  📜 Audit Events (JSONB)  │
└────────────────────────┴────────────────────────┴───────────────────────────┘
```

### Backend Module Map

```
backend/src/main/java/com/careconnect/
├── 🔐 auth/                 # Authentication, JWT, user lifecycle
├── 📝 audit/                # Audit events, actions, outcomes
├── 🛠 common/               # Errors, validation, web utilities
├── 👥 patient/              # Registry, allergies, problems, chart
├── 📅 scheduling/           # Availability, slots, appointments
├── 🏛 architecture/         # ArchUnit rules (boundaries, naming)
└── 🚀 CareConnectApplication.java
```

---

## 🎭 Role-Based Access Control

| Role | Clinical | Scheduling | Admin | Patients | Audit |
|:---|:---:|:---:|:---:|:---:|:---:|
| **PATIENT** | 👁 Own | 👁 Own | — | 👁 Self | — |
| **DOCTOR** | ✏️ Full | 👁 View | — | 👁 Assigned | 👁 Own |
| **NURSE** | 👁 Read | 👁 View | — | 👁 Assigned | 👁 Own |
| **RECEPTIONIST** | 👁 Read | ✏️ Full | — | ✏️ CRUD | 👁 Own |
| **PHARMACIST** | 👁 Safety | — | — | 👁 Assigned | — |
| **LAB_TECHNICIAN** | 👁 Context | — | — | 👁 Assigned | — |
| **ADMIN** | 👁 All | 👁 All | ✏️ Full | 👁 All | ✏️ Full |

> Enforced via `@PreAuthorize` + `PatientAccessPolicy` (record-level) + method security.

---

## 🚀 Quick Start (Docker)

### Prerequisites
- Docker Desktop **v29+** with Compose v2
- **4 GB+** free RAM

### 1️⃣ Configure

```bash
cd careconnect
cp .env.example .env
```

Edit `.env` — **only required value**:

```bash
SEED_ADMIN_PASSWORD=YourStrongPass-2026!   # min 12 chars, letter + digit
```

### 2️⃣ Launch

```bash
docker compose up --build
```

### 3️⃣ Access

| Service | URL | Credentials |
|:---|:---|:---|
| **Application** | http://localhost:8080 | `admin` / `SEED_ADMIN_PASSWORD` |
| **Mailpit (dev inbox)** | http://localhost:8025 | — |
| **Health Check** | http://localhost:8080/actuator/health | — |

### 4️⃣ Stop

```bash
docker compose down          # Keep data
docker compose down -v       # Full reset (deletes DB)
```

---

## 💻 Local Development

### Backend
```bash
cd backend
mvn clean test               # 482 tests • ~7 min • needs Docker
mvn spring-boot:run          # Requires local Postgres on :5432
```

### Frontend
```bash
cd frontend
npm install
npm run start                # Dev server on :4200 (HMR)
npm test -- --watch=false    # Vitest unit tests
npm run build                # Production build → dist/
```

> **Testcontainers** spins up real PostgreSQL for integration tests — Docker **must be running**.

---

## 📚 API Reference (Selected)

### Authentication
| Method | Endpoint | Description |
|:---|:---|:---|
| `POST` | `/api/auth/login` | Username/password → access + refresh tokens |
| `POST` | `/api/auth/refresh` | Refresh token → new access token |
| `POST` | `/api/auth/logout` | Revoke refresh token |

### Patients & Clinical
| Method | Endpoint | Roles |
|:---|:---|:---|
| `POST` | `/api/patients` | RECEPTIONIST |
| `GET` | `/api/patients/{id}` | Self \| Authorized |
| `PATCH` | `/api/patients/{id}` | RECEPTIONIST |
| `GET` | `/api/patients?query=` | Clinical roles |
| `GET` | `/api/patients/{id}/chart` | Clinical roles |
| `POST` | `/api/patients/{id}/allergies` | DOCTOR, NURSE |
| `POST` | `/api/patients/{id}/problems` | DOCTOR |

### Scheduling
| Method | Endpoint | Roles |
|:---|:---|:---|
| `POST` | `/api/providers/{id}/availability` | RECEPTIONIST |
| `GET` | `/api/providers/{id}/availability` | Clinical |
| `GET` | `/api/providers/{id}/slots?from&to` | Clinical |
| `POST` | `/api/appointments` | RECEPTIONIST |
| `GET` | `/api/appointments/{id}` | RECEPTIONIST, DOCTOR, NURSE |

### Error Format (RFC 7807)
```json
{
  "type": "urn:careconnect:error:validation-failed",
  "title": "Validation failed",
  "status": 400,
  "detail": "dateOfBirth must be a past date",
  "instance": "/api/patients"
}
```

---

## 🗄 Database Migrations (Flyway)

| Version | Description | Key Tables |
|:---:|:---|:---|
| **V1** | Baseline | — |
| **V2** | Users & Roles | `app_user` |
| **V3** | Refresh Tokens | `refresh_token` |
| **V4** | Audit Log | `audit_event` |
| **V5** | Patient Registry | `patient` |
| **V6** | DOB Timezone Fix | `patient` |
| **V7** | Allergy Uniqueness | `allergy` |
| **V8** | ICD-10 & Problems | `problem` |
| **V9** | Provider Availability | `provider_availability` |
| **V10** | **Appointments** | `appointment` (GIST exclusion) |

```bash
cd backend && mvn flyway:migrate
```

---

## 🧪 Testing Strategy

| Layer | Framework | Scope | Count |
|:---|:---|:---|:---:|
| **Unit** | JUnit 5 + AssertJ | Domain, validators, mappers | ~120 |
| **Integration** | Spring Boot Test + Testcontainers | Repos, services, controllers | ~280 |
| **Architecture** | ArchUnit | Package rules, naming, deps | 14 rules |
| **API Contract** | MockMvc + JSON Path | Authz, validation, shapes | ~50 |
| **Concurrency** | ExecutorService + Latch | Race conditions, locking | 4 tests |

### Run Full Suite
```bash
cd backend && mvn clean test
# 482 tests • 0 failures • ~6:49 min
```

### Key Test Classes
```
AppointmentServiceIntegrationTest      # 16 — booking, audit, concurrency
AppointmentApiIntegrationTest          # 9  — REST, authz, validation
AppointmentSchemaIntegrationTest       # 7  — DB constraints, GIST index
SlotServiceIntegrationTest             # 9  — slot generation, taken exclusion
ProviderAvailabilityApiIntegrationTest # 10 — CRUD, overlap, validation
ArchitectureTest                       # 14 — layering, naming, no field injection
```

---

## 🔒 Security Highlights

| Feature | Implementation |
|:---|:---|
| **Password Hashing** | BCrypt (strength 12) |
| **Access Tokens** | JWT RS256, 15-min TTL |
| **Refresh Tokens** | Hashed storage, single-use, rotation |
| **Brute-Force** | IP-based failure counter (configurable) |
| **CORS/Origin** | Strict allowlist, rejects unknown/null |
| **Audit Trail** | Every mutation → actor, patient, outcome, details |
| **Optimistic Locking** | `@Version` on all aggregates |
| **DB-Level Safety** | `EXCLUDE USING GIST` for appointment overlaps |

---

## ⚙️ Configuration

| Key | Default | Description |
|:---|:---|:---|
| `SEED_ADMIN_PASSWORD` | *required* | Initial admin password |
| `JWT_REFRESH_MAX_DAYS` | `30` | Refresh token TTL |
| `LOGIN_IP_MAX_FAILURES` | `5` | Brute-force threshold |
| `DATASOURCE_URL` | `jdbc:postgresql://db:5432/careconnect` | DB connection |
| `FLYWAY_ENABLED` | `true` | Auto-migrate on startup |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:4200,http://localhost:8080` | CORS allowlist |

> All secrets via `.env` / environment variables — **never committed**.

---

## 📁 Project Structure

```
careconnect/
├── .env.example                 # Config template (no secrets)
├── docker-compose.yml           # Full stack orchestration
├── README.md                    # This file
├── backend/
│   ├── pom.xml
│   ├── src/main/
│   │   ├── java/com/careconnect/
│   │   └── resources/
│   │       ├── application.yml
│   │       └── db/migration/V*.sql
│   ├── src/test/java/com/careconnect/
│   └── Dockerfile
├── frontend/
│   ├── package.json
│   ├── angular.json
│   ├── src/app/
│   └── Dockerfile
└── ops/                         # Deployment helpers (optional)
```

---

## 🤝 Contributing

1. **Spec first** — Update `docs/SPEC.md` or add ADR before code
2. **Tests mandatory** — Unit + integration for every change
3. **Architecture rules** — `mvn test` runs ArchUnit; zero violations
4. **Conventional commits** — `feat:`, `fix:`, `refactor:`, `test:`, `docs:`
5. **PR required** — No direct pushes to `main`; CI must pass

---

## 📄 License

**MIT** — Training/demonstration only. No warranty. **Not for production clinical use.**

---

## 🙏 Acknowledgements

<div align="center">

| Spring Ecosystem | Testing & Quality | Frontend | Data |
|:---:|:---:|:---:|:---:|
| [Spring Boot](https://spring.io/projects/spring-boot) | [Testcontainers](https://testcontainers.com/) | [Angular](https://angular.dev/) | [PostgreSQL](https://www.postgresql.org/) |
| [Spring Security](https://spring.io/projects/spring-security) | [ArchUnit](https://www.archunit.org/) | [Angular Material](https://material.angular.io/) | [Flyway](https://flywaydb.org/) |
| [Spring Data JPA](https://spring.io/projects/spring-data-jpa) | [JUnit 5](https://junit.org/junit5/) | [RxJS](https://rxjs.dev/) | [HikariCP](https://brettwooldridge.github.io/HikariCP/) |

</div>

---

<div align="center">

**Built with ☕ for learning • Secured by design • Tested for confidence**

</div>