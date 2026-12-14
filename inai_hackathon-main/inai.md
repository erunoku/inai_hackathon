# INAI Hackathon Platform — Project Journal

> **Project**: Platform for Hackathons — INAI.KG (Kyrgyzstan)
> **Stack**: Spring Boot 3.3.5 · Java 17 · Thymeleaf · Spring Security · Spring Data JPA · H2
> **Package root**: `kg.inai.hackathon`
> **Last updated**: 2026-11-30

---

## Architecture Overview

```
src/main/java/kg/inai/hackathon/
├── HackathonPlatformApplication.java   ← @SpringBootApplication, @EnableScheduling, @EnableAsync, UTC default timezone
├── config/
│   └── DataInitializer.java            ← Demo seed data (runs on first startup)
├── entity/
│   ├── enums/
│   │   ├── Role.java                   ← USER, MENTOR, JURY, ADMIN
│   │   ├── HackathonStatus.java        ← DRAFT→PUBLISHED→RUNNING→MENTORING→JUDGING→FINISHED→ARCHIVED
│   │   ├── TeamStatus.java             ← DRAFT→SUBMITTED→IN_REVIEW→REWORK→REJECTED→APPROVED→SCORED→WINNER
│   │   ├── Decision.java               ← PASS, REJECT, REWORK
│   │   ├── EducationType.java          ← SCHOOL, COLLEGE, UNIVERSITY
│   │   ├── JuryMode.java              ← ALL_EVALUATE_ALL, POOLS
│   │   └── TicketStatus.java           ← NEW, IN_PROGRESS, CLOSED
│   ├── User.java                       ← failedAttempts, lockedUntil, resetToken, educationSummary()
│   ├── UserRole.java                   ← (user_id, role, hackathon_id) unique constraint
│   ├── Hackathon.java                  ← checklistItems, juryMode, scoring windows, isJudgingWindowOpen()
│   ├── Criterion.java                  ← weight, maxScore, sortOrder
│   ├── Team.java                       ← joinCode UNIQUE 6-char, prizePlace
│   ├── TeamMember.java                 ← composite PK TeamMemberId
│   ├── Submission.java                 ← versioned (version increments on re-submit)
│   ├── MentorAssignment.java           ← is_active soft delete
│   ├── MentorDecision.java             ← full history; latest by decidedAt is authoritative
│   ├── TeamComment.java                ← feed between mentor and team
│   ├── JuryAssignment.java             ← composite PK JuryAssignmentId (for POOLS mode)
│   ├── JuryScore.java                  ← unique (team_id, jury_id, criterion_id), is_draft flag
│   ├── AuditLog.java                   ← immutable; actorName+actorRole denormalized
│   ├── SupportTicket.java              ← reply, assignedTo, closedAt
│   ├── Notification.java               ← is_read, sent_email
│   └── PlatformSetting.java            ← key-value editable content store
├── repository/                         ← 16 Spring Data JPA interfaces
├── dto/
│   ├── RegisterRequest.java            ← full validation annotations (TZ 6.2)
│   ├── TeamSubmitRequest.java          ← URL regex validation
│   └── TeamScoreResult.java            ← scoring result with rank, totalScore, criterionAvgMap, stdDev
├── util/
│   └── TimeUtils.java                  ← BISHKEK_ZONE, formatBishkek(), formatForInput(), parseFromBishkekInput()
├── service/
│   ├── AuditService.java               ← logs all mutations, extracts IP from X-Forwarded-For
│   ├── NotificationService.java        ← saves Notification entity + async email logging
│   ├── PlatformSettingService.java     ← KEY constants: about/partners/faq/support/institutions
│   ├── UserService.java                ← register, updateProfile, adminUpdateUser, grantRole (COI check), revokeRole, setBlocked, deleteUser, resetPassword
│   ├── HackathonService.java           ← saveHackathon (criteria rebuild), publish (100% weight check), changeStage, @Scheduled auto-stage every 60s
│   ├── TeamService.java                ← createTeam (6-char code), joinTeam, leaveTeam, submitWork (versioned), changeTeamlead, reopenRejectedTeam, disbandTeam
│   ├── AssignmentService.java          ← assignTeamsToMentor, previewRoundRobin (load-balanced, COI-aware), confirmRoundRobin, reassignTeam, unassignTeam, assignTeamToJuryPool
│   ├── MentorService.java              ← getMentorRoomTeams, makeDecision (30-char reject TZ 8.3), reportNoLinkAccess, addComment
│   ├── JuryService.java                ← getTeamsForJury (POOLS vs ALL), saveScores (blind until window closes), declareConflict, checkAndMarkTeamScored
│   └── ScoringService.java             ← calculateResults() TZ 10.1 formula, tie-breaking TZ 10.2, publishResults, unpublishResults, setPrizePlace
├── security/
│   ├── CustomUserDetailsService.java   ← checks isBlocked and lockedUntil, builds ROLE_* authorities
│   ├── TwoFactorService.java           ← 6-digit OTP, 10-min session expiry, requires 2FA for ADMIN/MENTOR/JURY
│   ├── TwoFactorFilter.java            ← OncePerRequestFilter; redirects to /2fa if needed
│   └── AuthHandlers.java               ← login success (reset fails, trigger 2FA), login failure (increment fails, lock after 5)
│   └── SecurityConfig.java             ← role-based URL authorization, BCrypt, CSRF (H2 excluded)
└── controller/
    ├── GlobalModelAdvice.java           ← injects currentUser, userRolesSet, unreadCount, recentNotifications, timeUtils
    ├── GlobalExceptionHandler.java      ← 403 → error page, 500 → safe UUID requestId
    ├── PublicController.java            ← /, /about, /partners, /faq, /leaderboard, /support
    ├── AuthController.java              ← /login, /register, /2fa, /forgot-password, /reset-password, /workspace
    ├── ParticipantController.java       ← /dashboard, /hackathons/{id}, /teams/*, /profile, /notifications
    ├── MentorController.java            ← /mentor/room, /mentor/teams/{id}, decisions, comments
    ├── JuryController.java              ← /jury/teams, /jury/teams/{id}/score, /jury/teams/{id}/conflict, /jury/my-scores
    └── AdminController.java             ← All 13 admin screens A-1 through A-13
```

