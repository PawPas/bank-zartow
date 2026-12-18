---
id: T-082
epic: E-FL
title: Reprezentanci klastrów w turnieju i w finale
status: todo
depends_on: [T-075, T-076, T-081]
manual_review: false
---

## Cel
Turniej nie powinien wydawać wywołań na warianty jednego pomysłu, a finał ma pokazać różne pomysły.

## Zakres
- Przed turniejem: najwyżej M puent z jednego klastra (konfiguracja), wybór według oceny z przesiewu.
- W finale: kolejne miejsca obsadzane z różnych klastrów, dopóki to możliwe.
- Powód pominięcia zapisywany w `generation_candidate`.

## Poza zakresem
- Zmiana algorytmu klastrowania.
- Zapis wektorów.

## Kryteria akceptacji
- [ ] do turnieju wchodzi najwyżej M puent z jednego klastra
- [ ] pierwsze trzy puenty wyniku pochodzą z trzech różnych klastrów, gdy istnieją co najmniej trzy klastry
- [ ] bez embeddingów etap jest pomijany, a generacja działa dalej

## Testy
Testy jednostkowe wyboru reprezentantów i układania finału; test pominięcia etapu.

## Blokada
