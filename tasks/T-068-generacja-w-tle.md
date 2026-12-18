---
id: T-068
epic: E-AS
title: Generacja w tle z powrotem do wyniku
status: todo
depends_on: [T-067]
manual_review: true
---

## Cel
Decyzja właściciela z 2026-12-17: rozłączenie klienta nie przerywa generacji; zmienia to kryterium E-RX o anulowaniu.

## Zakres
- Migracja: tabela `generation_job` (generation_id, joke_id, owner, status, etap, czasy, typ błędu).
- Generacja uruchamiana niezależnie od połączenia SSE; strumień jest podglądem zadania.
- Rozdzielenie jawnego startu generacji od odczytu wyniku: start zwraca `generationId`, a odczyt
  i ponowne połączenie idą po `generationId` (GET strumienia nie uruchamia już pracy samym ID żartu).
- Wynik powiązany z wersją wejścia (hash/wersja wstępu i oryginalnej puenty), tak aby po edycji
  żartu (zmiana A → B) stare propozycje dla A nie były pokazywane pod wersją B.
- Ponowne połączenie zwraca bieżący etap i dotychczasowe wyniki dla danej wersji wejścia.
- Limit czasu generacji 240 s (konfiguracja). Uzgodnienie z obecnym limitem 225 s w
  `AlternateEndingsProperties`: 225 s obejmuje wywołania LLM w ramach pojedynczej generacji,
  a 240 s jest twardym limitem całego zadania w tle; 225 s ≤ 240 s i oba limity pochodzą z konfiguracji.
- Zadania przerwane restartem oznaczane przy starcie jako nieudane.

## Poza zakresem
- Kolejka zadań i wiele równoległych generacji na żart.
- Ręczne anulowanie z UI.
- Wznawianie zadania po restarcie.

## Kryteria akceptacji
- [ ] rozłączenie klienta nie przerywa generacji
- [ ] ponowne połączenie po `generationId` dostaje bieżący etap, a po zakończeniu gotowe wyniki
- [ ] odczyt wyniku jest rozdzielony od startu: GET strumienia nie uruchamia nowej generacji samym ID żartu
- [ ] po edycji wstępu z A na B UI nie pokazuje starych propozycji dla A pod wersją B i nie odpala nowego wywołania LLM
- [ ] dla jednego żartu działa najwyżej jedna aktywna generacja; drugie żądanie dołącza do trwającej
- [ ] limit 225 s (`AlternateEndingsProperties`) mieści się w limicie 240 s całego zadania; przekroczenie 240 s kończy zadanie błędem widocznym w strumieniu
- [ ] po restarcie aplikacji zadania w toku mają status nieudany
- [ ] zakończona generacja zapisuje kandydatów także bez podłączonego klienta

## Testy
IT: rozłączenie i powrót po `generationId`, dwa równoległe żądania, timeout z `MutableClock`, start po restarcie; IT edycji wstępu A → B (brak starych propozycji pod B i brak nowego wywołania LLM); aktualizacja `AlternateEndingsStreamCancelIT` do nowego kryterium.

## Blokada
