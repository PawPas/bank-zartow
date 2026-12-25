---
id: T-116
epic: E1
title: Autosave treści żartu z kolejką i szkicem w sesji
status: done
depends_on: [T-115]
manual_review: true
---

## Cel
Zapis treści żartu ma się dziać automatycznie po chwili bezczynności, bez utraty danych przy
nawigacji, błędzie sieci czy zamknięciu karty — i bez usuwania działającego zapisu ręcznego.

## Zakres
- `useJokeEditor` (z T-115): autosave po 1,5 s bezczynności od ostatniej zmiany tekstu (debounce).
- Kolejkowanie: jeśli kolejna zmiana przychodzi zanim poprzedni autosave wystartował, debounce się
  resetuje; jeśli zmiana przychodzi W TRAKCIE trwającego zapisu, kolejny zapis czeka na zakończenie
  bieżącego i startuje z aktualnym tekstem (nie gubi żadnej zmiany, nie wysyła zapytań równolegle
  dla tego samego żartu).
- Widoczny stan zapisu w UI: „Zapisywanie…”, „Zapisano”, „Błąd zapisu” — krótki, nienachalny
  wskaźnik przy polu edycji.
- Przed opuszczeniem widoku szczegółów (powrót do listy) lub zmianą zakładki (Bank/Arena) — jeśli
  jest nieszisany szkic, dokończyć zapis przed nawigacją (albo, jeśli to nierealne technicznie w
  danym miejscu, zablokować nawigację do zakończenia zapisu — wybierz prostsze podejście zgodne z
  resztą apki i opisz decyzję w PR).
- Przy błędzie zapisu (sieć, 5xx): zachować szkic lokalnie, pokazać przycisk „Ponów” i opcję
  świadomego odrzucenia zmian („Odrzuć zmiany” — wraca do ostatniej zapisanej wersji z serwera).
  Żadnych cichych utrat danych.
- Kopia szkicu w `sessionStorage`, kluczowana `(ownerUserId albo sessionId, jokeId, version)` —
  jeśli użytkownik odświeży stronę lub wróci do tego samego żartu w tej samej karcie przed
  zapisaniem, szkic jest przywracany. Czyszczona po udanym zapisie i przy wylogowaniu.
- Zachowany działający zapis ręczny (przycisk/skrót, jeśli istnieje) — autosave go nie zastępuje,
  tylko uzupełnia.

## Poza zakresem
- Integracja z generacją AI i jej wersją (T-117).
- Pełna synchronizacja offline (poza wyceną wg dokumentu źródłowego).
- UI rozwiązywania konfliktu wersji poza prostym komunikatem.

## Kryteria akceptacji
- [ ] zmiana tekstu i 1,5 s bezczynności wywołuje dokładnie jeden zapis
- [ ] kolejna zmiana w trakcie trwającego zapisu nie gubi danych — po zakończeniu bieżącego
      zapisu startuje kolejny z aktualnym tekstem
- [ ] nawigacja do listy lub zmiana zakładki z nieszisanym szkicem kończy zapis przed przejściem
      (albo je blokuje do zakończenia zapisu — zgodnie z przyjętym podejściem)
- [ ] błąd zapisu zachowuje szkic, pokazuje „Ponów” i „Odrzuć zmiany”, nie usuwa tekstu po cichu
- [ ] szkic w `sessionStorage` jest powiązany z kontem, żartem i wersją; odświeżenie strony przed
      zapisaniem przywraca szkic
- [ ] udany zapis czyści szkic z `sessionStorage`
- [ ] wylogowanie czyści wszystkie szkice z `sessionStorage`

## Testy
Testy `useJokeEditor`: debounce 1,5 s (fake timers), kolejkowanie zmiany podczas trwającego
zapisu, błąd sieci zachowuje szkic i oferuje ponowienie/odrzucenie, zapis przed nawigacją
(symulacja odmontowania/zmiany zakładki), odczyt i zapis `sessionStorage`, czyszczenie po
sukcesie i przy wylogowaniu. Test e2e mobilny (Playwright, jeśli skonfigurowany w repo; w
przeciwnym razie test RTL symulujący scenariusz): zmiana wstępu, autosave, nawigacja z powrotem.

## Blokada
