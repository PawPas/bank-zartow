---
id: T-045
epic: E-AR
title: Odczyt prywatnego rankingu (GET /api/arena/rankings/me)
status: todo
depends_on: [T-042]
manual_review: false
---

## Cel
Udostępnić właścicielowi jego prywatny ranking Elo, z oznaczeniem ratingów wstępnych.

## Zakres
- `GET /api/arena/rankings/me?rankingScope=PRIVATE_JOKES&page=&size=` — lista
  `{candidateId, setup, punchline?, elo, wins, losses, draws, comparisonCount,
  negativeCount, provisional}`, `provisional=true` gdy `comparisonCount < 5` (próg z briefu
  §5.3, do walidacji, konfigurowalny).
- Sortowanie malejąco wg `elo`, paginacja.
- Opcjonalnie w tym samym PR: `GET /api/arena/comparisons/me` (historia) — jeśli czasowo się
  zmieści, inaczej osobny mały PR później (poza MVP blokerem).

## Poza zakresem
- UI (T-047).
- `rankingScope=PRIVATE_PUNCHLINES` — nieużywany w MVP (D-AR-2), ale parametr istnieje w
  modelu i endpoint go nie blokuje specjalnie (po prostu zwróci pustą listę, bo nic tam nie
  wpadnie w MVP).

## Kryteria akceptacji
- [ ] ranking zwraca tylko kandydatów właściciela zalogowanej sesji
- [ ] `provisional=true` poprawnie oznacza wpisy z <5 porównaniami
- [ ] paginacja działa poprawnie (stabilna kolejność przy page=0,1,2...)

## Testy
- Test integracyjny: N kandydatów z różną liczbą porównań → poprawne sortowanie i flaga
  `provisional`.
