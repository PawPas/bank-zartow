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
- Ponowne połączenie zwraca bieżący etap i dotychczasowe wyniki.
- Limit czasu generacji 240 s (konfiguracja).
- Zadania przerwane restartem oznaczane przy starcie jako nieudane.

## Poza zakresem
- Kolejka zadań i wiele równoległych generacji na żart.
- Ręczne anulowanie z UI.
- Wznawianie zadania po restarcie.

## Kryteria akceptacji
- [ ] rozłączenie klienta nie przerywa generacji
- [ ] ponowne połączenie dla tego samego żartu dostaje bieżący etap, a po zakończeniu gotowe wyniki
- [ ] dla jednego żartu działa najwyżej jedna aktywna generacja; drugie żądanie dołącza do trwającej
- [ ] przekroczenie 240 s kończy zadanie błędem widocznym w strumieniu
- [ ] po restarcie aplikacji zadania w toku mają status nieudany
- [ ] zakończona generacja zapisuje kandydatów także bez podłączonego klienta

## Testy
IT: rozłączenie i powrót, dwa równoległe żądania, timeout z `MutableClock`, start po restarcie; aktualizacja `AlternateEndingsStreamCancelIT` do nowego kryterium.

## Blokada
