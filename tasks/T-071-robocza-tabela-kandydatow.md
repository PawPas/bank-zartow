---
id: T-071
epic: E-WR
title: Robocza tabela kandydatów generacji
status: done
depends_on: []
manual_review: true
---

## Cel
Szeroka pula kandydatów nie może trafiać do `joke_candidate`, bo Arena losuje pary ze wszystkich niezarchiwizowanych kandydatów.

## Zakres
- Migracja: tabela `generation_candidate` (generation_id, tekst puenty, technika, dostawca, model, wersja promptu, etap i powód odrzucenia, created_at).
- Serwis zapisu i oznaczania odrzuceń.
- Retencja usuwa wiersze razem z danymi generacji.

## Poza zakresem
- Zmiany w `joke_candidate` i Arenie.
- Embeddingi (liczone w pamięci, T-075).

## Kryteria akceptacji
- [ ] każdy kandydat generacji ma technikę, dostawcę, model i wersję promptu
- [ ] odrzucony kandydat ma zapisany etap i powód odrzucenia
- [ ] do `joke_candidate` nadal trafia wyłącznie wynik końcowy generacji
- [ ] retencja z T-049 i T-052 obejmuje nową tabelę i nie zostawia treści po usunięciu

## Testy
IT zapisu i odrzuceń, IT retencji, test migracji.

## Blokada
