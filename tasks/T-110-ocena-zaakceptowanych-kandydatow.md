---
id: T-110
epic: E-RT
title: "Zapis oceny Critica dla wszystkich zaakceptowanych kandydatów"
status: done
depends_on: []
manual_review: true
---

## Cel
Lista „wszystkie puenty” (T-096) pokazuje status „Zaakceptowana” dla
każdego kandydata, który przeszedł filtr deterministyczny i trafił do
Critica — ale dziś NIE pokazuje żadnej oceny, mimo że Critic faktycznie
liczy `composite` dla KAŻDEGO takiego kandydata (`evaluateInBatches` w
`WidePipelineOrchestrator` ocenia całą listę filter-accepted, nie tylko
finałowe). Wynik ten dziś ginie — zapisywany jest tylko dla kandydatów,
którzy trafili do finałowej, pokazanej użytkownikowi propozycji
(`generation_result`, T-094).

## Zakres
1. Nowa kolumna `ai_composite_score` (nullable, double precision) na
   `generation_candidate` — migracja Flyway kolejnym wolnym numerem.
2. `GenerationCandidateService` — nowa metoda zapisu oceny (np.
   `updateCompositeScore(Long id, Double score)` lub wariant wsadowy),
   bez zmiany istniejącego `markRejected`/`save`/`saveRejected`.
3. `WidePipelineOrchestrator` — PO `evaluateInBatches` (gdy mamy pełną
   listę `CriticReview` dla WSZYSTKICH ocenianych kandydatów, NIE tylko
   ACCEPT), zapisz `composite` każdego review do odpowiadającego
   `GenerationCandidate` po `review.id()` (który jest stringową
   reprezentacją `GenerationCandidate.id` — sprawdź dokładnie konwencję
   `WriterProposal.id`/`CriticReview.id` przed implementacją). Dotyczy
   WSZYSTKICH decyzji (ACCEPT/REVISE/REJECT) — ocena jest niezależna od
   finalnego wyniku.
4. Jeśli batch Critica zawiódł (istniejący `onErrorResume` w
   `evaluateInBatches`) — kandydaci z tego batcha NIE mają oceny
   (`ai_composite_score` zostaje `null`), to oczekiwane, bez zmiany
   istniejącej logiki odporności na błędy.
5. `GenerationCandidateDto` (T-096) — nowe pole `aiScore` (Double,
   nullable), wypełniane z `ai_composite_score`. `null` oznacza: albo
   kandydat odrzucony przez filtr deterministyczny (nigdy nie trafił do
   Critica — zawsze `null`), albo Critic był wyłączony, albo batch
   zawiódł.
6. Frontend (`frontend/src/joke/JokeDetails.tsx`, sekcja „wszystkie
   puenty”) — dla statusu „Zaakceptowana” pokaż ocenę (np. „Ocena AI:
   8,5/10”) gdy `aiScore !== null`, albo „Brak oceny AI” gdy `null`. Dla
   statusu „Odrzucona” NIE pokazuj oceny (filtr deterministyczny działa
   przed Criticem — tam oceny nigdy nie ma, nie myl użytkownika sugestią
   że mogłaby się pojawić).

## Poza zakresem
- Zmiana logiki wyboru/przycięcia finałowej listy — czysto dodatkowy
  zapis telemetrii, zero wpływu na to które puenty trafiają do
  finałowej propozycji.
- Ocena przez użytkownika tych kandydatów (to osobny mechanizm z T-094,
  dotyczy tylko finałowych propozycji z `resultId` — kandydaci spoza
  wyboru NIE mają `resultId`/`candidateId` w SSE i pozostają
  nieoceniali przez użytkownika, zgodnie z istniejącym zakresem).

## Kryteria akceptacji
- [ ] Każdy kandydat ze statusem „Zaakceptowana” w liście „wszystkie
      puenty” ma zapisaną ocenę Critica (gdy Critic włączony i batch się
      powiódł), niezależnie czy trafił do finałowej propozycji.
- [ ] Kandydaci odrzuceni przez filtr deterministyczny mają zawsze
      `aiScore=null` (nigdy nie trafiają do Critica).
- [ ] UI pokazuje ocenę dla zaakceptowanych, nie pokazuje jej (lub
      pokazuje jawnie „brak”) dla odrzuconych.
- [ ] Zero regresji w wyborze finałowej listy / zachowaniu Critica przy
      błędach batcha.

## Testy
Backend: IT trybu wide — mieszanka ACCEPT/REVISE/REJECT, każdy ma
zapisaną ocenę; kandydat odrzucony przez filtr ma `null`; błąd batcha
Critica zostawia `null` dla kandydatów z tego batcha, reszta generacji
działa jak dziś. Frontend: render oceny dla zaakceptowanych, brak dla
odrzuconych, `null` pokazane jako „Brak oceny AI”.
