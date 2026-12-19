---
id: T-092
epic: E-WR
title: Wybór finałowych puent z limitem na mechanizm
status: todo
depends_on: [T-073]
manual_review: false
---

## Cel
Etap 7 (przycięcie) w trybie `wide` ma zwracać puenty zróżnicowane mechanizmem,
a nie czyste top-N wg composite.

## Zakres
1. Tag mechanizmu (ABSURD, GRA_SLOW, ANTYKLIMAKS, ODWROCENIE, HIPERKONKRET,
   CZARNY_HUMOR) nadany w etapie 2 przechodzi przez filtr, Critic, Doctor
   i Critic#2 aż do etapu 7. Wersja poprawiona przez Doctora dziedziczy tag
   oryginału.
2. Nowy algorytm przycięcia:
   - sortuj malejąco wg composite,
   - bierz kolejno, pomijając kandydata, jeśli jego mechanizm ma już
     obsadzony limit miejsc,
   - jeśli po przejściu listy jest mniej niż `maxCount` wybranych, dobierz
     brakujące miejsca spośród pominiętych wg composite (limit poluzowany).
3. Konfiguracja: limit miejsc na mechanizm, domyślnie 1.
4. Telemetria: zapisz mechanizm każdej zwróconej puenty oraz liczbę
   dobranych po poluzowaniu limitu. Bez treści (T-012 F4).

## Poza zakresem
Zmiany promptów, zmiany punktacji Critica.

## Kryteria akceptacji
- [ ] przy ≥5 mechanizmach z kandydatami ACCEPT i maxCount=5 wynik ma 5
      różnych mechanizmów
- [ ] przy 2 mechanizmach wynik nadal ma 5 puent (dobór po poluzowaniu limitu
      działa)
- [ ] kolejność w UI: malejąco wg composite
- [ ] tryb `classic` bez zmian w zachowaniu

## Testy
Jednostkowe: limit, dobór po poluzowaniu, dziedziczenie tagu mechanizmu po
Doctorze, pula mniejsza niż maxCount.

## Blokada
