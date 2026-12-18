---
id: T-060
epic: E-EV
title: Harness zgodności sędziego z głosami właściciela (make eval)
status: done
depends_on: [T-059]
manual_review: false
---

## Cel
Każdą rolę oceniającą trzeba móc zmierzyć: jak często wskazuje tę samą puentę co właściciel.

## Zakres
- Komenda `make eval` uruchamiająca wskazanego oceniającego na zestawie z T-059.
- Adapter obecnego Critica jako punkt odniesienia (wygrywa puenta z wyższym `composite`).
- Raport tekstowy: liczba par, odsetek zgodności, koszt w tokenach.
- Opis użycia w `docs/`.

## Poza zakresem
- Uruchamianie w CI lub w `make test`.
- Automatyczna zmiana konfiguracji na podstawie wyniku.

## Kryteria akceptacji
- [x] raport podaje liczbę par, odsetek zgodności z głosami właściciela i koszt w tokenach
- [x] kolejność A/B jest losowana dla każdej pary
- [x] obecny Critic daje się uruchomić jako punkt odniesienia
- [x] komenda nie jest częścią `make test`, `make test-fast` ani CI i wymaga jawnie podanego klucza

## Testy
Testy jednostkowe liczenia zgodności i losowania kolejności na zamockowanym oceniającym; bez realnych wywołań.

## Blokada
