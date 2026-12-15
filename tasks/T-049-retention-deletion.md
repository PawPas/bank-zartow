---
id: T-049
epic: E-AR
title: Retencja i usuwanie danych Areny
status: done
depends_on: [T-040, T-043]
manual_review: true
---

## Cel
Ustalić i wdrożyć zasadę przechowywania/usuwania niewybranych kandydatów, zarchiwizowanych
wersji i historii głosowania (brief §10), z zachowaniem integralności replayu.

## Decyzja właściciela
- D-AR-5 (ustalone 2026-12-15): okres retencji niewybranych propozycji AI = **7 dni** od
  `created_at`.
- Dopracowanie zakresu po D-AR-5 — trzy kategorie kandydatów:
  1. **Zapisani do Banku** (powiązani przez T-039: istnieje odpowiadająca `punchline`/`joke` z
     tym samym `content_hash`, albo świadomie ustalona flaga powiązania) — retencja ich NIE
     dotyczy, niezależnie od wieku. To świadomie zachowana treść użytkownika.
  2. **Niezapisani do Banku, bez żadnej historii ocen** (brak `joke_comparison`) — po 7 dniach
     fizycznie usuwani (`DELETE`), bo nic ich nie referencjonuje.
  3. **Niezapisani do Banku, z historią ocen** (zagrali w Arenie, ale nie zapisani) — po 7
     dniach treść jest **anonimizowana** (`setup`/`punchline` → stały placeholder), rating
     (`user_joke_rating`) pozostaje nienaruszony.

## Zakres
- Mechanizm usuwania/anonimizacji `joke_candidate` po 7 dniach, zgodnie z 3 kategoriami wyżej.
- Replay (T-043) po usunięciu/anonimizacji musi dawać ten sam wynik rankingu — nie przywracać
  usuniętej prywatnej treści.

## Poza zakresem
- UI do ręcznego zarządzania retencją — automatyczny mechanizm w MVP, bez przycisku w UI.

## Kryteria akceptacji
- [x] kandydaci bez historii ocen i poza retencją są usuwani/anonimizowani automatycznie
- [x] kandydaci z historią ocen zachowują integralność rankingu po retencji
- [x] replay po zadziałaniu retencji wciąż daje spójny wynik

## Testy
- Test integracyjny: kandydat bez historii → usunięty po retencji; kandydat z historią →
  rating nienaruszony.
