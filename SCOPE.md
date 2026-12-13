# SCOPE: Bank żartów (pilot)

Status: **do zatwierdzenia** (bramka 1)
Wersja: 0.6, 2026-12-13 (dodano epik E-AR wg briefu właściciela `docs/bank-zartow-brief-v1.1-single-user.txt`, zweryfikowanego wobec kodu przez niezależną analizę Opusa; decyzje D-AR-1..6 podjęte przez właściciela 2026-12-13, zapis wykonany mechanicznie na jego zlecenie)
Wersja poprzednia: 0.5, 2026-11-28 (dodano epik E-ML wg zaakceptowanej propozycji `docs/MAGIC-LINK-SCOPE-PROPOSAL.md`; decyzja właściciela D-ML1 z 2026-11-28, zapis wykonany mechanicznie na jego zlecenie)
Wersja poprzednia: 0.4, 2026-11-02 (dodano epik E-RX jako rozszerzenie E2, autoryzowane przez właściciela)

## 1. Cel

Narzędzie dla jednej osoby do prowadzenia humorystycznych postów na Instagramie: zapisywanie pomysłów na żarty, przerabianie ich na gotowe plansze i sprawdzanie, które rodzaje humoru odbiorcy najchętniej udostępniają.

Drugi cel pilota: przetestować zautomatyzowany workflow (planista, programista, reviewer, koordynator) na małym, zamkniętym projekcie.

## 2. Użytkownik i sposób użycia

Jeden użytkownik, głównie na telefonie (przeglądarka), czasem na komputerze.

Typowy obieg: żart wpada do głowy i jest zapisywany na telefonie. W weekend użytkownik wybiera kilka najlepszych, dopracowuje puenty i eksportuje plansze. Publikuje ręcznie. Po publikacji dopisuje wyniki, które zostają przy konkretnym żarcie.

## 3. Stack i założenia techniczne

- Backend: Java, Spring Boot, PostgreSQL, migracje Flyway
- Frontend: React, układ projektowany najpierw pod telefon
- Baza lokalnie w Docker Compose, testy integracyjne na Testcontainers
- Hosting: Railway, jedna usługa aplikacji (Spring Boot serwuje zbudowany frontend React) plus usługa PostgreSQL
- Wdrożenie automatyczne z gałęzi `main` przez integrację Railway z GitHubem, obraz budowany z `Dockerfile` w repo
- Sekrety (hasło, klucz AI, dane bazy) wyłącznie w zmiennych środowiskowych Railway
- Dostęp chroniony logowaniem jednego użytkownika (Spring Security)
- Komendy wspólne dla ludzi i agentów: `make run`, `make test`, `make test-fast`

## 4. Epiki

### Epik 0: Szkielet projektu

Zakres:
- repozytorium z backendem i frontendem, Docker Compose z bazą
- `make run`, `make test` (pełny zestaw), `make test-fast` (tylko jednostkowe)
- po jednym przykładowym teście backendu, frontendu i integracyjnym
- plik `CONVENTIONS.md`: struktura pakietów, nazewnictwo, styl testów, zasady migracji
- `Dockerfile`, endpoint healthcheck, logowanie jednego użytkownika
- pierwsze wdrożenie na Railway (konfigurację projektu i zmienne ustawia właściciel)

Kryteria akceptacji:
- na czystym komputerze z Dockerem `make run` uruchamia aplikację z pustą stroną startową
- `make test` przechodzi na zielono
- aplikacja odpowiada pod publicznym adresem Railway i bez zalogowania nie pokazuje żadnych danych
- nieudane wdrożenie (czerwony healthcheck) nie zastępuje działającej wersji
- epik przeglądany ręcznie przez właściciela (wyjątek od automatycznego merge)

### Epik 1: Bank żartów

