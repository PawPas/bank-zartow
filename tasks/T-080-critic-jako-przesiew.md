---
id: T-080
epic: E-TR
title: Critic jako przesiew przed turniejem
status: blocked
depends_on: [T-073]
manual_review: false
---

## Cel
Critic ma tanio zawęzić pulę przed turniejem, a nie decydować o finale.

## Zakres
- Krok przesiewu: Critic ocenia pulę w paczkach; odpadają REJECT i błędny typ odpowiedzi (T-033).
- Kolejność zawężania chroni różnorodność przed odcięciem do limitu (domyślnie 16):
  1) odrzuć niepoprawne teksty (REJECT, błędny typ odpowiedzi),
  2) wybierz reprezentantów klastrów/grup (gdy klastrowanie z T-082 jest dostępne),
  3) dopiero wtedy dopełnij pulę według `composite` do limitu.
  Bez tej kolejności miejsca 1–16 z wariantami pomysłu A wypchnęłyby B i C z miejsc 17–18,
  a T-082 już ich nie odzyska.
- Klastrowanie jest opcjonalne: bez wektorów/embeddingów przesiew działa (dopełnia pulę po `composite`).
- Pula zawężana do rozmiaru z konfiguracji, domyślnie 16, według `composite`.
- Powód odrzucenia zapisywany w `generation_candidate`.

## Poza zakresem
- Zmiana zachowania Critica w trybie `classic`.
- Zmiana kryteriów i wag Critica.

## Kryteria akceptacji
- [ ] po przesiewie pula ma najwyżej skonfigurowany rozmiar
- [ ] kandydat REJECT albo z błędnym typem odpowiedzi nie przechodzi dalej
- [ ] przy włączonym klastrowaniu najpierw odrzucane są niepoprawne teksty, potem wybierani reprezentanci grup, a na końcu pula dopełniana po `composite`
- [ ] scenariusz 16×A + 1×B + 1×C: niszowe pomysły B i C przechodzą przesiew do puli (domyślnie 16) i nie są odcięte przez warianty A. Dobór finałowej trójki różnych pomysłów to odpowiedzialność T-082, nie T-080
- [ ] bez wektorów/embeddingów przesiew działa (klastrowanie opcjonalne)
- [ ] w trybie `classic` Critic działa jak dziś
- [ ] błąd Critica dla jednej paczki nie odrzuca kandydatów z pozostałych paczek

## Testy
Testy przesiewu na zaślepce Critica: rozmiar puli, odrzucenia, błąd paczki; test z przypisanymi grupami 16×A + 1×B + 1×C → B i C przechodzą przesiew do puli (16) i nie są odcięte; osobny test działania bez wektorów/embeddingów; testy `classic` bez zmian.

## Blokada
Zastąpiony przez T-111 (decyzja właściciela D-TP-10, 2026-12-21): przesiew przed turniejem robi ranker listowy, nie Critic. Task nie będzie realizowany; plik zostaje dla historii. (Pierwotna propozycja wskazywała T-110, ale ten numer był już zajęty przez zmergowany task "ocena Critica dla wszystkich zaakceptowanych kandydatów" — nowy task ma numer T-111.)
