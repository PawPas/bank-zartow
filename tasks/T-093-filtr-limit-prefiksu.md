---
id: T-093
epic: E-FL
title: Filtr deterministyczny — limit powtarzalnych początków
status: todo
depends_on: [T-074]
manual_review: false
---

## Cel
Etap 3 ma ograniczać serie puent o tym samym szablonie otwarcia
(np. „Powiedziałem mu, że…”).

## Zakres
1. Klucz otwarcia: pierwsze `prefixWords` słów puenty po normalizacji
   (lowercase, bez interpunkcji, zredukowane spacje; polskie znaki zostają).
2. W puli kandydatów zostaje maksymalnie `maxPerPrefix` puent na klucz.
   O tym, które zostają, decyduje round-robin po autorach, żeby jeden
   mechanizm/autor nie zajął wszystkich miejsc dla danego klucza.
3. Puenty krótsze niż `prefixWords` słów nie podlegają limitowi.
4. Konfiguracja: `prefixWords` (domyślnie 2), `maxPerPrefix` (domyślnie 2).
5. Telemetria: liczba odrzuconych z tego powodu jako osobny licznik, bez
   treści.

## Poza zakresem
Podobieństwo semantyczne (embeddingi), zmiany promptów autorów.

## Kryteria akceptacji
- [ ] 6 puent zaczynających się od „Powiedziałem mu” → zostają 2, od
      różnych autorów, jeśli to możliwe
- [ ] „Powiedziałem mu,” i „powiedziałem mu” dają ten sam klucz
- [ ] odrzucenie z powodu prefiksu nie wpływa na warunek D-TP-9 liczony
      PRZED filtrem
- [ ] reguła działa w obu trybach (`classic` i `wide`)

## Testy
Jednostkowe: normalizacja klucza, limit, round-robin po autorach, puenty
krótsze niż `prefixWords`.

## Blokada
