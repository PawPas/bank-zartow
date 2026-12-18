---
id: T-090
epic: E-FB
title: Najlepiej oceniane puenty jako przykłady dla scenarzystów
status: todo
depends_on: [T-058, T-061, T-070]
manual_review: true
---

## Cel
Scenarzyści mają uczyć się gustu właściciela z jego wyborów w Arenie (E6 briefu).

## Zakres
- Wybór do N najwyżej ocenianych puent właściciela z rankingu puent (minimalna liczba porównań w konfiguracji).
- Przykłady przekazywane w wiadomości użytkownika jako dane, poza promptem systemowym.
- Konfigurowalna część generacji bez przykładów jako kontrola; etykieta konfiguracji rozróżnia warianty.

## Poza zakresem
- Profil humorystyczny (E7 briefu).
- Trenowanie modelu.
- Wyszukiwanie przykładów po podobieństwie.

## Kryteria akceptacji
- [ ] przykłady pochodzą wyłącznie od zalogowanego właściciela i z kandydatów nieusuniętych
- [ ] przykłady nie trafiają do promptu systemowego
- [ ] kontrolna część generacji idzie bez przykładów i ma osobną etykietę konfiguracji
- [ ] przy zbyt małej liczbie ocenionych puent generacja działa bez przykładów

## Testy
IT wyboru przykładów (retencja, próg porównań), `WriterRoleTest` budowy wiadomości, test podziału na warianty.

## Blokada
