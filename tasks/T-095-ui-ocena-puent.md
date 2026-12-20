---
id: T-095
epic: E-RT
title: "UI: ocena puent AI z odsłonięciem oceny Critica"
status: todo
depends_on: [T-094]
manual_review: false
---

## Cel
Na liście propozycji AI użytkownik ocenia każdą puentę (1-5) przed wyborem
finałowej. Po ocenie danej puenty jej ocena AI zostaje widoczna obok.

## Zakres
- `streamAlternateEndings`/`onProposal` w `frontend/src/api/client.ts`
  muszą przekazywać `candidateId` do wywołującego (dziś callback dostaje
  tylko `text` — SSE event `proposal` już niesie `candidateId`, trzeba go
  przepuścić przez `SseCallbacks.onProposal`).
- `JokeDetails.tsx`: lista propozycji (`ai-proposals`) — każda pozycja
  dostaje widget oceny 1-5 (np. 5 przycisków/gwiazdek). Przed oceną: brak
  wzmianki o ocenie AI. Po wysłaniu oceny (wywołanie nowego
  `rateCandidate(jokeId, candidateId, score)` w `client.ts`): widget oceny
  blokuje się na wybranej wartości, obok pojawia się odsłonięta ocena AI
  zwrócona przez backend (albo informacja "brak oceny AI" gdy pole jest
  puste).
- Stan oceny/odsłonięcia trzymany per `candidateId` w komponencie — nie
  globalnie, nie w local storage (odśwnotowanie strony może zresetować,
  backend jest źródłem prawdy przy ponownym wejściu — ale UWAGA: dzisiejszy
  widok NIE pokazuje ponownie starych propozycji po odświeżeniu, to
  akceptowalne, poza zakresem przywracania historii ocen po reload).

## Poza zakresem
- Ekran/raport rozbieżności (backend endpoint z T-094 już istnieje, UI do
  jego przeglądania to osobny, przyszły task).
- Zmiana wyboru finałowej puenty (`selectPunchline`) — ocena jest
  niezależna od wyboru.

## Kryteria akceptacji
- [ ] każda propozycja na liście ma widget oceny 1-5, ocena AI niewidoczna
      przed wysłaniem oceny
- [ ] po wysłaniu oceny danej puenty jej ocena AI (lub informacja o braku)
      pojawia się natychmiast, bez przeładowania strony
- [ ] ocena jednej puenty nie wpływa na widoczność oceny AI pozostałych
      (odsłonięcie jest per-puenta)
- [ ] testy komponentu: stan przed/po ocenie, obsługa braku oceny AI,
      niezależność między propozycjami

## Testy
Testy jednostkowe/komponentowe (vitest + testing-library, wzorem
istniejących testów `JokeDetails.test.tsx`).

## Blokada
T-094 (backend musi dostarczać `candidateId` w SSE, endpoint oceny i pole
`aiScore`).
