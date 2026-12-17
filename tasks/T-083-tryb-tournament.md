---
id: T-083
epic: E-TR
title: Tryb pipeline'u tournament
status: todo
depends_on: [T-081, T-082]
manual_review: true
---

## Cel
Pełny tryb turniejowy ma być włączany konfiguracją i porównywalny z dotychczasowym.

## Zakres
- `app.post.pipeline.mode` dostaje wartość `tournament`: Analyzer, pokój, filtr, przesiew, klastry, turniej, wynik.
- Etykieta konfiguracji z T-061.
- Opis trybów i parametrów w `docs/`.

## Poza zakresem
- Zmiana domyślnego trybu (osobna decyzja właściciela po wynikach z T-060 i T-061).
- Punch-up i zimne czytanie.

## Kryteria akceptacji
- [ ] w trybie `tournament` kolejność wyniku wynika z rankingu turnieju
- [ ] generacja mieści się w limicie 240 s albo kończy się błędem limitu
- [ ] domyślnym trybem pozostaje `classic`
- [ ] kandydaci trybu mają własną etykietę konfiguracji widoczną w raporcie z T-061

## Testy
`JokeOrchestratorTest` dla trybu na zaślepkach; IT strumienia w trybie turniejowym z mockami.

## Blokada
