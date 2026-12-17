---
id: T-057
epic: E-EV
title: Strażnik miesięcznego budżetu wywołań LLM
status: todo
depends_on: [T-056]
manual_review: true
---

## Cel
Decyzja D3: limit 100 USD miesięcznie na wszystkie wywołania LLM; po jego przekroczeniu nowe generacje nie startują.

## Zakres
- Cennik per dostawca i model w konfiguracji (cena za milion tokenów wejścia i wyjścia).
- Koszt bieżącego miesiąca kalendarzowego (UTC) liczony z `llm_call`.
- Sprawdzenie limitu przed startem generacji; limit w konfiguracji, domyślnie 100 USD.
- Błąd przekroczenia limitu mapowany na czytelne zdarzenie błędu w strumieniu i komunikat po polsku w UI.

## Poza zakresem
- Przerywanie generacji w toku.
- Automatyczne przełączanie na tańszy model lub innego dostawcę.
- Pobieranie cen z API dostawców.

## Kryteria akceptacji
- [ ] po przekroczeniu limitu w bieżącym miesiącu nowa generacja nie startuje i zwraca czytelny błąd
- [ ] generacja rozpoczęta przed przekroczeniem kończy się normalnie
- [ ] skonfigurowany model bez ceny w cenniku zatrzymuje start aplikacji
- [ ] limit i cennik zmienia się wyłącznie konfiguracją, bez zmiany kodu
- [ ] nowy miesiąc kalendarzowy zeruje licznik bez interwencji

## Testy
Test jednostkowy liczenia kosztu z tokenów; IT z `MutableClock`: przekroczenie, granica miesiąca; test startu z brakującą ceną; test UI komunikatu.

## Blokada
