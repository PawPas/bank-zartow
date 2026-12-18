# Wdrożenie i konfiguracja

Aplikacja jest publicznie dostępna i bez zalogowania nie pokazuje żadnych danych.
Jedyna metoda logowania to magic link wysyłany na adres e-mail właściciela
(decyzja D-ML5: logowanie hasłem usunięte w T-026). Dane konfiguracyjne pochodzą
wyłącznie ze zmiennych środowiskowych. W repozytorium nie ma żadnych sekretów.

## Zmienne środowiskowe

Pełna lista nazw jest w `.env.example`. Zmienne istotne dla logowania i uruchomienia:

| Zmienna | Opis |
| --- | --- |
| `SPRING_PROFILES_ACTIVE` | **Wymagane na Railway: `prod`.** Aktywuje walidator startowy, który odmawia uruchomienia bez kompletnej konfiguracji magic linku. |
| `APP_AUTH_EMAIL` | Jedyny dozwolony adres e-mail (porównanie po normalizacji: trim + małe litery). Wymagane w profilu `prod`. |
| `APP_PUBLIC_URL` | Baza absolutnego linku w mailu, np. `https://bank.example.com`. Wymagane w profilu `prod`. |
| `APP_MAIL_RESEND_API_KEY` | Klucz API Resend. Wymagane do otwarcia bramki magic linku. |
| `APP_MAIL_RESEND_SENDER` | Adres nadawcy. Wymagane do otwarcia bramki magic linku. |
| `APP_SESSION_COOKIE_SECURE` | `true` na produkcji (HTTPS), `false` dla lokalnego HTTP. |
| `APP_MAGIC_LINK_RATE_CLIENT_IP_SOURCE` | (opcjonalne, domyślnie `SOCKET`) Tryb rozpoznawania IP klienta dla limitera. Na Railway ustaw `X_REAL_IP` po wykonaniu kroku 6. |

Bez kompletnej konfiguracji w profilu `prod` aplikacja nie wystartuje — to celowe
(fail-closed), żeby produkcja nigdy nie działała z zamkniętą bramką logowania.

Na produkcji (Railway) zmienne ustawia właściciel w panelu usługi. Lokalnie
kopiujesz `.env.example` do `.env` i uzupełniasz wartości; `.env` jest w
`.gitignore` i nigdy nie trafia do repozytorium.

## Konfiguracja dostawcy e-mail (magic link)

Bramka magic linku wymaga czterech zmiennych: `APP_AUTH_EMAIL`, `APP_PUBLIC_URL`,
`APP_MAIL_RESEND_API_KEY` i `APP_MAIL_RESEND_SENDER`. Bez nich aplikacja nie
wystartuje w profilu `prod`.

### Kroki właściciela

