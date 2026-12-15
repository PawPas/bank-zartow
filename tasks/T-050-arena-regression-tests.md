---
id: T-050
epic: E-AR
title: Testy regresji i ochrona dostępu Areny (domknięcie kryteriów MVP)
status: done
depends_on: [T-042, T-046]
manual_review: false
---

## Cel
Domknąć pokrycie testowe kryteriów akceptacji MVP z briefu §12, w zakresie nieobjętym już
testami z poszczególnych tasków (T-042, T-043, T-044, T-046).

## Zakres
- Przegląd kryteriów §12 briefu i potwierdzenie testem dla każdego, które nie ma jeszcze
  jednoznacznego pokrycia: autoryzacja obiektowa na każdym endpoint Areny, idempotencja głosu
  pod współbieżnością, replay, podstawowa ścieżka UI end-to-end (generuj → zagraj w Arenie →
  zobacz ranking).
- Test regresji: Arena działa bez włączonego Anthropic API (`app.post.anthropic.enabled=false`,
  mock generator) — brief §4.1 wymaga działania bez LLM.

## Poza zakresem
- Nowa funkcjonalność — ten task tylko domyka pokrycie testowe istniejącej.

## Kryteria akceptacji
- [x] każde kryterium z briefu §12 ma odpowiadający test (lista w `docs/T-050-mvp-criteria-coverage.md`, z jawnym oznaczeniem luk funkcjonalnych poza zakresem: ARENA_PUNCHLINES i retencja/T-049)
- [x] `make test` zielony, bez regresji istniejących testów

## Testy
- Jak w zakresie — przegląd i uzupełnienie, nie nowa funkcja.
