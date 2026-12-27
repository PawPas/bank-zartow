---
id: T-127
epic: E-AR
title: "Usunięcie żartu obejmuje sesje AI i kandydatów Areny"
status: todo
depends_on: [T-049, T-052, T-121, T-123]
manual_review: true
---

## Cel
Usunięcie żartu zostawia teksty w `generation_candidate` i `joke_candidate`. Kandydaci `PROMOTED` nie podlegają retencji, więc zostają na stałe.

## Decyzja właściciela
D-W-3 (2026-12-27): zgoda na usunięcie danych AI po żartach skasowanych wcześniej, tą samą regułą co
przy nowych usunięciach. Operacja jest nieodwracalna. Merge uruchamia wdrożenie i migrację, więc
właściciel robi kopię bazy **przed merge**.

## Zakres
- `JokeService.delete` publikuje `JokeDeletedEvent`. Moduły `arena` i `post` obsługują go synchronicznie w tej samej transakcji. Dzięki temu `joke` nie zależy od `post`.
- `post`: usunięcie `generation_candidate` i `generation_job` tego żartu. Telemetria bez treści zostaje.
- `arena`: kandydaci z `source_joke_id` tego żartu, również `PROMOTED`. Bez historii porównań są usuwani, z historią anonimizowani istniejącą metodą `anonymize`, razem z redakcją `setup_group_id` w porównaniach.
- Blokowanie kandydatów w kolejności ID, jak w retencji i głosowaniu.
- Generacja w toku: po usunięciu żartu wynik nie może ponownie zapisać tekstu.
- Jednorazowa migracja sprzątająca dane po dawno usuniętych żartach (`joke_id` / `source_joke_id` wskazuje nieistniejący żart; `source_joke_id IS NULL` pomijamy). Zgoda: D-W-3.

### Ograniczenie do opisania w PR
Kandydaci są deduplikowani między żartami. Usunięcie żartu źródłowego może usunąć z Areny kandydata, którego treść ma też duplikat żartu. Treść duplikatu w Banku pozostaje nienaruszona.

## Poza zakresem
- Zmiana okresu retencji i zasad dla istniejących żartów.
- Usuwanie telemetrii bez treści.
- Kosz i cofanie usunięcia żartu.

## Kryteria akceptacji
- [ ] po usunięciu żartu jego unikalnego tekstu nie ma w `joke`, `punchline`, `joke_version`, `generation_candidate`, `generation_job`, `joke_candidate` ani `joke_comparison`
- [ ] rating i replay Areny dają taki sam wynik jak przed usunięciem
- [ ] błąd sprzątania wycofuje całe usunięcie
- [ ] generacja zakończona po usunięciu nie zostawia tekstu
- [ ] migracja usuwa lub anonimizuje wyłącznie dane po nieistniejących żartach, a rating i replay pozostają bez zmian
- [ ] usunięcie nie narusza innych żartów w Banku

## Testy
IT z unikalnym znacznikiem w treści i przeszukaniem wymienionych tabel, IT replayu, wycofania, generacji w toku i równoległego głosu, IT migracji na danych osieroconych i aktywnych.

## Blokada