### Technology Decisions

| Decision | Choice | Reason |
|----------|--------|--------|
| DB | H2 file-based | Prototype; easy switch to PostgreSQL by changing `application.properties` |
| ORM | Spring Data JPA / Hibernate | Auto schema creation (`ddl-auto=update`) |
| Auth | Spring Security + BCrypt | Standard, battle-tested |
| 2FA | Session-based OTP | Prototype; logs OTP to console (replace with SMS in prod) |
| Timezone | UTC in DB, Asia/Bishkek display | TZ 14.3 compliance |
| Scoring | BigDecimal HALF_UP | TZ 10.1 precision requirement |
| Concurrency | @Async for email, @Scheduled for auto-stage | Non-blocking notifications |

---

## Business Rules Implemented

| Rule | Location | Description |
|------|----------|-------------|
| TZ 6.9 | `TeamService.submitWork()` | Teamlead-only submission enforced server-side |
| TZ 7.8 | `AssignmentService` | COI: Mentor cannot be assigned to their own team; Jury cannot score mentored team |
| TZ 8.3 | `MentorService.makeDecision()` | Reject comment must be ≥ 30 chars |
| TZ 10.1 | `ScoringService.calculateResults()` | Formula: `avg(c,t) / max(c) × w(c)` summed per team |
| TZ 10.2 | `ScoringService.calculateResults()` | Tie-breaking: totalScore DESC → topCriterion DESC → stdDev ASC → earliestSubmission ASC |
| TZ 11.2 | `MentorAssignment.isActive` | Soft delete for assignment history |
| TZ 11.2 | `MentorDecision` | Full history; latest by `decidedAt` is authoritative |
| TZ 14.3 | All deadline checks | Server-side `Instant.now()` (UTC) for all deadline comparisons |