Zakres:
- szybkie dodawanie żartu z telefonu (minimum: sama treść)
- tagi, np. absurd, gry słowne, limeryk (dowolne, tworzone przez użytkownika)
- statusy: pomysł, do poprawy, gotowy, opublikowany
- zapis alternatywnych puent do jednego żartu, z oznaczeniem wybranej
- lista z filtrowaniem po tagu i statusie, edycja i usuwanie
- opcjonalne ręczne oznaczenie granicy między wstępem a oryginalną puentą przez
  zaznaczenie końcowego fragmentu w widoku szczegółów żartu (JokeDetails);
  bez automatycznego cięcia i bez AI; szybkie dodawanie pozostaje ważne bez podziału

Kryteria akceptacji:
- dodanie żartu z telefonu wymaga najwyżej dwóch dotknięć poza wpisaniem treści
- żart może mieć wiele tagów i wiele puent, dokładnie jedna puenta jest wybrana
- filtry po tagu i statusie działają łącznie
- dane przetrwają restart aplikacji
- gdy podział jest ustawiony, widok szczegółów żartu pokazuje podgląd wstępu z
  wybraną alternatywną puentą; `joke.content` nie jest modyfikowany; brak podziału
  nie blokuje żadnej dotychczasowej funkcji

Doprecyzowanie (zatwierdzone przez właściciela 2026-11-02; nie zmienia powyższych kryteriów, tylko je uszczegóławia):
- Treść żartu to kompletny oryginał. Puenty alternatywne są opcjonalne i nigdy nie nadpisują oryginału.
- „Dokładnie jedna wybrana” obowiązuje po dodaniu (pierwsza dodana alternatywa zostaje wybrana automatycznie) i po zwykłym wyborze; usunięcie wybranej jest jedynym wyjątkiem — patrz niżej. Żart bez alternatyw ma zero puent (brak wybranej), a oryginał pozostaje nienaruszony.
- Usunięcie wybranej puenty, gdy istnieją inne, po prostu czyści wybór — bez wymogu wskazania zastępczej; zero wybranych jest dopuszczalnym stanem, dopóki istnieją alternatywy (zmiana zatwierdzona przez właściciela 2026-12-12, zastępuje poprzedni wymóg jawnej zastępczej/odrzucenia). Usunięcie ostatniej alternatywy pozostawia zero alternatyw.
- Statusy to cztery wartości (`pomysl`, `do_poprawy`, `gotowy`, `opublikowany`) z dowolnymi przejściami; „opublikowany” można ustawić również ręcznie.
- Projekt E1 opisuje `docs/EPIC-1.md`; realizują go taski T-013..T-019 (wszystkie `manual_review: true`).

### Epik 2: Przygotowanie posta

Zakres:
- dwa szablony: pojedyncza plansza oraz karuzela "wprowadzenie → puenta"
- podgląd na żywo i edycja tekstu na planszy
- eksport do plików graficznych gotowych do publikacji
- przycisk AI: "skróć wprowadzenie" oraz "zaproponuj 3 inne puenty", zawsze z zachowaniem oryginału

Kryteria akceptacji:
- eksport tworzy pliki PNG 1080 × 1350 px (pion 4:5), karuzela jako osobne pliki w kolejności
- plansza: jasne tło, ciemny tekst w jednym kroju wyrównany do lewej, podpis profilu na dole; w karuzeli numer slajdu, strzałka na pierwszym slajdzie i puenta większym pismem
- tekst nie wychodzi poza planszę, zbyt długi jest zmniejszany lub sygnalizowany
- propozycje AI trafiają do alternatywnych puent, nic nie jest nadpisywane bez decyzji użytkownika
- w testach wywołania AI są zamockowane, klucz API jest poza repozytorium
- wygląd plansz zatwierdza właściciel na podstawie przykładowych eksportów (punkt kontrolny wysyłany na telefon)

### Epik 3: Kolejka i wyniki

Zakres:
- prosty plan tygodnia: przypisanie daty do gotowego żartu
- oznaczenie publikacji i zapis linku do posta
- ręczne wpisanie zasięgu, udostępnień i zapisów, np. po 48 godzinach
- ranking żartów i tagów według udostępnień na 1000 odbiorców

Kryteria akceptacji:
- żart ze statusem "gotowy" można przypisać do dnia, widok tygodnia pokazuje plan
- oznaczenie publikacji zmienia status na "opublikowany"
- ranking liczy udostępnienia / zasięg × 1000 i pomija posty bez wpisanego zasięgu
- ranking dostępny per żart i per tag

