---
id: T-083
epic: E-TR
title: Tryb pipeline'u tournament
status: todo
depends_on: [T-068, T-074, T-081]
manual_review: true
---

## Cel
Pełny tryb turniejowy ma być włączany konfiguracją i porównywalny z dotychczasowym.

## Zakres
- `app.post.pipeline.mode` dostaje wartość `tournament`: Analyzer, pokój, filtr (T-074),
  ranker jako przesiew (T-111), turniej, wynik.
- W trybie `tournament` ranker zwraca 16 puent (D-TP-8), a o kolejności wyniku decyduje turniej.
- Tryb działa bez klastrów: klastrowanie (T-082) i embeddingi (T-075) są opcjonalnym
  rozszerzeniem, nie zależnością blokującą. Jeśli spike T-064 da `no-go`, turniej dalej działa
  bez reprezentantów klastrów.
- Twarde zależności trybu: deterministyczny filtr z T-074 i obsługa limitu czasu z T-068.
- Etykieta konfiguracji z T-061.
- Opis trybów i parametrów w `docs/`.

## Poza zakresem
- Zmiana domyślnego trybu (osobna decyzja właściciela po wynikach z T-060 i T-061).
- Punch-up i zimne czytanie.

## Kryteria akceptacji
- [ ] w trybie `tournament` kolejność wyniku wynika z rankingu turnieju
- [ ] tryb `tournament` działa bez klastrowania (T-082) i embeddingów (T-075); klastry włączają się jako rozszerzenie, gdy są dostępne
- [ ] filtr deterministyczny z T-074 jest aktywny w trybie `tournament`
- [ ] generacja mieści się w limicie 240 s (obsługa z T-068) albo kończy się błędem limitu
- [ ] domyślnym trybem pozostaje `classic`
- [ ] kandydaci trybu mają własną etykietę konfiguracji widoczną w raporcie z T-061

## Testy
`JokeOrchestratorTest` dla trybu na zaślepkach; IT strumienia w trybie turniejowym z mockami.

## Blokada