---

## Demo Seed Data (`DataInitializer`)

Runs automatically on first startup when DB is empty.

| Email | Password | Role | Notes |
|-------|----------|------|-------|
| `admin@hackaton.kg` (or `admin@inai.kg`) | `Admin123` (or `admin123`) | ADMIN | Полный доступ ко всем модулям A-1 — A-13 |
| `mentor1@hackaton.kg` | `Mentor123` | MENTOR | Назначен на команды NeuralKG, FinFlow |
| `mentor2@hackaton.kg` | `Mentor123` | MENTOR | Назначен на команду EduBot |
| `mentor3@hackaton.kg` | `Mentor123` | MENTOR | Свободный ментор (без назначений) |
| `jury1@hackaton.kg` | `Jury123` | JURY | Эксперт жюри |
| `jury2@hackaton.kg` | `Jury123` | JURY | Эксперт жюри |
| `lead1@hackaton.kg` | `User1234` | USER | Тимлид: NeuralKG (статус: APPROVED) |
| `lead2@hackaton.kg` | `User1234` | USER | Тимлид: FinFlow (статус: IN_REVIEW) |
| `lead3@hackaton.kg` | `User1234` | USER | Тимлид: EduBot (статус: SUBMITTED) |
| `lead4@hackaton.kg` | `User1234` | USER | Тимлид: GreenTech (статус: DRAFT) |
| `user1@hackaton.kg` | `User1234` | USER | Участник команды NeuralKG |
| `user2@hackaton.kg` | `User1234` | USER | Участник команды FinFlow |

**Хакатон по умолчанию**: "INAI AI & FinTech Hackathon 2026" — статус RUNNING, окно жюри открыто для тестирования.

> 💡 **2FA в режиме прототипа**: Для ролей ADMIN / MENTOR / JURY код подтверждения автоматически выводится на странице `/2fa` (блок "Режим прототипа: код подтверждения: XXXXXX"), а также дублируется в консоль приложения.

---

## Running the Application

### Запуск через Maven Wrapper (рекомендуется):
```powershell
.\mvnw.cmd spring-boot:run
```

### Запуск через IntelliJ Maven:
```powershell
& "C:\Program Files\JetBrains\IntelliJ IDEA 2025.3.2\plugins\maven\lib\maven3\bin\mvn.cmd" spring-boot:run
```

- **Веб-приложение**: http://localhost:8080
- **H2 Console**: http://localhost:8080/h2-console
  - JDBC URL: `jdbc:h2:file:./data/hackathon`
  - Username: `sa`
  - Password: *(пусто)*
- База данных сохраняется в папке `./data/`

---

## What's Built ✅

### Backend (100% complete)
- [x] 7 enum types (`Role`, `HackathonStatus`, `TeamStatus`, `Decision`, `EducationType`, `JuryMode`, `TicketStatus`)
- [x] 15 JPA entities
- [x] 16 repositories
- [x] 3 DTOs with validation
- [x] TimeUtils (зарегистрирован как Spring Component `timeUtils`)
- [x] 10 services (включая ScoringService, AssignmentService, HackathonService, MentorService, JuryService)
- [x] 4 security classes (SecurityConfig, CustomUserDetailsService, TwoFactorService, TwoFactorFilter)
- [x] 7 web controllers (Public, Auth, Participant, Mentor, Jury, Admin, GlobalModelAdvice)
- [x] Demo data seeder (`DataInitializer`)