### Epik E-RX: Reaktywne propozycje puent (rozszerzenie E2)

Rozszerzenie funkcji AI z epiku 2 („zaproponuj 3 inne puenty”): propozycje puent są strumieniowane do edytora na żywo. Epik jest też ćwiczeniem stosu reaktywnego na zamkniętym fragmencie.

Zakres:
- aplikacja pozostaje w modelu Spring MVC; reaktywne są wyłącznie: orkiestracja generowania (Reactor `Mono`/`Flux`), klient HTTP do dostawcy (`WebClient`) i strumieniowanie do przeglądarki (SSE)
- niezależny od dostawcy port generowania propozycji oraz implementacja mock, na której działają testy i tryb lokalny bez realnego dostawcy
- endpoint SSE strumieniujący kolejne propozycje; UI widoku szczegółów żartu (JokeDetails) pokazuje je stopniowo i pozwala ręcznie zapisać wybrane jako alternatywne puenty
- reguły: limit liczby i długości propozycji, timeout, anulowanie przy rozłączeniu, zgłaszanie błędów; wyczerpanie limitu lub błąd kończy strumień błędem
- dostawca AI pozostaje do wskazania (patrz D3); przed podłączeniem realnego dostawcy wymagany jest spike techniczno-prawny i decyzja go/no-go

Poza zakresem:
- migracja całego serwera na WebFlux oraz dostęp do bazy przez R2DBC (utrwalanie pozostaje na JPA)
- automatyczne przełączanie na płatną ścieżkę lub innego dostawcę przy błędzie albo wyczerpaniu limitu
- nadpisywanie oryginalnej lub wybranej puenty; propozycje zapisuje wyłącznie użytkownik ręcznie
- zakładanie bez potwierdzenia, że dana subskrypcja, SDK lub hostowany dostęp dostawcy są dopuszczalne; rozstrzyga to spike, domyślnie fail-closed

Kryteria akceptacji:
- propozycje docierają do widoku szczegółów żartu (JokeDetails) stopniowo przez SSE, a nie dopiero po zakończeniu generowania
- rozłączenie klienta anuluje generowanie; timeout i błąd są zgłaszane, nie przemilczane
- oryginalna i wybrana puenta pozostają nienaruszone; zapis propozycji następuje tylko na decyzję użytkownika
- testy obejmują anulowanie, timeout, limity i błędy, a ścieżka testowa jest niezależna od realnego dostawcy (mock/zaślepka)
- realny adapter dostawcy powstaje dopiero po rekomendacji `go` ze spike'u i osobnym zatwierdzeniu właściciela; brak automatycznego fallbacku na płatne API

### Epik E-ML: logowanie magic linkiem (rozszerzenie decyzji D2)

Logowanie jedynego użytkownika bez hasła na telefonie: formularz z adresem e-mail,
mail z jednorazowym linkiem, jawne potwierdzenie i ta sama sesja co przy logowaniu
hasłem. Projekt epiku opisuje `docs/EPIC-MAGIC-LINK.md`; realizują go taski
T-020..T-026 (wszystkie `manual_review: true`).

Zakres:
- nadal jedno konto i jeden skonfigurowany adres e-mail (zmienna środowiskowa), bez
  rejestracji i bez wielu użytkowników
- jednorazowy, wygasający token przechowywany wyłącznie jako hash; otwarcie linku
  (GET) nie zużywa tokenu, zużywa go dopiero jawne potwierdzenie (POST), atomowo
  także w wyścigu
- ograniczona pula aktywnych tokenów; żądania anonimowe nie unieważniają wydanego
  ważnego linku (ochrona przed denial-of-login)
- po potwierdzeniu istniejący mechanizm sesji i CSRF, z ochroną przed session fixation
- rate limiting żądań i potwierdzeń bez trwałej blokady właściciela
- port wysyłki maila z implementacją mock dla testów i pracy lokalnej; realny
  dostawca dopiero po osobnej decyzji właściciela
