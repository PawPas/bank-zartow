---
id: T-081
epic: E-TR
title: Orkiestracja turnieju sędziów
status: todo
depends_on: [T-063, T-067, T-077, T-078, T-079, T-111]
manual_review: false
---

## Cel
O kolejności finalistów mają decydować mecze parami oceniane przez panel sędziów.

## Zakres
- Pula wejściowa turnieju to lista zwrócona przez ranker z T-111, w jego kolejności jako sile startowej.
- Rundy w systemie szwajcarskim: pary dobierane według bieżącej siły, bez powtórek.
- Mecze rundy równolegle z limitem współbieżności; każdy mecz ocenia panel z konfiguracji (domyślnie 2 sędziów, 4 rundy).
- Limit liczby wywołań i czasu turnieju.
- Ranking końcowy z T-079; zdarzenie etapu z T-067.

## Poza zakresem
- Punch-up (E-PU).
- Reprezentanci klastrów (T-082).
- Włączenie trybu (T-083).

## Kryteria akceptacji
- [ ] żadna para nie gra dwa razy w jednym turnieju
- [ ] sędzia meczu pochodzi od innego dostawcy niż autorzy obu puent, gdy konfiguracja na to pozwala
- [ ] osiągnięcie limitu wywołań albo czasu kończy turniej rankingiem z dotychczasowych meczów
- [ ] wszystkie mecze są zapisane w `judge_match`
- [ ] pula jednego kandydata kończy turniej bez meczów

## Testy
Testy na zaślepkach sędziów: brak powtórek, dobór sędziego, limity, pula 1 i 2 kandydatów; `StepVerifier` z wirtualnym czasem.

## Blokada
