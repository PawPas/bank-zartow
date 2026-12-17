---
id: T-080
epic: E-TR
title: Critic jako przesiew przed turniejem
status: todo
depends_on: [T-073]
manual_review: false
---

## Cel
Critic ma tanio zawęzić pulę przed turniejem, a nie decydować o finale.

## Zakres
- Krok przesiewu: Critic ocenia pulę w paczkach; odpadają REJECT i błędny typ odpowiedzi (T-033).
- Pula zawężana do rozmiaru z konfiguracji, domyślnie 16, według `composite`.
- Powód odrzucenia zapisywany w `generation_candidate`.

## Poza zakresem
- Zmiana zachowania Critica w trybie `classic`.
- Zmiana kryteriów i wag Critica.

## Kryteria akceptacji
- [ ] po przesiewie pula ma najwyżej skonfigurowany rozmiar
- [ ] kandydat REJECT albo z błędnym typem odpowiedzi nie przechodzi dalej
- [ ] w trybie `classic` Critic działa jak dziś
- [ ] błąd Critica dla jednej paczki nie odrzuca kandydatów z pozostałych paczek

## Testy
Testy przesiewu na zaślepce Critica: rozmiar puli, odrzucenia, błąd paczki; testy `classic` bez zmian.

## Blokada
