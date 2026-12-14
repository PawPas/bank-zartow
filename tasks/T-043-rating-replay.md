---
id: T-043
epic: E-AR
title: Replay projekcji user_joke_rating z historii joke_comparison
status: done
depends_on: [T-042]
manual_review: true
---

## Cel
Udowodnić i zaimplementować, że `user_joke_rating` jest odtwarzalną projekcją: zera + odtworzenie
w porządku `sequence` wszystkich `joke_comparison` musi dać identyczny wynik jak przyrostowa
aktualizacja. To domyka kryterium MVP "backend może odtworzyć ranking z historii zdarzeń".

## Zakres
- Serwis/endpoint administracyjny (wewnętrzny, nie publiczne REST API MVP) do przebudowy
  `user_joke_rating` dla danego `owner_user_id`+`ranking_scope`: usunięcie istniejących wierszy
  ratingu w zakresie, odtworzenie od 1500 przez sekwencyjne zastosowanie `EloRating.update`
  (lub inkrementacji negative_count) dla każdego `joke_comparison` w porządku `sequence`.
- Test integracyjny: wygeneruj N losowych pojedynków → zanotuj ratingi → replay → porównaj
  bit-identycznie (lub z tolerancją zaokrąglenia double, jeśli nieunikniona).

## Poza zakresem
- UI do wywołania replayu.
- Migracja wersji algorytmu (zmiana K w czasie) — poza MVP, ale `algorithm_version` w modelu
  już to przewiduje na przyszłość.

## Kryteria akceptacji
- [x] replay dla dowolnej historii daje identyczne ratingi jak przyrostowa aktualizacja
- [x] replay jest idempotentny (dwukrotne wywołanie nie zmienia wyniku drugiego razu)
- [x] test z co najmniej 20 losowymi pojedynkami w różnej kolejności

## Testy
- Test integracyjny replayu z porównaniem przyrostowego i odtworzonego stanu.
