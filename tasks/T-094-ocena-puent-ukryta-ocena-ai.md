---
id: T-094
epic: E-RT
title: Ocena puent przez użytkownika z ukrytą oceną AI
status: todo
depends_on: []
manual_review: true
---

## Cel
Właściciel ocenia puentę w skali 1–5. Po zapisie widzi wynik Critica dla
tej konkretnej propozycji. Raport zachowuje pierwszą ocenę sprzed odsłonięcia
także po korekcie. Zachowujemy ranking i odsłanianie każdej puenty osobno.
To pomiar z ukrytą wartością liczbową. Kolejność listy może sugerować ranking.

## Zakres

### 1. Wynik Critica dla konkretnego wystąpienia puenty
- `AlternateEnding` dostaje `Double compositeScore`. Konstruktor z samym
  tekstem ustawia `null`. Zarówno `classic`, jak i `wide` przekazują wynik
  `CriticRole.CriticReview.composite()` wyliczony w Javie dla wybranego tekstu.
  Po poprawce Doctora obowiązuje ponowna recenzja wybranego wariantu.
  Gdy Critic jest wyłączony lub działa mock, wynik to `null`. Zero jest oceną.
- Zachować deduplikację w `CandidateWriteService.saveOrFind`. Jeden
  `candidateId` może wrócić w kilku generacjach, także dla różnych żartów.
  Wartość AI przypisać do wystąpienia w generacji. Nie nadpisywać wspólnego
  kandydata ani jego pierwotnego `source_joke_id`.
- Nowa migracja Flyway. Dla każdej zapisanej propozycji końcowej utrwalić
  w `generation_result` identyfikator `id` (UUID, w API `resultId`), `generation_id`,
  pozycję w rankingu (od 0 jak w T-061), `candidate_id`, `owner_user_id`,
  tryb pipeline’u, model i wersję promptu Critica (jeżeli użyty) oraz
  `ai_composite_score` (0–10 lub NULL). Unikalność `(generation_id, position)`.
  Rekord nie przechowuje treści. Zwykła generacja nie wymaga eksperymentu A/B.
- Zapis wykonać raz w zadaniu w tle przed emisją, także bez subskrybenta.
  SSE `proposal` przekazuje tylko `{text, candidateId, resultId}`. Obie
  ścieżki odtworzenia (z pamięci i z bazy) zachowują kolejność i identyfikatory.
  W bazie odczytywać po wystąpieniach, w tym przy ponownym użyciu kandydata.
  Dla historycznych generacji bez wystąpień zachować dotychczasowy odczyt
  z `resultId: null`. Błąd zapisu nie przerywa prezentacji tekstu.
  Przy braku kandydata oba ID są puste, przy braku wystąpienia pusty jest
  `resultId`. Takich pozycji nie można ocenić.

### 2. Ocena użytkownika i odsłonięcie wyniku
- `POST /api/jokes/{jokeId}/candidates/{candidateId}/rating`, przykładowe
  body `{"score":4,"resultId":"6cd31397-380a-48a6-8584-eba681d0510b"}`.
  Liczba całkowita 1–5. Poza zakresem zwrócić 422 z `ProblemDetail`.
  Wynik AI i właściciel pochodzą wyłącznie z serwera.
- Zweryfikować łańcuch właściciel → żart → `generation_job` → wystąpienie
  → aktywny kandydat. Żart ustalić przez zadanie generacji. Sprawdzić również
  właściciela i zgodność ścieżki żartu przy podłączeniu do SSE.
  Dla cudzego, usuniętego, zarchiwizowanego albo niepasującego zasobu
  zwrócić 404 bez zapisu i bez ujawnienia oceny.
- `joke_candidate_rating` ma `id`, `candidate_id`, `owner_user_id`,
  `first_result_id`, `first_user_score`, `result_id`, `user_score`,
  `created_at` i `updated_at` (UTC). Oba pola ocen mają typ smallint
  i CHECK 1–5. Unikalność `(candidate_id, owner_user_id)`. Obydwa odwołania
  do wyniku wskazują trwałe, niezmienne metadane `generation_result`.
  Powiązanie z kandydatem jest logiczne, żeby nie blokować retencji.
