---
id: T-086
epic: E-PU
title: Zimne czytanie finalistów
status: todo
depends_on: [T-081]
manual_review: false
---

## Cel
Puenta, która wymaga wyjaśnienia albo daje się przewidzieć w połowie zdania, nie powinna trafić do użytkownika.

## Zakres
- Rola z promptem w pliku: dostaje wyłącznie wstęp i puentę, zwraca decyzję i powód.
- Uruchamiana dla finalistów po turnieju; odrzucenie zapisywane w `generation_candidate`.

## Poza zakresem
- Poprawianie puent.
- Uruchamianie dla całej puli.

## Kryteria akceptacji
- [ ] rola nie dostaje analizy, techniki, ocen ani wyników meczów
- [ ] odrzucony finalista wypada z wyniku, a jego miejsce zajmuje kolejny z rankingu
- [ ] gdy odrzuceni zostaną wszyscy finaliści, wynikiem jest ranking sprzed etapu
- [ ] błąd roli nie przerywa generacji

## Testy
Testy roli i etapu na zaślepce: odrzucenie jednego, wszystkich, błąd wywołania.

## Blokada
