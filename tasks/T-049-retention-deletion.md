---
id: T-049
epic: E-AR
title: Retencja i usuwanie danych Areny
status: todo
depends_on: [T-040, T-043]
manual_review: true
---

## Cel
Ustalić i wdrożyć zasadę przechowywania/usuwania niewybranych kandydatów, zarchiwizowanych
wersji i historii głosowania (brief §10), z zachowaniem integralności replayu.

## Decyzja właściciela wymagana PRZED tym taskiem
- D-AR-5: okres retencji niewybranych propozycji AI — do ustalenia przed startem tego taska
  (nie blokuje T-037..T-048).

## Zakres (do dopracowania po D-AR-5)
- Mechanizm usuwania/anonimizacji `joke_candidate` po okresie retencji dla kandydatów, które
  nigdy nie zostały zapisane do Banku i nie mają żadnego `joke_comparison` (bezpieczne do
  usunięcia bez wpływu na historię ocen).
- Dla kandydatów Z historią ocen: usunięcie treści nie może unieważnić `user_joke_rating` —
  albo zachować treść dopóki istnieje powiązana historia, albo zanonimizować treść a zachować
  rating (do decyzji z właścicielem przy implementacji).
- Replay (T-043) po usunięciu/anonimizacji musi dawać ten sam wynik rankingu — nie przywracać
  usuniętej prywatnej treści.

## Poza zakresem
- UI do ręcznego zarządzania retencją — automatyczny mechanizm w MVP, bez przycisku w UI.

## Kryteria akceptacji
- [ ] kandydaci bez historii ocen i poza retencją są usuwani/anonimizowani automatycznie
- [ ] kandydaci z historią ocen zachowują integralność rankingu po retencji
- [ ] replay po zadziałaniu retencji wciąż daje spójny wynik

## Testy
- Test integracyjny: kandydat bez historii → usunięty po retencji; kandydat z historią →
  rating nienaruszony.
