---
id: T-070
epic: E-WR
title: Writer sparametryzowany mechanizmem komediowym
status: todo
depends_on: [T-069]
manual_review: false
---

## Cel
Różne mechanizmy humoru dają różne puenty; jeden Writer z jednym promptem zawęża pulę.

## Zakres
- Parametry wywołania Writera: mechanizm (absurd, gra słów, antyklimaks, odwrócenie, hiperkonkret, czarny humor) i liczba propozycji.
- Czarna lista z T-069 przekazywana w wiadomości użytkownika jako dane.
- Nowa wersja promptu Writera w pliku.

## Poza zakresem
- Równoległe uruchamianie wielu writerów (T-072).
- Personalizacja przykładami (T-090).

## Kryteria akceptacji
- [ ] bez parametrów Writer zachowuje się jak dziś (do 3 propozycji)
- [ ] z parametrami zwraca do żądanej liczby propozycji z nazwą mechanizmu
- [ ] czarna lista trafia do wiadomości użytkownika, nie do promptu systemowego

## Testy
`WriterRoleTest`: budowa wiadomości z mechanizmem i czarną listą, limit liczby, zgodność wsteczna.

## Blokada