- fail-closed: wspólna, domyślnie zamknięta bramka obu endpointów; bez pełnej
  gotowości (adres, publiczny URL, a w produkcji realna wysyłka i limiter)
  funkcja — łącznie z potwierdzaniem — jest wyłączona, a aplikacja działa jak
  dotąd; mock wysyłki nigdy nie działa w konfiguracji produkcyjnej

Poza zakresem:
- rejestracja, wielu użytkowników, role (§5 bez zmian)
- wybór i konfiguracja dostawcy e-mail, zakładanie kont/domen, koszty — jawne decyzje
  właściciela
- usunięcie logowania hasłem lub osłabienie fail-closed startu aplikacji — osobna
  decyzja właściciela podejmowana dopiero po działającym magic linku na produkcji
- naprawa obecnego stanu wdrożenia Railway (niezależna od epiku)
- trwałe sesje w bazie, „zapamiętaj mnie", SMS, TOTP

Kryteria akceptacji:
- logowanie magic linkiem tworzy tę samą sesję co logowanie hasłem; token jest
  jednorazowy, ograniczony czasowo, a w bazie istnieje wyłącznie jego hash
- otwarcie linku bez potwierdzenia nie zużywa tokenu; dwa równoległe potwierdzenia
  tego samego tokenu dają dokładnie jedną sesję
- odpowiedź na żądanie linku nie zdradza, czy podany adres jest dozwolony
- anonimowe żądania nie unieważniają wydanego ważnego linku ani nie blokują
  logowania hasłem; limity wygasają samoczynnie
- bez pełnej gotowości oba endpointy funkcji są wyłączone (także potwierdzanie,
  również przy istniejącym ważnym tokenie), a mock wysyłki nie istnieje
  w konfiguracji produkcyjnej (potwierdzone testami)
- realny dostawca e-mail podłączany wyłącznie po decyzji właściciela; testy działają
  na mocku, sekrety poza repozytorium

### Epik E-AR: Arena humoru, trwały katalog kandydatów i personalizacja (single-user)

Rozbudowa Banku żartów o trwały, oceniany katalog kandydatów (snapshoty wstęp+puenta,
AI i ręczne), prywatną Arenę porównań parami (MVP: tylko `ARENA_JOKES`, pełne żarty) i
indywidualny ranking Elo. Oparte na `docs/bank-zartow-brief-v1.1-single-user.txt`
(brief właściciela) i jego weryfikacji wobec realnego kodu. Realizują go taski
T-037..T-050 (wszystkie `manual_review: true` poza T-041, T-045, T-047, T-048, T-050).

Decyzje właściciela obowiązujące ten epik:
- D-AR-1: `owner_user_id` = `Principal.getName()` (e-mail magic-link), bez nowego systemu
  wieloużytkownikowego.
- D-AR-2: MVP = tylko tryb `ARENA_JOKES` (pełne żarty); `ARENA_PUNCHLINES` poza zakresem
  Etapu 1, model danych pozostaje na niego gotowy.
- D-AR-3: `language` = stała `"pl"`.
- D-AR-4: brak cofania/korekty głosu w MVP.
- D-AR-5: retencja niewybranych propozycji — do ustalenia przed T-049, nie blokuje T-037..T-048.
- D-AR-6: Arena jako osobna zakładka w nawigacji.

Epik E-AR jest niezależny od E0-E3/E-RX/E-ML (inna przestrzeń numeracji, inny obszar
kodu — nowe tabele `joke_candidate`/`joke_comparison`/`user_joke_rating`, nowy moduł
`arena`), ale zależy od istniejącego modelu `joke`/`punchline` i pipeline'u generowania
(moduł `post`) jako źródła propozycji AI. Etap 2 (personalizacja Writera, profil
humorystyczny, E5-E7 briefu) i Etap 3 (platforma ogólnopolska, E8-E11 briefu) są poza
zakresem obecnego planowania.

## 5. Poza zakresem

- wielu użytkowników, role, rejestracja
- automatyczna publikacja na Instagramie
- pobieranie statystyk z API Instagrama
- aplikacja natywna na telefon
- środowisko staging, własna domena
- generowanie żartów od zera przez AI