1. **Utwórz konto w Resend** na [resend.com](https://resend.com). Plan Free daje
   3 000 e-maili miesięcznie i 100 dziennie — koszt 0 zł.

2. **Wygeneruj klucz API**: Resend Dashboard → Settings → API Keys → Create API Key.
   Klucz wygląda jak `re_xxxxxxxxx`. Skopiuj go od razu — pokazywany jest tylko raz.

3. **Ustal adres nadawcy**:
   - **Testowe wysyłanie (ograniczone)**: użyj `onboarding@resend.dev`. Uwaga:
     domena `resend.dev` może wysyłać tylko na adres e-mail przypisany do Twojego
     konta Resend (adres użyty podczas rejestracji). Próba wysłania na inny adres
     zwróci błąd 403 od dostawcy.
   - **Produkcyjne wysyłanie do dowolnego odbiorcy**: zweryfikuj własną domenę w
     Resend Dashboard → Domains i użyj adresu na tej domenie, np.
     `noreply@twojadomena.pl`.

4. **Ustaw zmienne na Railway** (panel usługi → Variables):

   | Zmienna | Wartość |
   | --- | --- |
   | `SPRING_PROFILES_ACTIVE` | `prod` |
   | `APP_MAIL_RESEND_API_KEY` | klucz API z kroku 2 |
   | `APP_MAIL_RESEND_SENDER` | adres nadawcy z kroku 3 |
   | `APP_AUTH_EMAIL` | Twój adres e-mail (jedyny dozwolony odbiorca) |
   | `APP_PUBLIC_URL` | publiczny URL aplikacji, np. `https://bank.example.com` |
   | `APP_SESSION_COOKIE_SECURE` | `true` |

5. **Zrestartuj usługę** na Railway — po restarcie bramka magic linku otworzy się
   i oba endpointy stają się aktywne.

6. **Aktywacja trybu `X_REAL_IP` i preflight proxy (gate właściciela — nie weryfikuje agent)**:

   Ustaw zmienną na Railway i zrestartuj:

   | Zmienna | Wartość |
   | --- | --- |
   | `APP_MAGIC_LINK_RATE_CLIENT_IP_SOURCE` | `X_REAL_IP` |

   Po restarcie wykonaj weryfikacje:

   - **Pełny przepływ**: wyślij żądanie magic linku → `202`, mail dostarczony, klik
     potwierdzający → `204`, sesja aktywna. Odpowiedź `202` poświadcza, że Railway
     edge przekazał dokładnie jeden prawidłowy adres IP w nagłówku `X-Real-IP` —
     w trybie `X_REAL_IP` brak lub nieprawidłowy nagłówek zamknął by bramkę
     odpowiedzią `429`.
   - **Fail-closed (wymaga bezpośredniego dostępu z pominięciem Railway proxy)**:
     wyślij żądanie magic linku bezpośrednio do backendu bez nagłówka `X-Real-IP`
     → oczekiwana odpowiedź `429`. Przez Railway proxy tego nie sprawdzisz — edge
     zawsze wstrzykuje nagłówek. Jeśli bezpośredni dostęp jest niedostępny,
     zachowanie fail-closed jest pokryte testami integracyjnymi (`MagicLinkRailwayIpIT`).

   Jeśli pełny przepływ kończy się `429`, Railway nie wstrzykuje prawidłowego nagłówka
   — wróć do wartości domyślnej `SOCKET` i nie wdrażaj trybu `X_REAL_IP`.

7. **Zweryfikuj** zgodnie z T-026 przed ogłoszeniem funkcji gotową.

### Rollback

**Wariant 1 (preferowany):** Przywróć konfigurację maila — ustaw `APP_MAIL_RESEND_API_KEY`
(lub `APP_AUTH_EMAIL`) z powrotem w Railway i zrestartuj. Po restarcie bramka otwiera się
i logowanie magic linkiem wraca.

**Wariant 2 (awaria mail):** Jeśli dostawca e-mail jest niedostępny, nie ma fallbacku
hasłowego — logowanie hasłem zostało usunięte (D-ML5). Jedyna ścieżka to naprawa
konfiguracji maila lub cofnięcie do poprzedniej wersji kodu.

**Wariant 3 (cofnięcie kodu):** Revert kodu jest ostatecznością. Migracja bazy
zostaje (`CONVENTIONS.md` zabrania usuwania migracji), a `ddl-auto=validate`
toleruje osieroconą tabelę `login_token` tylko przy spójnym cofnięciu encji.
Preferuj zawsze rollback przez zmienne środowiskowe lub naprawę konfiguracji maila.

Tokeny w tabeli to wyłącznie hashe o krótkim TTL — brak danych wymagających
czyszczenia przy rollbacku.

## Konfiguracja dostawcy AI (propozycje puent, T-012)

Adapter Anthropic jest domyślnie **wyłączony** (`app.post.anthropic.enabled=false`).
W tej konfiguracji funkcja działa na implementacji mock — żaden klucz API nie jest
wymagany, a aplikacja nie wykonuje żadnych wywołań do zewnętrznych dostawców.

Aktywację produkcyjną wykonuje wyłącznie właściciel po spełnieniu poniższej listy.
Implementacja (zaślepka HTTP, testy) nie wymaga aktywacji.

### Lista aktywacji produkcyjnej (właściciel — przed deployment z realnym dostawcą)

Wykonaj wszystkie kroki poniżej, zanim ustawisz `ANTHROPIC_API_KEY` na Railway:

1. **Plan Max aktywny i w dobrej kondycji**; minęło 7 dni od aktywacji (dotyczy
   nowych subskrybentów).
2. **Organizacja Console powiązana z planem Max**:
   `claude.ai > Settings > Billing > API credits`.
3. **Workspace z limitem $10/miesiąc** skonfigurowany w Console
   (`platform.claude.com/spending/spend-limits`).
4. **Klucz API workspace-scoped** (nie org-scoped) stworzony w workspace z limitem $10.
   Klucz org-scoped nie kieruje żądań do właściwego workspace — guard nie działa.
5. **Auto-reload potwierdzony jako WYŁĄCZONY** w Console.
6. **Model `claude-haiku-5-5` dostępny** w powiązanej organizacji.
7. **Etykieta DEMO usunięta lub zaktualizowana w UI**: plik `frontend/src/joke/JokeDetails.tsx`
   (~linia 533) zawiera badge `DEMO — Demonstracja, nie prawdziwe AI`. Przed aktywacją
   realnego dostawcy zaktualizuj lub usuń tę etykietę, aby UI uczciwie informowało użytkowników
   o trybie pracy.

### Aktywacja na Railway

Po wykonaniu listy powyżej ustaw zmienne w panelu Railway i zrestartuj usługę:

| Zmienna | Wartość |
| --- | --- |
| `ANTHROPIC_API_KEY` | klucz API workspace-scoped z kroku 4 |
| `SPRING_APPLICATION_JSON` (lub nadpisanie properties) | `{"app":{"post":{"anthropic":{"enabled":true}}}}` |

Bez `enabled=true` klucz jest ignorowany — adapter pozostaje wyłączony nawet przy
ustawionym `ANTHROPIC_API_KEY`. Z `enabled=true` i pustym/brakującym kluczem
aplikacja odmawia startu (fail-closed). Żaden automatyczny fallback na mock nie
nastąpi przy błędzie lub limicie — strumień kończy się błędem propagowanym do UI.

### Konfiguracja modelu per rola (opcjonalna)

Domyślnie writer używa `claude-opus-5-5`, pozostałe role (critic, doctor, analyzer) używają
`claude-haiku-5-5`. Wartości domyślne są ustawione w `application.properties` i nie wymagają
żadnej dodatkowej konfiguracji.

Aby zmienić model lub timeout dla konkretnej roli, użyj `SPRING_APPLICATION_JSON`:

```json
{
  "app": {
    "post": {
      "anthropic": {"enabled": true},
      "roles": {
        "writer":   {"provider": "anthropic", "model": "claude-opus-5-5",  "timeout": "60s"},
        "critic":   {"provider": "anthropic", "model": "claude-haiku-5-5", "timeout": "45s"},
        "doctor":   {"provider": "anthropic", "model": "claude-haiku-5-5", "timeout": "45s"},
        "analyzer": {"provider": "anthropic", "model": "claude-haiku-5-5", "timeout": "15s"}
      }
    }
  }
}
```

Lub jako osobne zmienne środowiskowe (Spring Boot akceptuje nazwy w formacie `APP_POST_ROLES_WRITER_MODEL`):

| Właściwość | Domyślna wartość |
| --- | --- |
| `app.post.roles.writer.provider` | `anthropic` |
| `app.post.roles.writer.model` | `claude-opus-5-5` |
| `app.post.roles.writer.timeout` | `60s` |
| `app.post.roles.critic.model` | `claude-haiku-5-5` |
| `app.post.roles.critic.timeout` | `45s` |
| `app.post.roles.doctor.model` | `claude-haiku-5-5` |
| `app.post.roles.doctor.timeout` | `45s` |
| `app.post.roles.analyzer.model` | `claude-haiku-5-5` |
| `app.post.roles.analyzer.timeout` | `15s` |

Każda włączona rola musi mieć wpis cennika (`app.post.llm-pricing.prices.<model>.*`).
Nieznany dostawca lub brak ceny dla włączonej roli zatrzymuje start aplikacji (fail-closed).

### Limit planu Free i jego wyczerpanie

Plan Free Resend nie wchodzi automatycznie w plan płatny. Po wyczerpaniu limitu
3 000 e-maili w miesiącu wysyłka kończy się błędem dostawcy — aplikacja loguje
ostrzeżenie, ale nie crasha. Użytkownik nie może się zalogować do czasu odnowienia
limitu lub przejścia na plan płatny (decyzja właściciela). Brak fallbacku hasłowego.
