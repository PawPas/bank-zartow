---
id: T-126
epic: E-AR
title: "Skrót zamiast jawnego tekstu w zleceniu generacji"
status: done
depends_on: [T-052, T-068]
manual_review: true
---

## Cel
`generation_job.input_version_hash` przechowuje znormalizowany wstęp i puentę jako jawny tekst, bez terminu usunięcia. To ta sama klasa wycieku, którą T-052 naprawił w `joke_candidate`.

## Decyzja właściciela
D-W-2 (2026-12-27): zgoda na nadpisanie jawnego tekstu w istniejących wierszach skrótem.
Merge uruchamia wdrożenie i migrację, więc właściciel robi kopię bazy **przed merge**.

## Zakres
- Przy tworzeniu zlecenia zapisywać SHA-256 (hex, UTF-8) dotychczasowej wartości.
- Migracja przelicza istniejące wiersze tym samym wzorem. Zgoda: D-W-2.
- `joke_candidate.content_hash` bez zmian: służy do deduplikacji i czyści go retencja.

## Poza zakresem
- Zmiana `joke_candidate.content_hash` i zasad retencji.
- Zmiana nazwy kolumny `input_version_hash`.

## Kryteria akceptacji
- [ ] żaden wiersz `generation_job` nie zawiera tekstu żartu, także po migracji starych danych
- [ ] dwa równoległe starty dla tej samej treści nadal dają jedno zlecenie
- [ ] skrót z Javy i z migracji jest identyczny dla tekstu z polskimi znakami i emoji

## Testy
Test jednostkowy skrótu, IT migracji, istniejące `GenerationJobIT` i `AlternateEndingVersionCheckIT`.

## Blokada
