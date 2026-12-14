---
id: T-042
epic: E-AR
title: Zapis głosu atomowo, idempotentnie i z autoryzacją obiektową
status: done
depends_on: [T-040, T-041]
manual_review: true
---

## Cel
`POST /api/arena/duels/{duelId}/vote` musi zapisać wynik pojedynku i zaktualizować oba
ratingi Elo w jednej transakcji, bez podwójnego naliczenia przy retry/równoległych żądaniach,
i tylko dla kandydatów należących do zalogowanego właściciela.

## Zakres
- Endpoint `POST /api/arena/duels/{duelId}/vote`, request: `{result, reason?}` (`reason`
  opcjonalny, nieużywany jeszcze w MVP — pole przygotowane pod brief §4.2).
- Jedna transakcja JPA: insert `joke_comparison` (unikalny `duel_id` — drugi insert dla tego
  samego `duelId` rzuca konflikt zamiast duplikować) + update dwóch wierszy `user_joke_rating`
  (insert jeśli kandydat jeszcze nie ma ratingu w danym `ranking_scope` — start 1500).
- `BOTH_UNFUNNY`: bez wywołania `EloRating.update`, inkrementacja `negative_count` obu stron.
- `SKIPPED`: zapis `joke_comparison` z `result=SKIPPED`, **bez** żadnej aktualizacji
  `user_joke_rating` (ani Elo, ani negative_count) — zgodnie z briefem §5.1.
- Autoryzacja: oba `candidate_a_id`/`candidate_b_id` muszą należeć do `owner_user_id`
  zalogowanej sesji, inaczej 403/404 (nie ujawniać istnienia cudzych zasobów — jest jeden
  właściciel, ale kod ma być poprawny na wypadek przyszłej wieloużytkownikowości).
- Idempotencja: retry z tym samym `duelId` po sukcesie zwraca ten sam wynik (200/204) bez
  drugiej aktualizacji ratingu — sprawdzić istniejący `joke_comparison` przed insertem.

## Poza zakresem
- Dobór par (T-044) — ten task zakłada, że `duelId`/kandydaci już istnieją (utworzeni przez
  T-044 albo tymczasowo przez test).
- Cofanie głosu (poza MVP, D-AR-4).

## Kryteria akceptacji
- [x] test współbieżności: dwa równoległe żądania dla tego samego `duelId` → tylko jedna
      aktualizacja ratingu się liczy
- [x] retry po sukcesie nie zmienia ratingu drugi raz
- [x] głos na kandydata innego właściciela (symulowany w teście) → odmowa, brak zmiany ratingu
- [x] SKIPPED nie zmienia żadnego ratingu ani licznika negatywnego
- [x] BOTH_UNFUNNY aktualizuje `negative_count`, nie zmienia `elo`

## Testy
- Test integracyjny transakcyjności (Testcontainers), test współbieżności (dwa wątki/żądania),
  test idempotencji, test autoryzacji obiektowej.
