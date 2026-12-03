---
id: T-026
epic: E-ML
title: Produkcyjne włączenie magic linku — usunięcie logowania hasłem (D-ML5)
status: blocked
depends_on: [T-023, T-024, T-025]
manual_review: true
---

## Cel
Domknięcie epiku: magic link działa pod publicznym adresem, dokumentacja kompletna,
logowanie hasłem usunięte zgodnie z decyzją D-ML5.

## Zakres (zrealizowany)
- Decyzja D-ML5 (usunięcie logowania hasłem): zrealizowana
  - endpoint `POST /api/auth/login` usunięty z `SecurityConfig`
  - `AuthProperties` wyczyszczone do pustego stub; `@EnableConfigurationProperties`
    usunięte z `BankZartowApplication`
  - formularz hasła usunięty z frontendu (`LoginScreen.tsx`, `client.ts`)
  - `MagicLinkConfirmController` używa `magicLinkProperties.email()` jako principalu
  - `MagicLinkProductionStartupValidator` (@Profile("prod")): odmawia startu gdy
    brakuje kompletnej konfiguracji magic linku (fail-closed, D-ML5)
- `docs/DEPLOY.md`: zaktualizowany — zmienne, kolejność kroków, rollback bez hasła
- `docs/EPIC-MAGIC-LINK.md`: zaktualizowany — D-ML5 rozstrzygnięty, brak fallbacku
- Fixtures testowe przepisane na magic link (AuthIT, SessionCookieSecureIT,
  JokeIT, JokeDetailIT, MissingCredentialsStartupIT, AuthPropertiesTest i inne)
- `.env.example` zaktualizowany (usunięto APP_AUTH_PASSWORD_HASH)

## Poza zakresem
- ustawianie zmiennych na Railway (właściciel); naprawa niezależnych problemów
  wdrożenia

## Kryteria akceptacji
- [ ] po krokach z `docs/DEPLOY.md` logowanie magic linkiem działa pod adresem
      Railway (potwierdza właściciel — live acceptance)
- [x] bez zalogowania publiczny adres nadal nie pokazuje żadnych danych
- [x] repo nie zawiera wartości sekretów
- [x] logowanie hasłem usunięte z backendu i frontendu (D-ML5)
- [x] start w profilu `prod` bez kompletnej konfiguracji magic linku kończy się
      błędem (fail-closed)
- [x] `docs/DEPLOY.md` opisuje rollback bez obietnicy powrotu do hasła
- [x] `make test` zielony: 141 IT + 118 unit + 95 frontend

## Testy
- MissingCredentialsStartupIT: start prod bez każdego z 4 wymaganych pól → błąd;
  start z kompletem → OK
- AuthIT: magic link autentykuje; POST /api/auth/login już nie autentykuje (D-ML5)
- MagicLinkProfileGuardIT, AuthPropertiesTest: walidator prod, gate prereqs

## Blokada
Pozostała jedna blokada: live acceptance na Railway (wykonuje właściciel).
Kroki: wdrożyć PR na Railway z `SPRING_PROFILES_ACTIVE=prod` i kompletną
konfiguracją Resend, zalogować się magic linkiem pod publicznym adresem,
potwierdzić że hasło nie autentykuje. Merge po pozytywnej weryfikacji.
