---
id: T-072
epic: E-WR
title: Równoległy pokój scenarzystów
status: todo
depends_on: [T-063, T-070, T-071]
manual_review: false
---

## Cel
Pula kandydatów ma pochodzić od wielu scenarzystów z różnymi mechanizmami i modelami naraz.

## Zakres
- Lista scenarzystów w konfiguracji: mechanizm, rola modelu, liczba propozycji; domyślnie 6 po 8 puent.
- Równoległe wywołania przez `Flux.merge` z limitem współbieżności.
- Budżet czasu etapu.
- Zapis całej puli do `generation_candidate`.

## Poza zakresem
- Filtr i selekcja puli.
- Włączenie nowego trybu (T-073).

## Kryteria akceptacji
- [ ] scenarzyści są wywoływani równolegle, nie więcej niż limit współbieżności naraz
- [ ] etap kończy się sukcesem przy co najmniej K odpowiedziach z N; poniżej K kończy się błędem
- [ ] przekroczenie budżetu czasu etapu przerywa oczekiwanie i używa zebranych odpowiedzi, jeśli jest ich co najmniej K
- [ ] każdy kandydat jest zapisany z techniką i modelem swojego scenarzysty

## Testy
Testy z zaślepkami portu: częściowa porażka, poniżej K, limit współbieżności, budżet czasu (`StepVerifier` z wirtualnym czasem).

## Blokada
