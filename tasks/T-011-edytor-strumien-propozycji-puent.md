---
id: T-011
epic: E-RX
title: Szczegóły żartu konsumują strumień propozycji puent
status: todo
depends_on: [T-010, T-018]
manual_review: true
---

## Cel
W widoku szczegółów żartu (JokeDetails) pokazywać na żywo propozycje puent przychodzące ze strumienia SSE i pozwolić użytkownikowi ręcznie zapisać wybrane jako alternatywne puenty, bez nadpisywania oryginału.

## Zakres
- przycisk „Zaproponuj 3 puenty" w widoku szczegółów żartu (JokeDetails, E1, T-014) uruchamia nasłuch strumienia z T-010
- propozycje pojawiają się stopniowo w miarę napływania zdarzeń SSE
- każdą propozycję można ręcznie zapisać jako alternatywną puentę; nic nie jest zapisywane automatycznie
- oryginalna i wybrana puenta pozostają nienaruszone
- możliwość przerwania nasłuchu przez użytkownika (anulowanie strumienia); obsługa błędu i timeoutu komunikatem w interfejsie
- komunikacja przez jeden moduł klienta API, teksty interfejsu po polsku

## Poza zakresem
- backend strumienia (to jest T-010) i realny dostawca (to jest T-012)
- dodawanie i wybór puent bez AI (to jest T-018)
- usuwanie puent i jawna podmiana wybranej (to jest T-019)

## Kryteria akceptacji
- [ ] propozycje pojawiają się stopniowo, w miarę napływania zdarzeń SSE
- [ ] zapis propozycji jako alternatywnej puenty następuje wyłącznie po akcji użytkownika
- [ ] oryginalna i wybrana puenta nie są nadpisywane
- [ ] użytkownik może przerwać nasłuch, a błąd/timeout jest pokazany komunikatem
- [ ] wywołania strumienia są w testach zamockowane

## Testy
- test komponentu (Vitest + React Testing Library): propozycje renderują się w miarę napływania zdarzeń
- test: zapis następuje tylko po akcji użytkownika, oryginał bez zmian
- test: przerwanie nasłuchu zatrzymuje aktualizacje
- test: błąd/timeout strumienia pokazuje komunikat

## Blokada
