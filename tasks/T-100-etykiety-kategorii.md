---
id: T-100
epic: E-RT
title: "Czytelne etykiety kategorii (mechanizmów)"
status: done
depends_on: []
manual_review: false
---

## Problem
UI pokazuje surowe nazwy enumów (`GRA_SLOW`, `ODWROCENIE`,
`CZARNY_HUMOR`).

## Zmiana
Jedno miejsce mapowania enum → etykieta:

| Enum | Etykieta |
|---|---|
| `ABSURD` | Absurd |
| `ODWROCENIE` | Odwrócenie |
| `ANTYKLIMAKS` | Antyklimaks |
| `GRA_SLOW` | Gra słów |
| `HIPERKONKRET` | Hiperkonkret |
| `CZARNY_HUMOR` | Czarny humor |

## Kryteria akceptacji
- [ ] Nigdzie w UI nie ma surowych nazw enumów.
- [ ] Nieznana wartość enuma pokazuje bezpieczny fallback i nie wywala
      widoku.
- [ ] Test jednostkowy pokrywa wszystkie wartości enuma, więc nowa
      kategoria bez etykiety go łamie.
