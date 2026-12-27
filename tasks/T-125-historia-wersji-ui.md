---
id: T-125
epic: E1
title: "Historia wersji w widoku żartu"
status: todo
depends_on: [T-124]
manual_review: true
---

## Cel
Autor cofa zmianę puenty na telefonie bez szukania starego tekstu.

## Zakres
- Po wyborze puenty komunikat „Zmieniono puentę” z akcją „Cofnij”, która przywraca wersję zapisaną przed wyborem.
- Zwinięta sekcja „Historia wersji”, ładowana po otwarciu: data, powód po polsku, treść, przycisk „Przywróć”.
- Osobny komponent `JokeVersionHistory`, nie kolejny blok w `JokeDetails.tsx` (plik ma 1753 linie).
- Przed przywróceniem zapis szkicu, po nim odświeżenie edytora i wersji.

## Poza zakresem
- Porównywanie wersji (diff).
- Podział pozostałych części `JokeDetails.tsx` (osobny task).

## Kryteria akceptacji
- [ ] „Cofnij” przywraca poprzednie zakończenie jednym dotknięciem
- [ ] historia pokazuje stany: ładowanie, pusta, błąd z ponowieniem
- [ ] konflikt `409` pokazuje istniejący komunikat i nie gubi szkicu
- [ ] brak poziomego przewijania na 360 px

## Testy
Vitest i RTL dla stanów i akcji. Playwright na 360 px: wybór puenty, cofnięcie, przywrócenie z listy.

## Blokada
