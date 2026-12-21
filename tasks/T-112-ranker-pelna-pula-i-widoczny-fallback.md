---
id: T-112
epic: E-TR
title: Ranker na pełnej puli i widoczny fallback
status: todo
depends_on: [T-111]
manual_review: true
---

## Cel
Ranker z T-111 dostaje dziś tylko kandydatów z decyzją ACCEPT Critica, więc wybiera z garstki puent, które Critic i tak miał na górze, a jego awaria po cichu przywraca kolejność po `composite`. Ranker ma wybierać z całej puli po filtrze deterministycznym, a to, czy zadziałał, ma być widać w wyniku.

## Zakres
- Pula rankera w `WidePipelineOrchestrator` to wszyscy kandydaci, którzy przeszli filtr deterministyczny, z wyjątkiem tych z decyzją REJECT Critica. W szczególności trafiają do niej:
  - kandydaci z decyzją ACCEPT,
  - kandydaci z decyzją REVISE w oryginalnym brzmieniu,
  - najlepsza wersja po Doctorze dla kandydata REVISE, jeśli istnieje i nie dostała REJECT w ponownej ocenie (obok oryginału; wybór między nimi należy do rankera i jego reguły wariantów),
  - kandydaci z paczki, dla której wywołanie Critica się nie powiodło (bez oceny).
- Kandydat bez oceny Critica ma w sortowaniu po `composite` najniższą pozycję, a jego ukryta ocena AI pozostaje pusta.
- Przy `critic-enabled=false` ranker działa na całej puli po filtrze deterministycznym (dziś ta ścieżka zwraca pierwsze `max-count` puent bez rankera).
- `ranker-pool-size` pozostaje bezpiecznikiem: przy większej puli odpadają kandydaci o najniższym `composite`, a w pierwszej kolejności ci z REVISE i bez oceny.
- Domyślny `app.post.roles.ranker.timeout` zmieniony z `60s` na `120s`.
- Wynik działania rankera zapisywany przy generacji jako jedna z wartości: `APPLIED`, `FALLBACK_ERROR` (błąd albo timeout wywołania), `FALLBACK_EMPTY` (odpowiedź spoza formatu albo pusta lista), `SKIPPED` (ranker wyłączony albo pula jednego kandydata). Razem z nim zapisywana jest liczba kandydatów przekazanych do rankera.
- Oba pola trafiają do `generation_telemetry` (migracja Flyway) i do wyniku generacji zwracanego do UI.
- Fallback rankera logowany na poziomie `WARN` z identyfikatorem generacji i typem błędu, bez treści żartu.
- UI: przy wyniku `FALLBACK_ERROR` albo `FALLBACK_EMPTY` nad listą propozycji widoczna jest jedna linia informacji, że ranker nie zadziałał i kolejność pochodzi z ocen Critica.

## Poza zakresem
- Zmiana promptu rankera, jego modelu i poziomu thinkingu.
- Usunięcie albo zmiana Critica i Doctora; zmiana kryteriów i wag Critica.
- Zmiana domyślnego `max-per-mechanism`.
- Zapis decyzji Critica (ACCEPT / REVISE / REJECT) przy kandydacie.
- Tryb `classic`.

## Kryteria akceptacji
- [ ] kandydat z decyzją REVISE i niskim `composite`, wskazany przez rankera jako pierwszy, jest pierwszy w finale
- [ ] kandydat z decyzją REJECT nie trafia do rankera ani do finału
- [ ] dla kandydata REVISE z poprawną wersją po Doctorze do rankera trafia i oryginał, i ta wersja
- [ ] awaria jednej paczki Critica nie wyklucza jej kandydatów z puli rankera
- [ ] przy `critic-enabled=false` ranker dostaje całą pulę po filtrze deterministycznym i ustala finał
- [ ] przy puli większej niż `ranker-pool-size` odpadają kandydaci o najniższym `composite`
- [ ] udane wywołanie zapisuje `APPLIED` i liczbę kandydatów przekazanych do rankera
- [ ] timeout albo błąd wywołania zapisuje `FALLBACK_ERROR`, a finał powstaje po `composite`
- [ ] odpowiedź spoza formatu albo pusta lista zapisuje `FALLBACK_EMPTY`, a finał powstaje po `composite`
- [ ] `ranker-enabled=false` oraz pula jednego kandydata zapisują `SKIPPED`
- [ ] UI pokazuje informację o fallbacku tylko przy `FALLBACK_ERROR` i `FALLBACK_EMPTY`
- [ ] log fallbacku jest na poziomie `WARN` i nie zawiera treści żartu ani puent
- [ ] tryb `classic` działa jak dziś

## Testy
Testy `WidePipelineOrchestrator` na zaślepkach Critica, Doctora i rankera: skład puli dla ACCEPT / REVISE / REJECT, oryginał i wersja po Doctorze razem w puli, awaria paczki Critica, `critic-enabled=false`, przycięcie do `ranker-pool-size`, cztery wartości wyniku rankera. IT zapisu telemetrii z nowymi polami (migracja). Test frontendu: linia o fallbacku widoczna tylko przy dwóch wartościach fallbacku. Testy `classic` bez zmian.

## Blokada
