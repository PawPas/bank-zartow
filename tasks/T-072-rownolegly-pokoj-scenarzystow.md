---
id: T-072
epic: E-WR
title: Równoległy pokój scenarzystów
status: done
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
- [ ] etap kończy się sukcesem przy co najmniej K autorach z co najmniej jedną poprawną puentą; poniżej K kończy się błędem. Próg K liczy AUTORÓW z użyteczną odpowiedzią, nie liczbę wywołań ani puent; timeouty i błędy wywołań się nie liczą (D-TP-9)
- [ ] przy `K = 2` dwaj autorzy z poprawnymi wynikami i jeden timeout dają sukces etapu; jeden autor z ośmioma puentami i dwa timeouty kończą etap błędem (jeden użyteczny autor < K)
- [ ] etap nie podstawia innego dostawcy po błędzie lub timeoucie wywołania (brak automatycznego fallbacku, D-TP-9)
- [ ] przekroczenie budżetu czasu etapu przerywa oczekiwanie i używa zebranych odpowiedzi, jeśli pochodzą od co najmniej K autorów
- [ ] każdy kandydat jest zapisany z techniką i modelem swojego scenarzysty

## Testy
Testy z zaślepkami portu: częściowa porażka, poniżej K, limit współbieżności, budżet czasu (`StepVerifier` z wirtualnym czasem). Przy `K = 2`: test „dwaj autorzy z poprawnymi wynikami + jeden timeout → sukces” oraz „jeden autor z ośmioma puentami + dwa timeouty → błąd etapu” (próg liczy autorów, nie wywołania ani puenty).

## Blokada
