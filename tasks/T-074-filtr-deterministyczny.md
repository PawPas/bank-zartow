---
id: T-074
epic: E-FL
title: Deterministyczny filtr kandydatów
status: done
depends_on: [T-069, T-071]
manual_review: false
---

## Cel
Oczywiste, zduplikowane i zbyt długie puenty mają odpaść, zanim zaczną kosztować wywołania sędziów.

## Zakres
- Czysta funkcja: pula i czarna lista na wejściu, pula z powodami odrzuceń na wyjściu.
- Reguły: limit długości (`maxLength`), duplikaty po normalizacji z `TextNormalizer`, przybliżone dopasowanie do czarnej listy.
- Powód odrzucenia zapisywany w `generation_candidate`.
- Włączenie filtra w trybie `wide` — ODROCZONE do T-073 (tryb `wide` jeszcze nie istnieje w kodzie, zależy od T-072/T-073, oba `status: todo` w momencie realizacji tego taska).

## Poza zakresem
- Podobieństwo semantyczne (T-075, T-076).
- Filtry treści.

## Kryteria akceptacji
- [x] puenta ponad limit długości, duplikat po normalizacji i dopasowana do czarnej listy są odrzucane z osobnym powodem
- [x] kolejność i zawartość wyniku są deterministyczne dla tych samych danych
- [ ] pusta pula po filtrze kończy generację błędem braku użytecznej puenty — ODROCZONE do T-073: `FilterResult.hasAccepted()` sygnalizuje stan jednoznacznie, ale nikt jeszcze go nie konsumuje, bo pipeline trybu `wide` nie istnieje. Decyzja właściciela: T-074 dostarcza gotowy, przetestowany komponent filtra; faktyczne wpięcie w pipeline (w tym to kryterium) przechodzi do zakresu T-073.

## Testy
Testy jednostkowe każdej reguły i przypadków brzegowych; IT zapisu powodów.

## Blokada