- Atomowy upsert w transakcji z weryfikacją aktywności pod blokadą
  kandydata jak w Arenie. Pierwszy zapis ustala jednocześnie pierwszą
  i bieżącą ocenę oraz ich wystąpienia. Ponowienie tego samego żądania
  nie tworzy duplikatu. Korekta zmienia tylko bieżącą ocenę, jej wystąpienie
  i `updated_at`. Nigdy nie zastępuje pierwszego głosu ani `created_at`.
- Dopiero po udanym zapisie POST zwraca 200 i
  `{candidateId, resultId, userScore, aiScore}` dla zgłoszonego wystąpienia.
  `aiScore` może być `null`. Żadne API nie zwraca punktów dla nieocenionego
  wystąpienia. SSE (również replay), szczegóły żartu i błędy nigdy ich
  nie zawierają. Nie serializować wewnętrznego `AlternateEnding` jako DTO.

### 3. Surowy raport właściciela
- `GET /api/jokes/candidates/rating-report` zwraca wiersz na ocenionego
  kandydata zalogowanego właściciela. Zachować pola
  `{candidateId, userScore, aiScore, createdAt}` i dodać `updatedAt`,
  `resultId`, `generationId`, `position`, `mode`, `criticModel`,
  `criticPromptVersion`. Oceny i metadane bieżące pochodzą z tego samego
  wystąpienia. Pole `first` zawiera taki sam zestaw ocen i metadanych
  dla pierwszego zapisu. Do analizy pierwszej reakcji służy `first`.
- Raport nie zawiera treści żartu ani identyfikatora właściciela. Po retencji
  zachować pary ocen bez tekstu. Odczyt nie może wymagać istniejącego
  `joke_candidate`. Ocena nie zapisuje puenty do Banku, nie zmienia Elo
  ani czasu przechowywania treści.

## Poza zakresem
- UI (T-095), zmiana kolejności lub selekcji, dodatkowe wywołania LLM.
- Normalizacja skal, agregacja, automatyczne dostrajanie i zmiana `make eval`.

## Kryteria akceptacji
- [ ] Oba tryby zapisują wynik końcowego tekstu, w tym po Doctorze.
      Mock i wyłączony Critic dają NULL. Wynik 0 pozostaje zerem.
- [ ] Jeden kandydat z dwóch generacji zachowuje obie punktacje i pozycje.
      Ponowne połączenie i restart nie gubią powtórzonych tekstów.
- [ ] Nieudany zapis propozycji pozwala wyświetlić tekst bez możliwości oceny.
- [ ] Ocena 1–5 i korekta działają atomowo. Właściciel ma jeden wiersz na
      kandydata. Pierwszy głos i jego wynik AI są niezmienne.
- [ ] Przed oceną danego wystąpienia jego punkty są ukryte. Po udanym
      POST ujawnia się wyłącznie wynik zgłoszonego wystąpienia.
- [ ] Izolacja właścicieli, żartów i wystąpień działa w POST, SSE i raporcie.
      Po retencji raport zachowuje liczby bez treści.

## Testy
- Testy obu orkiestratorów na zaślepkach `LlmPort` dla ACCEPT, wyboru
  poprawki po ponownej recenzji, braku Critica, mocka i wyniku 0.
- IT na PostgreSQL. Ten sam tekst i wstęp w dwóch żartach właściciela,
  wyniki 8,5 i 6,0. Jeden kandydat, dwa wystąpienia. Ocena pierwszego
  nie ujawnia drugiego. Po korekcie dla drugiego wystąpienia raport
  zawiera pierwszą parę (4 i 8,5) oraz bieżącą (2 i 6,0). Osobno sprawdzić NULL → 8,5.
- IT zapisu bez klienta, powtórzenia z pamięci i z bazy, starego wyniku,
  błędu zapisu i braku punktów w surowym JSON przed oceną.
- IT dla 1, 5, 0, 6, ponowienia, równoległych POST, obcego właściciela,
  błędnego żartu i podmienionego wystąpienia. Po retencji sprawdzić raport
  dla usuniętego oraz zanonimizowanego kandydata i odrzucenie nowego głosu.

## Blokada
