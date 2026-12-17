---
id: T-062
epic: E-MP
title: Port LlmPort wydzielony z LlmClient
status: todo
depends_on: []
manual_review: false
---

## Cel
Role nie mogą zależeć od klienta jednego dostawcy, jeśli sędziowie mają pochodzić z innego źródła niż autorzy.

## Zakres
- Interfejs `LlmPort` (wywołanie z promptem systemowym, wiadomością, limitem tokenów i trybem myślenia; nazwa dostawcy i modelu).
- Obecny `LlmClient` staje się adapterem Anthropic.
- Role i `JokeOrchestrator` zależą od portu.

## Poza zakresem
- Nowi dostawcy.
- Zmiana zachowania, promptów lub timeoutów.

## Kryteria akceptacji
- [ ] żadna rola nie odwołuje się bezpośrednio do klasy adaptera
- [ ] istniejące testy ról i orkiestratora przechodzą bez zmiany asercji
- [ ] kontrakt błędów zachowany: wyłącznie `LlmCallException`, bez klucza, promptu i treści odpowiedzi w komunikatach

## Testy
Istniejące testy modułu `post` bez zmian asercji; test kontraktu portu na zaślepce.

## Blokada
