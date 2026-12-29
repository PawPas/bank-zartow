---
id: T-144
epic: "Epik 2: Przygotowanie posta"
title: "Narzędzia AI dla szkicu publikacji (C4)"
status: blocked
depends_on: [T-142, T-137]
manual_review: true
---

## Cel
Dodać do edycji szkicu publikacji trzy przyciski AI: "Skróć wprowadzenie", "Rozwiń puentę" (gdy
jest zbyt krótka/sucha na pełną planszę) i "Zaproponuj 3 inne puenty", z podglądem różnic i
możliwością odrzucenia propozycji bez utraty oryginału — zgodnie ze SCOPE Epiku 2 ("propozycje
AI trafiają do alternatyw, nic nie jest nadpisywane bez decyzji użytkownika").

**[Dodane 2026-12-28, propozycja właściciela]:** "Rozwiń puentę" to NOWY wariant, symetryczny do
"Skróć" — nie był w pierwotnym SCOPE Epiku 2 ani w T-137 (Faza 4 planu wdrożenia), który
wymieniał tylko "Więcej takich", "Skróć", "Zmień mechanizm". Jeśli T-137 zostanie zatwierdzony i
zrealizowany bez "Rozwiń", ten task MUSI albo (a) poprosić o rozszerzenie T-137 o ten wariant
PRZED implementacją (zachowując D-W-5 — jeden wspólny kontrakt wariantu), albo (b) jeśli
właściciel się zgodzi na wyjątek, zbudować "Rozwiń" lokalnie w module `schedule` z jawną notatką
że to odstępstwo od zasady "jeden mechanizm wariantów" z D-W-5 — PREFEROWANE jest (a).

## BLOKADA — przeczytaj przed startem
Ten task **zależy od T-137 ("Warianty (API)")**, który jest częścią Fazy 4 innego, osobnego
planu (`docs/ETAP-2-plan-wdrozenia.md`), DZIŚ **NIEZATWIERDZONEGO** przez właściciela (otwarta
decyzja D-W-5: "Czy «Skróć» (B3) i punch-up (T-084) mają wspólną logikę?"). D-W-5 rekomenduje:
tak, jeden prompt i jeden kontrakt wariantu używany w obu miejscach — WŁAŚNIE DLATEGO "Skróć" i
"Rozwiń" w tym tasku (C4) mają być zbudowane NA T-137 (ewentualnie rozszerzonym o "Rozwiń"), a
nie jako osobny, równoległy mechanizm.

**NIE ROZPOCZYNAJ IMPLEMENTACJI tego taska, dopóki:**
1. Właściciel nie zatwierdzi Fazy 4 (D-W-5) tamtego planu, I
2. T-137 (z wariantem "Rozwiń" uwzględnionym w jego zakresie, patrz wyżej) nie zostanie
   zaimplementowany i zmergowany (status `done`).

Jeśli presja czasowa wymaga "Skróć"/"Rozwiń" wcześniej — to osobna decyzja właściciela do
podjęcia jawnie (nie domyślnie), bo oznacza budowę DRUGIEGO mechanizmu wariantów równolegle do
T-137, co D-W-5 chce wprost uniknąć.

## Zakres (do realizacji PO odblokowaniu)
- "Skróć wprowadzenie" — wywołanie wariantu "Skróć" z T-137 (wspólny prompt/kontrakt), na
  TEKŚCIE SZKICU (T-141), nie na żywej treści żartu w Banku.
- "Rozwiń puentę" — wywołanie wariantu "Rozwiń" (patrz notatka w Cel) na PUENCIE szkicu, gdy
  zbyt krótka/sucha — kryterium "zbyt krótka" DO DOPRECYZOWANIA z właścicielem przy pisaniu
  T-137 (np. próg liczby znaków, czy to twardy limit czy tylko podpowiedź widoczna zawsze).
- "Zaproponuj 3 inne puenty" — reużycie istniejącego mechanizmu reaktywnych propozycji
  (`AlternateEndingsService`/SSE, T-010/011/038) na kontekście szkicu.
- Podgląd różnic (diff tekstu przed/po) PRZED zaakceptowaniem propozycji — dotyczy WSZYSTKICH
  trzech narzędzi (Skróć/Rozwiń/3 puenty).
- Odrzucenie propozycji NIE zmienia oryginalnego tekstu szkicu w żaden sposób (sprawdzić, że to
  zwykłe odrzucenie stanu w UI, bez zapisu do backendu, podobnie jak odrzucanie w "Propozycjach
  AI" T-121).

## Poza zakresem
- Sam T-137 (osobny task, osobna zgoda właściciela) — w tym decyzja czy "Rozwiń" wchodzi do
  jego zakresu (patrz notatka w Cel).
- Zmiana żywej treści żartu w Banku (narzędzia AI działają TYLKO na szkicu).

## Kryteria akceptacji (do zweryfikowania po odblokowaniu)
- [ ] T-137 jest `done` PRZED startem tego taska (sprawdzić `tasks/T-137-*.md` status), a jego
      zakres obejmuje wariant "Rozwiń" (albo jawna zgoda właściciela na lokalny wyjątek)
- [ ] "Skróć"/"Rozwiń"/"3 puenty" używają wspólnego mechanizmu z T-137 (nie duplikują promptu)
- [ ] podgląd różnic widoczny przed akceptacją, dla wszystkich trzech narzędzi
- [ ] odrzucenie propozycji nie zostawia śladu w backendzie (brak zapisu odrzuconej treści)
- [ ] oryginalny tekst szkicu nienaruszony dopóki autor jawnie nie zaakceptuje propozycji
- [ ] mock AI używany TYLKO w testach i trybie lokalnym; produkcja korzysta z realnego
      dostawcy wg istniejącej konwencji (D3, budżet 10 USD/miesiąc + strażnik 100 USD)

## Testy
IT z atrapą AI (mock LlmPort, zgodnie z konwencją projektu — "Writer nigdy nie może być
wyłączony" dotyczy ról pipeline'u generacji głównego żartu, nie tego narzędzia pomocniczego;
mock tu jest wyłącznie dla testów, nie dla produkcji). Vitest+RTL: podgląd różnic (dla
Skróć/Rozwiń/3 puenty), odrzucenie propozycji bez zmiany oryginału.
