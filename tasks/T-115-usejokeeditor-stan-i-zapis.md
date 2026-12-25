---
id: T-115
epic: E1
title: Wydzielenie stanu edytora żartu do useJokeEditor
status: todo
depends_on: [T-014]
manual_review: true
---

## Cel
Dziś stan edycji treści żartu i operacja zapisu żyją bezpośrednio w `JokeDetails`. Przed dodaniem
autosave (T-116) i integracji z generacją AI (T-117) trzeba wydzielić je do osobnego hooka
`useJokeEditor`, żeby logika zapisu była testowalna w izolacji i odporna na wyścigi między
żądaniami (spóźniona odpowiedź nie może nadpisać nowszego tekstu wpisanego w międzyczasie).

## Zakres
- Nowy hook `useJokeEditor(jokeId, initialContent, initialVersion)` w `frontend/src/joke/` —
  trzyma `content` (edytowalny tekst), `version` (ostatnia znana wersja z serwera), stan zapisu
  (`idle | saving | saved | conflict | error`), funkcję `save()` (ręczny zapis przez `PUT
  /api/jokes/{id}` z `{content, version}`, istniejący klient API z T-014).
- Ochrona przed wyścigiem: każde wywołanie `save()` dostaje rosnący numer sekwencyjny; jeśli
  odpowiedź z serwera wraca dla zapisu, który NIE jest już najnowszym w locie (bo użytkownik
  zdążył wysłać kolejny zapis zanim poprzedni wrócił), odpowiedź starszego zapisu jest ignorowana
  — nie nadpisuje `content` ani `version` nowszym/starszym stanem. Decyduje kolejność WYSŁANIA,
  nie powrotu.
- Edycja w trakcie trwającego żądania: użytkownik może dalej pisać, gdy poprzedni `save()` jeszcze
  nie wrócił — nowy tekst nie jest blokowany ani nadpisywany przez powrót poprzedniego żądania.
- Konflikt wersji (`409`) ustawia stan `conflict`, NIE nadpisuje lokalnego `content` automatycznie
  — decyzję co dalej (nadpisać czy odświeżyć) zostawiamy kolejnym taskom/UI.
- `JokeDetails` używa nowego hooka zamiast własnego stanu; zachowanie widoczne dla użytkownika
  (ręczny zapis, komunikat konfliktu) bez regresji względem T-014.

## Poza zakresem
- Autosave po bezczynności, kolejkowanie, szkic w sesji przeglądarki (T-116).
- Integracja z uruchomieniem generacji AI i oczekiwaną wersją (T-117).
- UI do rozwiązywania konfliktu (zostaje prosty komunikat jak dziś, bez nowych przycisków).

## Kryteria akceptacji
- [ ] `useJokeEditor` eksportuje `content`, `version`, `saveStatus`, `save()`, `setContent()`
- [ ] spóźniona odpowiedź starszego zapisu NIE nadpisuje nowszego tekstu wpisanego w międzyczasie
- [ ] spóźniona odpowiedź starszego zapisu NIE nadpisuje `version` ustawionej przez nowszy, już
      zakończony zapis
- [ ] edycja tekstu w trakcie trwającego żądania zapisu działa bez blokowania pola tekstowego
- [ ] konflikt wersji (`409`) ustawia `saveStatus === "conflict"` i nie zmienia `content`
- [ ] `JokeDetails` zachowuje się jak dziś z perspektywy użytkownika (ręczny zapis, komunikat
      konfliktu po polsku)

## Testy
Testy hooka (Vitest + `@testing-library/react-hooks` albo `renderHook`): dwa zapisy wysłane pod
rząd, starszy wraca jako drugi — stan końcowy odpowiada nowszemu; edycja podczas trwającego
zapisu; konflikt wersji nie nadpisuje treści. Testy `JokeDetails` (RTL) bez regresji względem
istniejących testów T-014.

## Blokada
