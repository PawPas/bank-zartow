# Bank żartów — struktura projektu

Raport przygotowany przez Claude Code na podstawie analizy plików projektu.

## Cel

Narzędzie dla jednej osoby do prowadzenia humorystycznych postów na Instagramie: zapis żartów, przygotowanie plansz i pomiar udostępnień. Projekt jest też poligonem dla zautomatyzowanego workflow: planista, programista, reviewer i koordynator.

## Katalogi i ich rola

- `backend/` — szkielet aplikacji Spring Boot, Maven i wrapper `./mvnw`.
- `frontend/` — jeszcze nie istnieje; planowany w T-004.
- `docs/` — dokumentacja uzupełniająca, w tym `CI.md`.
- `tasks/` — siedem tasków epiku 0 oraz zasady ich wyboru w `README.md`.
- `.github/workflows/ci.yml` — konfiguracja CI.
- Korzeń — `AGENTS.md`, `SCOPE.md`, `CONVENTIONS.md`, `Makefile` i `.env.example`. Dockerfile jest planowany w T-005.

Dokumenty sterujące:

- `AGENTS.md` — role i proces pracy.
- `SCOPE.md` — cel, cztery epiki, kryteria akceptacji i rzeczy poza zakresem.
- `CONVENTIONS.md` — stack, struktura, testy i git.
- `tasks/README.md` — format taska i reguła wyboru następnego.

## Stack deklarowany

- Backend: Java 21, Spring Boot 4.1.1 przypięty w `pom.xml`, PostgreSQL, Flyway i Spring Data JPA; `ddl-auto=validate`.
- Frontend: React, TypeScript w trybie strict, Vite i npm; projektowany najpierw pod telefon (360 px).
- Testy: JUnit 5, AssertJ, Testcontainers z prawdziwym PostgreSQL zamiast H2, Vitest i React Testing Library.
- Hosting: Railway; jedna usługa Spring Boot serwująca zbudowany frontend oraz PostgreSQL. Wdrożenie z main przez Dockerfile.
- Pakiet główny: `pl.bankzartow`; docelowy podział według funkcji: `joke`, `post`, `schedule`, `auth`, `common`.

## Istniejąca implementacja

Minimalny szkielet backendu z epiku 0 — bez bazy, frontendu i logowania:

- `BankZartowApplication.java` — punkt wejścia oznaczony `@SpringBootApplication`.
- `common/TextNormalizer.java` — normalizuje poziome białe znaki, zachowując łamania linii istotne dla żartów i limeryków.
- `application.properties` — `server.port=${PORT:8080}`; wystawiony tylko actuator health.
- `pom.xml` — startery webmvc, actuator i test oraz failsafe-plugin rozdzielający `*Test` i `*IT`.

Zależności JPA, Flyway, PostgreSQL i Spring Security nie są jeszcze dodane do `pom.xml`.

## Testy i polecenia

- `common/TextNormalizerTest.java` — test jednostkowy bez Springa.
- `HealthEndpointIT.java` — test integracyjny uruchamiający kontekst na losowym porcie i sprawdzający `/actuator/health = UP`.
- `make test-fast` — `./mvnw -B test`, tylko testy jednostkowe.
- `make test` — `./mvnw -B verify`, także testy integracyjne przez failsafe.
- `make run` — jeszcze nie istnieje; planowany w T-005.

## CI

`.github/workflows/ci.yml` przy każdym PR i pushu do main uruchamia `make test` na Ubuntu z Temurin 21. Check nazywa się `make test`; konfiguracja zawiera `cancel-in-progress`.

Ochronę brancha main i auto-merge ustawia ręcznie właściciel zgodnie z `docs/CI.md`. Agenci nie mają dostępu do ustawień repozytorium ani sekretów.

## Stan realizacji

Epik 0 — szkielet:

- T-001 — done: szkielet backendu i Makefile.
- T-002 — done: CI na GitHub Actions.
- T-003 — todo: baza, Flyway i Testcontainers; zależy od T-002.
- T-004 — todo: szkielet frontendu; zależy od T-002.
- T-005 — todo: jedna usługa, make run i Dockerfile; zależy od T-003 i T-004.
- T-006 — todo: logowanie jednego użytkownika przez Spring Security.
- T-007 — todo: przygotowanie wdrożenia na Railway.

Wszystkie taski epiku 0 mają `manual_review: true`. Według analizy Claude Code kolejnym zadaniem jest T-003.

Dalsze epiki opisane w `SCOPE.md`, bez rozpisanych tasków:

- E1 — bank żartów: dodawanie, tagi, statusy, puenty i filtry.
- E2 — przygotowanie posta: szablony plansz, podgląd, eksport PNG 1080 × 1350 i przyciski AI.
- E3 — kolejka i wyniki: plan tygodnia oraz ranking udostępnień/zasięg × 1000.

Raport jest wynikiem analizy; nie stanowi potwierdzenia uruchomienia testów ani wdrożenia.
