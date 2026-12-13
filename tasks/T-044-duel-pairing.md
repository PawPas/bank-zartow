---
id: T-044
epic: E-AR
title: Dobór par do pojedynku Areny (backend, bez LLM)
status: todo
depends_on: [T-037, T-040]
manual_review: true
---

## Cel
Deterministyczny, w pełni backendowy dobór dwóch kandydatów do pojedynku — bez żadnego
wywołania LLM, zgodnie z briefem §4.3.

## Decyzja właściciela
- D-AR-2: MVP = tylko `ARENA_JOKES`. Ten task implementuje TYLKO dobór par pełnych żartów.
  `ARENA_PUNCHLINES` (ten sam `setup_group_id`) jest przygotowany w modelu, ale endpoint w
  MVP przyjmuje `mode` i na razie obsługuje wyłącznie `ARENA_JOKES` (walidacja: inny `mode`
  → 400 "not supported yet", nie udawać że działa).

## Zakres
- `POST /api/arena/duels`, request: `{mode: "ARENA_JOKES"}`.
- Wybór: losowa para kandydatów właściciela, `language='pl'`, różne `candidateId`, różny
  `content_hash` (nie dokładnie ten sam tekst). Pozycja A/B losowana przy każdym utworzeniu
  pojedynku.
- Jeśli kandydatów jest < 2 (brak par) — odpowiedź z jasnym statusem (np. 404 z kodem
  `NO_PAIRS_AVAILABLE`), frontend w T-046 pokaże CTA.
- `duelId` generowany przy tworzeniu (nie przy głosowaniu) — odpowiedź zawiera `duelId`,
  `candidateA {id, setup, punchline}`, `candidateB {id, setup, punchline}` (bez modelu, score,
  pochodzenia — brief §4.2, użytkownik nie może wiedzieć które jest AI).
- Utworzenie pojedynku NIE zapisuje jeszcze `joke_comparison` (to robi T-042 dopiero przy
  głosie) — `duelId` do czasu głosu jest tylko tokenem sesji porównania, nie zdarzeniem.

## Poza zakresem
- Priorytetyzacja nowych/rzadko ocenianych kandydatów, pary o zbliżonych ratingach, limit
  powtórek tej samej pary — ulepszenia z briefu §4.3, poza MVP (E-AR etap 2).

## Kryteria akceptacji
- [ ] para zawiera dwóch różnych kandydatów właściciela, ten sam `language`, różny tekst
- [ ] brak wystarczających kandydatów → jasna odpowiedź błędu, nie 500
- [ ] pozycja A/B różni się między wywołaniami (test statystyczny: nie zawsze ten sam układ)
- [ ] żądanie `mode=ARENA_PUNCHLINES` → 400 (jasno nieobsługiwane w MVP, nie cichy fallback)

## Testy
- Test doboru par z >=2 kandydatami, test z <2 (błąd), test losowości pozycji A/B
  (powtórzenie N razy, sprawdzenie że obie pozycje się zdarzają).
