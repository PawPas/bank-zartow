---
id: T-074
epic: E-FL
title: Deterministyczny filtr kandydatów
status: todo
depends_on: [T-069, T-071]
manual_review: false
---

## Cel
Oczywiste, zduplikowane i zbyt długie puenty mają odpaść, zanim zaczną kosztować wywołania sędziów.

## Zakres
- Czysta funkcja: pula i czarna lista na wejściu, pula z powodami odrzuceń na wyjściu.
- Reguły: limit długości (`maxLength`), duplikaty po normalizacji z `TextNormalizer`, przybliżone dopasowanie do czarnej listy.
- Powód odrzucenia zapisywany w `generation_candidate`.
- Włączenie filtra w trybie `wide`.

## Poza zakresem
- Podobieństwo semantyczne (T-075, T-076).
- Filtry treści.

## Kryteria akceptacji
- [ ] puenta ponad limit długości, duplikat po normalizacji i dopasowana do czarnej listy są odrzucane z osobnym powodem
- [ ] kolejność i zawartość wyniku są deterministyczne dla tych samych danych
- [ ] pusta pula po filtrze kończy generację błędem braku użytecznej puenty

## Testy
Testy jednostkowe każdej reguły i przypadków brzegowych; IT zapisu powodów.

## Blokada
