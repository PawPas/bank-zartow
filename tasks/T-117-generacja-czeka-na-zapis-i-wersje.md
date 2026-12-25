---
id: T-117
epic: E1
title: Generacja AI czeka na zapis i używa utrwalonej wersji
status: todo
depends_on: [T-116]
manual_review: true
---

## Cel
Dziś generacja alternatywnych puent może wystartować z treścią, która jeszcze nie jest zapisana
na serwerze (wyścig między edycją a wysłaniem do modelu). Uruchomienie AI ma czekać na zakończenie
zapisu, przekazywać oczekiwaną wersję i serwer ma ją zweryfikować przed utworzeniem zlecenia —
żeby model zawsze pracował na treści, która naprawdę jest zapisana.

## Zakres
- W `client.ts` i w obsłudze startu generacji (komponent odpowiedzialny za przycisk/akcję
  uruchomienia AI, prawdopodobnie `JokeDetails`): przed wywołaniem endpointu startu generacji
  zaczekać na zakończenie bieżącego zapisu z `useJokeEditor` (jeśli trwa albo jest zakolejkowany).
  Jeśli zapis zakończy się konfliktem (`409`) albo błędem — NIE wołać modelu, pokazać komunikat,
  zablokować start do czasu rozwiązania.
- Żądanie startu generacji przekazuje oczekiwaną `version` (tę, z którą zapis się zakończył).
  Backend (endpoint startu generacji) sprawdza tę wersję przeciw aktualnej wersji żartu w bazie
  PRZED utworzeniem zlecenia generacji — niezgodność → `409`, zlecenie nie powstaje.
- Zlecenie generacji, raz utworzone, używa treści z chwili utworzenia (utrwalonej wersji) nawet
  jeśli użytkownik zdąży edytować żart ponownie zanim generacja się zakończy — kolejna edycja nie
  wpływa na już trwające zlecenie.
- Debounce podwójnego kliknięcia: dwa szybkie kliknięcia przycisku startu generacji tworzą
  dokładnie JEDNO zlecenie (blokada przycisku na czas trwania żądania startu, nie całej generacji).

## Poza zakresem
- Zmiana samego pipeline'u generacji (Analyzer/Writer/Critic/Ranker) — to tylko warstwa
  startowa/wersjonowania wejścia.
- UI rozwiązywania konfliktu poza prostym komunikatem blokującym.

## Kryteria akceptacji
- [ ] start generacji czeka na zakończenie trwającego/zakolejkowanego zapisu przed wywołaniem
      endpointu startu
- [ ] konflikt wersji albo błąd zapisu BLOKUJE wywołanie modelu (zero zlecenia tworzonego)
- [ ] żądanie startu przekazuje wersję zapisaną na serwerze; backend odrzuca (`409`) start z
      nieaktualną wersją, bez tworzenia zlecenia
- [ ] zlecenie utworzone z wersją V używa treści z chwili V, nawet jeśli żart zostanie potem
      edytowany i zapisany jako V+1 zanim generacja się zakończy
- [ ] dwa szybkie kliknięcia przycisku startu tworzą dokładnie jedno zlecenie

## Testy
Test frontendowy z atrapą modelu/API: zmiana wstępu, natychmiastowe uruchomienie AI — sprawdzić
PRZESŁANĄ treść i wersję (test z pliku źródłowego — "zmienić wstęp, od razu uruchomić AI i
sprawdzić w teście z atrapą modelu przesłany tekst"). IT backendu: start generacji z nieaktualną
wersją → `409`, zero zlecenia w bazie; start z aktualną wersją → zlecenie utworzone; edycja po
utworzeniu zlecenia nie zmienia treści już trwającej generacji. Test podwójnego kliknięcia (RTL):
dwa szybkie kliknięcia → jedno wywołanie endpointu startu.

## Blokada
