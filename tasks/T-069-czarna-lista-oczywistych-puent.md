---
id: T-069
epic: E-WR
title: Czarna lista oczywistych puent z Analyzera
status: done
depends_on: [T-055]
manual_review: false
---

## Cel
Najbardziej przewidywalne zakończenia mają być znane z góry, żeby scenarzyści ich unikali, a filtr je odrzucał.

## Zakres
- Analyzer zwraca do 5 najbardziej przewidywalnych zakończeń; nowe pole w `JokeAnalysis`.
- Nowa wersja promptu Analyzera w pliku (`analyzer/v2`).

## Poza zakresem
- Użycie listy w Writerze (T-070) i filtrze (T-074).
- Zmiana doradczego charakteru Analyzera.

## Kryteria akceptacji
- [ ] `JokeAnalysis` zawiera od 0 do 5 przewidywalnych zakończeń
- [ ] błąd, timeout albo brak listy nie przerywa pipeline'u, jak dziś
- [ ] poprzednia wersja promptu pozostaje w repozytorium

## Testy
`JokeAnalyzerRoleTest`: parsowanie listy, ponad 5 pozycji, brak pola.

## Blokada