## 6. Kolejność

Epik 0 → 1 → 2 → 3. Po epikach 1 i 2 narzędzie jest już użyteczne, epik 3 domyka obieg od pomysłu do oceny publikacji.

Epik E-RX rozszerza E2 i wchodzi dopiero po nim. Wyjątkiem są dwa taski, które są niezależne od dostawcy i od modelu danych i mogą ruszyć wcześniej, równolegle do bieżących prac: spike techniczno-prawny (go/no-go) oraz reaktywny rdzeń na implementacji mock. Pozostałe taski E-RX czekają na brakujące przesłanki: endpoint na model żartu z E1, UI na edytor z E2, a realny adapter na decyzję `go` i zgodę właściciela. Dopisanie tych tasków nie autoryzuje rozpoczęcia implementacji E1 ani E2 — kolejność epików pozostaje bez zmian. Spike nie zależy od działającego wdrożenia na Railway.

Epik E-ML jest niezależny od epików produktowych (E1–E3, E-RX): dotyczy pakietu
`auth` i ekranu logowania, nie modelu żartów ani edytora. Może być realizowany
równolegle z bieżącymi pracami bez zmiany kolejności epików produktowych.
Kolejność wewnątrz epiku: T-020, następnie T-021 i T-022 równolegle, potem T-023
i T-024, T-025 po wyborze dostawcy e-mail, T-026 na końcu — po zielonym realnym
wdrożeniu i decyzjach właściciela. Dopisanie tasków E-ML nie autoryzuje żadnych
zmian w pozostałych epikach.

Epik E-AR jest niezależny od epików produktowych (E1–E3, E-RX, E-ML): nowe tabele
i nowy moduł `arena`, zależny tylko od istniejącego modelu `joke`/`punchline` i
pipeline'u generowania (`post`). Kolejność wewnątrz epiku: T-037 najpierw (model
kandydata), potem równolegle T-038/T-039 (persystencja) i T-040/T-041 (model
historii + Elo), następnie T-042/T-043 (zapis głosu + replay), potem T-044 (dobór
par) i T-045 (odczyt rankingu), na końcu T-046/T-047 (UI), T-048 (telemetria),
T-049 (retencja — wymaga D-AR-5) i T-050 (domknięcie testów regresji). Dopisanie
tasków E-AR nie autoryzuje żadnych zmian w pozostałych epikach.

## 7. Decyzje do podjęcia przy zatwierdzeniu

- **D1. Format plansz.** Rozstrzygnięte: 1080 × 1350 px (pion 4:5).
- **D2. Logowanie.** Rozstrzygnięte z rozszerzeniem: jedno konto z hasłem ustawianym
  w zmiennych środowiskowych (bez zmian) oraz — po wdrożeniu epiku E-ML — dodatkowe
  logowanie magic linkiem na jeden skonfigurowany adres e-mail właściciela, domyślnie
  wyłączone do czasu pełnej konfiguracji produkcyjnej. Los logowania hasłem po
  działającym magic linku to osobna decyzja właściciela (D-ML5 w
  `docs/EPIC-MAGIC-LINK.md`); do jej podjęcia hasło i fail-closed start pozostają
  bez zmian.
- **D3. Dostawca AI dla przycisku w edytorze.** Do wskazania, wraz z miesięcznym limitem kosztu.
- **D4. Wygląd szablonów.** Rozstrzygnięte: jasne tło, jeden krój pisma, bez grafik i bez wariantu ciemnego w pilocie.

## 8. Zasady dla agentów

- Ten plik i kryteria akceptacji zmienia wyłącznie właściciel.
- Jeśli task wymaga czegoś z sekcji 5 albo sprzecznego z kryteriami, agent przerywa pracę i zgłasza wyjątek.
- Każdy task kończy się zielonym `make test`.
- Agenci nie mają dostępu do konta Railway ani do sekretów. Wdrożenie następuje wyłącznie przez merge do `main`.
- Każda zmiana schematu bazy to nowa migracja Flyway. Istniejących migracji się nie edytuje.