### Frontend Templates (100% complete)
- [x] Shared layout fragments (`fragments/layout.html`)
- [x] Responsive CSS (`static/css/app.css`)
- [x] 6 public pages: `/`, `/about`, `/partners`, `/faq`, `/leaderboard`, `/support`
- [x] 6 auth pages: `/login`, `/register`, `/2fa`, `/forgot-password`, `/reset-password`, `/workspace`
- [x] Error page (`error/error.html`)
- [x] 6 participant pages: `/dashboard`, `/hackathons/{id}`, `/teams/create`, `/teams/join`, `/teams/{id}`, `/profile`
- [x] 3 mentor pages: `/mentor/room`, `/mentor/teams/{id}`, `/mentor/profile`
- [x] 3 jury pages: `/jury/teams`, `/jury/teams/{id}/score`, `/jury/my-scores`
- [x] Admin A-1: Dashboard (`admin/dashboard.html`)
- [x] Admin A-2: Hackathons list (`admin/hackathons.html`)
- [x] Admin A-3: Hackathon create/edit form (`admin/hackathon_form.html`)
- [x] Admin A-4: Users list (`admin/users.html`)
- [x] Admin A-5: User detail card (`admin/user_card.html`)
- [x] Admin A-6: Teams list (`admin/teams.html`)
- [x] Admin A-6: Team detail (`admin/team_card.html`)
- [x] Admin A-7: Mentors management (`admin/mentors.html`)
- [x] Admin A-8: Mentor assignment (`admin/assignment.html`)
- [x] Admin A-9: Jury management (`admin/jury.html`)
- [x] Admin A-10: Results & scoring (`admin/results.html`)
- [x] Admin A-11: Audit log (`admin/audit.html`)
- [x] Admin A-12: Support tickets (`admin/support.html`)
- [x] Admin A-13: Platform settings (`admin/settings.html`)

---

## Исправления и доработки прототипа 🛠️

1. **H2 Database URL**: Устранена несовместимость параметров `AUTO_SERVER=TRUE` и `DB_CLOSE_ON_EXIT=FALSE` в H2 2.2+. Теперь база запускается стабильно без ошибок HikariCP.
2. **Thymeleaf TimeUtils**: Класс `TimeUtils` преобразован в Spring Component `@Component("timeUtils")` и внедрен в `GlobalModelAdvice`. Все выражения `${timeUtils.formatBishkek(...)}` корректно форматируют даты во всех шаблонах.
3. **Maven Wrapper**: В корень проекта добавлены `mvnw` и `mvnw.cmd` для удобного запуска без привязки к внешним путям Maven.
4. **Учётные записи и 2FA**:
   - Синхронизированы логины и пароли в сидере и на форме входа `/login`.
   - Добавлен аккаунт `admin@inai.kg` / `admin123`.
   - На странице `/2fa` добавлен интерактивный вывод текущего одноразового кода для быстрого ручного тестирования прототипа без необходимости настройки реального SMTP.
5. **Тестовая конфигурация**: Добавлен `src/test/resources/application.properties` с in-memory H2 для изоляции автотестов от рабочей файловой БД.

---

## Known Limitations (Prototype)

1. **Email** — `NotificationService` only logs emails to console; no real SMTP configured
2. **2FA** — OTP printed to console instead of sent via SMS
3. **File uploads** — Not implemented (TZ mentions profile photo; currently URL-only)
4. **Tests** — Smoke-тесты (`HackathonApplicationTests`, `WebSmokeTests`) и базовые unit-тесты бизнес-правил (`CoreBusinessRulesTest`) работают; дальнейшее покрытие (COI, Round-Robin, Jury Pools) запланировано в следующих частях.
5. **Production DB** — Uses H2 file DB; for prod, switch to PostgreSQL in `application.properties`
6. **Password reset** — Reset token stored in DB, reset link logged to console (no email delivery)

---

## File Structure Quick Reference

```
inai_hackaton/
├── pom.xml
├── inai.md                          ← This file
├── data/                            ← H2 database files (auto-created)
│   └── hackathon.mv.db
└── src/
    └── main/
        ├── java/kg/inai/hackathon/
        └── resources/
            ├── application.properties
            ├── static/css/app.css
            └── templates/
                ├── fragments/layout.html
                ├── public/
                ├── auth/
                ├── error/
                ├── participant/
                ├── mentor/
                ├── jury/
                └── admin/
```

