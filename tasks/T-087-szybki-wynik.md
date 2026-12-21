---
id: T-087
epic: E-AS
title: Szybki wynik wstępny przed turniejem
status: todo
depends_on: [T-067, T-111]
manual_review: false
---

## Cel
Użytkownik ma dostać pierwsze puenty od razu, a nie po kilku minutach turnieju.

## Zakres
- Po rankerze (T-111) strumień emituje czołówkę jego listy jako puenty oznaczone jako wstępne.
- Po zakończeniu pipeline'u strumień emituje wynik końcowy zastępujący wstępny.

## Poza zakresem
- Zmiany w UI (T-088).
- Zapis puent wstępnych jako kandydatów Areny.

## Kryteria akceptacji
- [ ] puenty wstępne docierają przed startem turnieju i mają jawne oznaczenie
- [ ] wynik końcowy jest jednoznacznie odróżnialny od wstępnego
- [ ] do `joke_candidate` trafia tylko wynik końcowy
- [ ] tryb `classic` nie emituje wyniku wstępnego

## Testy
IT strumienia z mockami: kolejność zdarzeń, brak zapisu wstępnych, tryb `classic` bez zmian.

## Blokada
