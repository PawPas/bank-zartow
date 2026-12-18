---
id: T-055
epic: E-EV
title: Prompty ról w plikach z wersją
status: done
depends_on: []
manual_review: false
---

## Cel
Wersja promptu ma być znana przy każdym kandydacie i wywołaniu, żeby dało się porównywać konfiguracje pipeline'u.

## Zakres
- `SYSTEM_PROMPT` ról Analyzer, Writer, Critic i Doctor przeniesiony do `backend/src/main/resources/prompts/<rola>/v1.txt`.
- Loader promptów zwraca treść i identyfikator wersji (np. `writer/v1`).
- Wersja promptu Writera trafia do `joke_candidate.prompt_version` przy zapisie kandydata AI (dziś zawsze `null`).

## Poza zakresem
- Jakakolwiek zmiana treści promptów.
- Edycja promptów w czasie działania aplikacji.

## Kryteria akceptacji
- [ ] treść każdego promptu jest identyczna z dotychczasową stałą w kodzie
- [ ] nowy kandydat AI ma wypełnione `prompt_version`
- [ ] brak pliku promptu zatrzymuje start aplikacji z czytelnym komunikatem

## Testy
Test porównujący wczytany prompt z dotychczasową treścią dla każdej roli; test startu bez pliku; IT zapisu `prompt_version`.

## Blokada