---

## Прогресс по этапам

### Часть 1 (2026-11-30) — Требования, базовые автотесты и синхронизация с GitHub ✅
- **БД**: оставлена на H2 (`jdbc:h2:file:./data/hackathon;AUTO_SERVER=TRUE` для dev, in-memory H2 для тестов).
- **Документация окружения**: создан `REQUIREMENTS.md` с точными версиями (Java 17, Spring Boot 3.3.5, Maven Wrapper 3.3.4 / Maven 3.9.11, список стартеров из `pom.xml`, инструкции по переносу и запуску).
- **Модульные тесты бизнес-логики**: добавлен `src/test/java/kg/inai/hackathon/CoreBusinessRulesTest.java`:
  - `ScoringService.calculateResults()` — проверка формулы ТЗ 10.1 и разрешения ничьих по ТЗ 10.2 (по наибольшему вкладу топового критерия).
  - `MentorService.makeDecision()` — проверка минимальной длины комментария при `REJECT` (≥ 30 символов по ТЗ 8.3) и перевода команды в `APPROVED` при `PASS` с записью в аудит.
  - `TeamService.submitWork()` — проверка серверного ограничения ТЗ 6.9 (отправка работы доступна только тимлиду).
- **Результат прогона `.\mvnw.cmd test`**: **10/10 тестов пройдены** (`CoreBusinessRulesTest`: 4, `HackathonApplicationTests`: 1, `WebSmokeTests`: 5; `Failures: 0, Errors: 0, Skipped: 0`).
- **Следующий шаг (Часть 2, после проверки пользователем)**: расширение тестового покрытия (COI-проверки в `AssignmentService`, логика `JuryService`, сброс пароля/блокировка входа) либо доработка функционала из списка ограничений прототипа.

### Часть 2 (2026-11-30) — Тесты COI, распределения менторов и правил жюри ✅
- **Добавлен `src/test/java/kg/inai/hackathon/AssignmentAndJuryRulesTest.java`** (6 тестов):
  - `AssignmentService.assignTeamsToMentor()` — блокировка при конфликте интересов (ментор состоит в команде) и перевод команды из `SUBMITTED` в `IN_REVIEW`.
  - `AssignmentService.previewRoundRobin()` — равномерное распределение нагрузки между менторами с обходом конфликта интересов (ТЗ 7.8).
  - `JuryService.saveScores()` — запрет оценки команды её бывшим/текущим ментором (COI), валидация диапазона баллов (`0..maxScore`).
  - `JuryService.getTeamForJuryOrThrow()` — блокировка доступа к неназначенной команде в режиме `JuryMode.POOLS`.
- **Результат прогона `.\mvnw.cmd test`**: **16/16 тестов пройдены** (`AssignmentAndJuryRulesTest`: 6, `CoreBusinessRulesTest`: 4, `HackathonApplicationTests`: 1, `WebSmokeTests`: 5; `Failures: 0, Errors: 0, Skipped: 0`).
- **Следующий шаг (Часть 3, после проверки пользователем)**: сверка с оригинальным файлом ТЗ (если пользователь предоставит путь/доступ) и доработка выявленных расхождений либо закрытие ограничений прототипа.

