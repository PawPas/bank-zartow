---
id: T-031
epic: E-RX
title: Doctor re-review — ponowna recenzja puent po poprawce
status: done
depends_on: [T-030]
manual_review: false
---

## Cel
Naprawić potwierdzony bug w `JokeOrchestrator.buildFinalList`: puenty poprawione przez Doctora były sortowane/wybierane na podstawie oceny ORYGINAŁU (composite z pierwszej rundy Critic, sprzed poprawki), zamiast być ponownie oceniane. Zgodnie z dokumentacją właściciela (06-kontrakty-json.txt, sekcja Comedy Doctor): „Wszystkie nowe puenty muszą przejść ponowną recenzję".

## Zakres
- Po otrzymaniu `doctorResults`, dla każdego DoctorResult ze statusem OK i niepustą listą versions zbudować listę syntetycznych `WriterProposal` (id = `proposalId + "::" + variant`, text = version.text, technique = variant).
- Jeśli lista syntetycznych kandydatów jest niepusta: drugie wywołanie `critic.evaluate(request, syntheticCandidates, analysis)` — ponowna recenzja.
- Jeśli lista jest pusta (wszystkie DISCARD lub brak REVISE): pominąć drugie wywołanie całkowicie (zero kosztu).
- Z wyniku drugiej recenzji: dla każdego ReviseItem wybrać wariant z najwyższym composite (ACCEPT/REVISE), odrzucić REJECT. Jeśli wszystkie warianty dla danego itemu dostały REJECT — item całkowicie pominięty.
- Usunąć starą logikę `compositeById.getOrDefault(item.proposalId(), 0.0)` oraz heurystyczną metodę `chooseBestVersion` (preferencja `stronger_surprise`).
- Podniesienie `AlternateEndingsProperties.timeout` z 165s do 210s (worst case: Analyzer 15s + Writer 45s + Critic1 45s + Doctor 45s + Critic2 45s = 195s + 15s zapasu = 210s).
- Zero zmian w publicznym API, SSE kontrakcie, `AlternateEndingsRequest`.

## Poza zakresem
- Druga iteracja Doctora gdy re-review da REVISE (nie REJECT) — świadome ograniczenie zakresu; REVISE w drugiej recenzji jest akceptowane jako wystarczające.
- Zmiana wag scoringu Critic.
- Telemetria, temperature per-agent, batch review.

## Kryteria akceptacji
- [x] Puenty poprawione przez Doctora przechodzą ponowną recenzję przez Critic zanim trafią do finalnej listy.
- [x] Drugie wywołanie Critic jest pomijane gdy Doctor nie zwróci żadnych wersji OK (DISCARD lub brak REVISE — zero dodatkowego kosztu).
- [x] Wariant Doctor wybrany przez najwyższy composite z drugiej recenzji, nie przez heurystykę `stronger_surprise`.
- [x] Wariant z decision=REJECT w drugiej recenzji odrzucony; item całkowicie pominięty gdy wszystkie warianty REJECT.
- [x] `AlternateEndingsProperties.timeout` podniesione z 165s do 210s.
- [x] Metoda `chooseBestVersion` usunięta; stara logika `compositeById.getOrDefault` usunięta.
- [x] Pełny `make test` przechodzi na zielono.

## Testy
- `JokeOrchestratorTest`: zaktualizowane testy z REVISE→Doctor-OK ścieżką (dodany 5. element sekwencji `thenReturn` dla re-review, `verify(times(5))`).
- Nowe testy:
  - `doctorReReviewFreshScoreDrivesOrdering`: REVISE→Doctor OK→re-review ACCEPT — świeży score z re-review (nie stary stale score) decyduje o kolejności wynikowej.
  - `doctorReReviewRejectAllVariantsOmitsItem`: REVISE→Doctor OK→re-review REJECT wszystkich wariantów — item całkowicie pominięty w finalnej liście.
  - `doctorReReviewPicksHighestCompositeVariant`: REVISE→Doctor OK z 3 wariantami→re-review różne composite — wybierany wariant z najwyższym composite, nie heurystyczny `stronger_surprise`.
  - `noReviseItemsSkipsSecondCriticCall`: brak REVISE items → druga recenzja NIE jest wywoływana (`verify(times(3))`).
