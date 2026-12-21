---
id: T-109
epic: E-RT
title: "Odporne wznawianie generowania puent (reconnect + visibility + persist)"
status: todo
depends_on: []
manual_review: true
---

## Cel
Gdy telefon usypia ekran lub przeglądarka zawiesza kartę w tle, klient
traci połączenie SSE i pokazuje terminalny „Błąd sieci. Spróbuj ponownie.”
mimo że generacja NADAL trwa na serwerze (T-068 — backend przeżywa
rozłączenie klienta, `reconstructFromDb` umie odtworzyć stan po
`generationId`). Problem jest wyłącznie po stronie klienta.

## Kontekst
`streamAlternateEndings` (`frontend/src/api/client.ts`) to jedno długie
połączenie przez `fetch()` + `ReadableStream`, jawnie bez auto-reconnect
(komentarz w kodzie: „bounded: no auto-reconnect happens after the
server closes the connection”). Błąd sieciowy w `reader.read()` trafia
do ogólnego catch w `JokeDetails.tsx` i kończy stream statusem `error`
bez żadnej próby ponowienia.

## Zakres

### 1. Auto-reconnect do tego samego `generationId`
- Gdy `streamAlternateEndings` rzuci błędem INNYM niż `AbortError`,
  `UnauthorizedError` lub `NotFoundError` (czyli: transient network
  failure), zamiast od razu ustawiać `streamStatus="error"`, spróbuj
  ponownie podłączyć się do TEGO SAMEGO `generationId` (serwer już to
  obsługuje — `reconstructFromDb` odtwarza propozycje + status joba).
- Backoff: np. 3 próby z rosnącym odstępem (np. 1s, 3s, 8s) zanim
  pokażesz terminalny błąd. Każda próba loguje się w stanie (np.
  `streamStatus="reconnecting"`) z widoczną dla użytkownika informacją
  „Wznawianie połączenia…” zamiast milczenia lub twardego błędu.
- Jeśli serwer podczas reconnecta zwróci że `GenerationJob` ma status
  `COMPLETED`/`FAILED` — zachowaj się jak dziś przy normalnym
  zakończeniu/błędzie (bez dalszych prób).
- Epoka (`streamEpoch`) musi nadal chronić przed race conditions między
  próbami reconnect a zmianą żartu/nową generacją/odmontowaniem — każda
  próba reconnect sprawdza epokę przed zastosowaniem wyniku.

### 2. Nasłuch `visibilitychange`
- Gdy dokument wraca do `visible` (użytkownik odblokował telefon, wrócił
  do karty) PODCZAS aktywnego streamu (`streamStatus` in
  `"streaming"|"reconnecting"|"error"` z aktywnym `generationId`),
  proaktywnie wywołaj reconnect od razu, zamiast czekać na kolejny błąd
  w locie lub bierny stan error.
- Nie wywołuj reconnect gdy stream jest `"idle"|"done"` — tylko gdy jest
  coś do wznowienia.

### 3. Przetrwanie przeładowania/powrotu do aplikacji
- Zapisz bieżący `generationId` (+ `jokeId`) w `sessionStorage` przy
  starcie generacji; usuń przy `onEnd`/błędzie terminalnym/anulowaniu
  przez użytkownika.
- Przy montowaniu `JokeDetails` dla danego `jokeId`, jeśli w
  `sessionStorage` jest zapisany pasujący `generationId` BEZ wpisu o
  zakończeniu — automatycznie podłącz się do streamu tej generacji
  zamiast pokazywać pusty stan `idle` (użytkownik wraca i widzi że
  generowanie nadal trwa / już się zakończyło, zamiast tracić kontekst).
- `sessionStorage`, nie `localStorage` — zakres per-karta, zanika po
  zamknięciu karty (świadoma decyzja, mniejszy zakres niż trwałe
  śledzenie między sesjami).

## Poza zakresem
- Zmiana modelu z SSE na polling (opcja #4 z wcześniejszej dyskusji) —
  osobna, większa decyzja architektoniczna, nie teraz.
- Zmiana czasu trwania samej generacji (optymalizacja pipeline'u).
- Powiadomienia push po zakończeniu generacji w tle.

## Kryteria akceptacji
- [ ] Błąd sieciowy w trakcie streamu uruchamia auto-reconnect (do 3
      prób z backoff) do tego samego `generationId`, zamiast od razu
      terminalnego błędu.
- [ ] Udany reconnect kontynuuje listę propozycji bez duplikatów i bez
      utraty już pokazanych (replay przez `reconstructFromDb` zwraca
      kompletny stan, klient scala/dedupe po `resultId` jak dziś w
      `onProposal`).
- [ ] Po wyczerpaniu prób pokazywany jest błąd z opcją „Spróbuj
      ponownie” która POWTARZA reconnect do tego `generationId` (nie
      zaczyna nowej generacji od zera).
- [ ] Powrót widoczności karty podczas aktywnego/błędnego streamu
      wywołuje natychmiastowy reconnect.
- [ ] Zamknięcie i ponowne otwarcie tej samej karty żartu (ten sam
      `jokeId`) z generacją wciąż trwającą na serwerze automatycznie
      podłącza się do niej zamiast pokazywać pusty stan.
- [ ] Zakończona/nieistniejąca generacja w `sessionStorage` nie powoduje
      pętli prób podłączenia — czyszczona po zakończeniu.
- [ ] Zmiana żartu lub ręczne anulowanie streamu NIE wywołuje reconnect
      (epoka/`streamEpoch` chroni przed tym).

## Testy
Vitest + Testing Library: mock `streamAlternateEndings` rzucający
network error N razy z rzędu (sprawdź liczbę prób i backoff), reconnect
po `visibilitychange`, odczyt/zapis/czyszczenie `sessionStorage`,
dedup propozycji po reconnect, brak reconnect po zmianie żartu/anulowaniu,
brak reconnect dla generacji już zakończonej w storage.
