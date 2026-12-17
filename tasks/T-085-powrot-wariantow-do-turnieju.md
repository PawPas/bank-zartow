---
id: T-085
epic: E-PU
title: Powrót wariantów punch-upu do turnieju
status: todo
depends_on: [T-084]
manual_review: false
---

## Cel
O tym, czy poprawka jest lepsza od oryginału, mają decydować mecze, a nie autor poprawki.

## Zakres
- Dodatkowa runda: wariant gra z oryginałem i z sąsiadami w rankingu.
- Ranking przeliczany z wszystkich meczów generacji.
- Liczba rund punch-upu w konfiguracji, domyślnie 1.

## Poza zakresem
- Więcej niż jedna runda domyślnie.
- Punch-up poza finalistami.

## Kryteria akceptacji
- [ ] wariant zajmuje miejsce powyżej oryginału wyłącznie wynikiem meczów
- [ ] mecze rundy mieszczą się w limicie wywołań i czasu turnieju
- [ ] wynik końcowy nie zawiera jednocześnie oryginału i jego wariantu w pierwszej trójce

## Testy
Testy na zaślepkach sędziów: wariant wygrywa, wariant przegrywa, limit wywołań.

## Blokada