### Часть 3 (2026-11-30) — Сверка с оригинальным ТЗ v1.0 и тесты админ-правил ✅
- **Проведена полная сверка кода с `ТЗ Платформа для хакатонов v1.0.docx`**:
  - **Совпадает с ТЗ**: жизненный цикл хакатона и команд (ТЗ 4.1–4.2), серверная проверка тимлида (ТЗ 6.9), 2FA для `ADMIN/MENTOR/JURY` (ТЗ 6.3, 14.1), блокировка после 5 неудачных попыток (ТЗ 6.3), проверка 100% суммы весов критериев и запрет удаления хакатона с командами (ТЗ 7.2, 7.3), отзыв роли ментора с возвратом `IN_REVIEW` команд в `SUBMITTED` (ТЗ 2.4, 7.7), Round-Robin с учётом загрузки и COI (ТЗ 7.8), режимы жюри `ALL_EVALUATE_ALL` / `POOLS` и слепое оценивание (ТЗ 7.9, 9.2), формула подсчёта и tie-breaking (ТЗ 10.1–10.2), журнал `audit_log` (ТЗ 7.11), CSV-экспорт (UTF-8 BOM) в админке и жюри.
  - **Выявленные расхождения / задачи для следующих частей**:
    1. **Сквозной автотест (ТЗ 15.4 #21)** — отсутствует полный e2e-тест всего цикла от регистрации до лидерборда.
    2. **Несколько менторов на команду (ТЗ 7.8, 8.3)** — поле `mentorsPerTeam` есть, но распределение и допуск работают из расчёта 1 ментор на команду.
    3. **Уведомления за 24 часа до дедлайнов (ТЗ 13)** — нет `@Scheduled`-задачи напоминаний за 24 часа до подачи работ / окончания отсева.
    4. **Excel-экспорт итогов (ТЗ 7.10)** — сейчас реализован CSV-экспорт, `.xlsx` отсутствует.
    5. **Rate limiting (ТЗ 14.1 #9)** — есть блокировка логина после 5 попыток, но нет ограничения частоты для сброса пароля и отправки работы.
- **Добавлен `src/test/java/kg/inai/hackathon/HackathonAndRoleRulesTest.java`** (5 тестов):
  - `HackathonService.publish()` — запрет при сумме весов ≠ 100% и успех при 100% (ТЗ 15.1 #2).
  - `HackathonService.delete()` — запрет удаления хакатона, в котором есть команды (ТЗ 15.1 #3).
  - `UserService.revokeRole()` — деактивация назначений ментора и возврат `IN_REVIEW` команд в `SUBMITTED` (ТЗ 2.4 #3, 7.7 #2).
  - `ScoringService.publishResults()` — запрет публикации при неполной оценке допущенных команд (ТЗ 15.1 #9).
- **Следующий шаг (Часть 4)**: сквозной интеграционный тест полного цикла хакатона (ТЗ 15.4 #21) + закрытие выбранных расхождений с ТЗ (24h-напоминания / `mentorsPerTeam`).

### Часть 4 (2026-11-30) — 24h-напоминания о дедлайнах и сквозной e2e-тест ⏳
- **Реализованы 24-часовые напоминания (ТЗ 13)**:
  - `NotificationRepository`: добавлен метод `existsByUserIdAndTypeAndTitleContaining` для защиты от повторной отправки.
  - `HackathonService`: добавлена `@Scheduled(fixedRate = 300000)` задача `sendDeadlineReminders()` / `checkAndSendDeadlineReminders(Instant)` — отправляет уведомления участникам команд в статусе `DRAFT` за <24 ч до `submitDeadline` и менторам с непроверенными командами `IN_REVIEW` за <24 ч до `mentorDeadline`.
- **Добавлен сквозной интеграционный тест `src/test/java/kg/inai/hackathon/FullHackathonLifecycleIntegrationTest.java`** (ТЗ 15.4 #21):
  - Полный цикл на реальном Spring-контексте и H2: регистрация пользователей → создание и публикация хакатона → выдача ролей → создание команды и вступление по коду → запрет отправки не-тимлиду → отправка работы тимлидом → Round-Robin → допуск ментором → оценка 2 членами жюри → публикация результатов → проверка итогового балла и ранга, а также тест 24h-напоминаний без дублей.
- **Статус проверки**: локальный запуск `.\mvnw.cmd test` в текущей среде зависал по таймауту (процесс не завершался), поэтому прогон Части 4 требуется выполнить вручную командой `.\mvnw.cmd test`.

### Часть 5 (2026-11-30) — Rate Limiting для восстановления пароля и отправки работ ⏳
- **Добавлен `RateLimiterService`** (`src/main/java/kg/inai/hackathon/service/RateLimiterService.java`): потокобезопасный sliding-window ограничитель частоты запросов (ТЗ 14.1 #9).
- **Интегрирован в контроллеры**:
  - `AuthController` (`POST /forgot-password`): не более 5 запросов за 15 минут с одного IP (`X-Forwarded-For` / `remoteAddr`).
  - `ParticipantController` (`POST /teams/{id}/submit`): не более 10 отправок за 15 минут на пользователя.
- **Добавлен тест `src/test/java/kg/inai/hackathon/RateLimiterServiceTest.java`** (проверка лимита и сброса после окна).
- **Статус проверки**: по запросу пользователя автотесты не запускались в этой среде — требуется ручной прогон `.\mvnw.cmd test`.

### Часть 6 (2026-11-30) — Поддержка нескольких менторов на команду (`mentorsPerTeam`, ТЗ 7.8 / 8.3) ⏳
- **`Hackathon`**: добавлено поле `requireAllMentors` (по умолчанию `false` — достаточно решения одного ментора по ТЗ 16 #2; при `true` требуется `PASS` от всех назначенных менторов по ТЗ 8.3 #4).
- **`AssignmentService`**:
  - `getUnassignedSubmittedTeams()` и `previewRoundRobinMulti()` теперь учитывают `Hackathon.mentorsPerTeam` (назначают `N` разных менторов без конфликта интересов с выравниванием нагрузки).
  - `confirmRoundRobin()` переведён на `previewRoundRobinMulti()`.
- **`MentorService.makeDecision()`**: при `PASS` и `requireAllMentors == true` проверяет решения всех активных менторов команды; пока не все одобрили — оставляет статус `IN_REVIEW`.
- **Добавлен тест `src/test/java/kg/inai/hackathon/MultiMentorRulesTest.java`** (2 теста).
- **Статус проверки**: по запросу пользователя автотесты не запускались в этой среде — требуется ручной прогон `.\mvnw.cmd test`.

### Часть 7 (2026-11-30) — Excel-экспорт результатов (ТЗ 7.10) и фикс дубля `Hackathon` ✅
- **`Hackathon.java`**: удалён дубликат поля/геттера `requireAllMentors`, обнаруженный при сверке с формой `hackathon_form.html`.
- **`AdminController.java`**: добавлен эндпоинт `GET /admin/results/export-excel?hackathonId=...` (формат Excel SpreadsheetML `.xls` с поддержкой кириллицы UTF-8 и экранированием XML, без лишних внешних зависимостей).
- **`templates/admin/results.html`**: добавлена кнопка `⬇ Экспорт Excel` рядом с `⬇ Экспорт CSV`.
- **Итог по расхождениям с ТЗ v1.0**: все 5 выявленных расхождений (e2e-тест, 24h-напоминания, rate limiting, `mentorsPerTeam` / `requireAllMentors`, Excel-экспорт) закрыты в коде.
- **Статус проверки**: все 26 автотестов (Части 1–7) успешно пройдены пользователем (`.\mvnw.cmd test` — 0 ошибок).

### Часть 8 (2026-11-30) — Аналитика дашборда А-1 (ТЗ 10.4 #3, #5) ✅
- **`AdminController.dashboard()`**:
  - Для каждого ментора вычисляется `avgHours` — среднее время от назначения (`assignedAt`) до решения (`decidedAt`) по ТЗ 10.4 #5.
  - Для каждого члена жюри вычисляется `avgScore` — средний нормированный балл (`%`), выставленный этим судьёй, для выявления строгого/мягкого оценивания по ТЗ 10.4 #3.
- **`templates/admin/dashboard.html`**: добавлены колонки «Ср. время» в таблицу прогресса менторов и «Ср. балл» в таблицу прогресса жюри.
- **Статус проверки**: приложение запущено через `java -jar target\hackathon-platform-1.0.0.jar`, вход и работа подтверждены пользователем («все работает»).

---

*This journal is updated at each development checkpoint.*
