---
id: T-096
epic: E-RT
title: "Podgląd pełnej puli kandydatów writers-room (tryb wide)"
status: done
depends_on: []
manual_review: false
---

## Cel
Właściciel może zobaczyć pełną pulę puent wygenerowanych przez wszystkich
writerów w trybie `wide` (dziś widzi tylko finałowe, przefiltrowane
propozycje) — co odpadło i dlaczego, oraz jaki mechanizm je napisał.

## Kontekst
Tabela `generation_candidate` (pl.bankzartow.post) już przechowuje KAŻDEGO
kandydata z writers-room: `punchline`, `technique` (mechanizm autora, np.
ABSURD/GRA_SLOW/ANTYKLIMAKS/ODWROCENIE/HIPERKONKRET/CZARNY_HUMOR),
`rejectionStage`/`rejectionReason` (null = zaakceptowana/przeszła do puli
finałowej). Wypełniana WYŁĄCZNIE w trybie `wide` (classic jej nie używa —
`generationId` z trybu classic da pustą listę, to oczekiwane).

## Zakres
1. Nowy endpoint `GET /api/jokes/{jokeId}/alternate-endings/{generationId}/candidates`
   — zwraca listę `{text, mechanism, status: "ACCEPTED"|"REJECTED", rejectionStage, rejectionReason}`
   dla WSZYSTKICH wierszy `generation_candidate` tej generacji, w kolejności
   zapisu. `provider`/`model` NIE są zwracane (szczegół wewnętrzny, bez
   znaczenia dla użytkownika).
2. Autoryzacja identyczna jak przy SSE stream (T-094 fix): `jokeId` ze
   ścieżki musi zgadzać się z `GenerationJob.jokeId`, właściciel musi
   zgadzać się z `Principal`. Niezgodność → 404.
3. Pusta lista (tryb classic lub generacja bez zapisanych kandydatów) jest
   poprawną odpowiedzią 200, nie błędem.
4. UI: pod listą finałowych propozycji w `JokeDetails.tsx` nowy, domyślnie
   zwinięty przycisk/sekcja „Pokaż wszystkie puenty (N)” — pobiera dane
   leniwie (dopiero po kliknięciu, nie przy każdym renderze). Gdy lista
   pusta, przycisk się NIE pojawia (tryb classic). Każda pozycja pokazuje
   tekst, etykietę mechanizmu, i status: „Zaakceptowana” albo „Odrzucona:
   {rejectionReason}” (po polsku, zmapuj znane kody rejectionStage/Reason
   na czytelne etykiety — sprawdź `DeterministicCandidateFilter`/
   `applyMechanismLimit` dla pełnej listy możliwych powodów).
5. Stan sekcji (rozwinięta/dane) resetuje się przy nowej generacji, tak
   jak reszta stanu propozycji.

## Poza zakresem
- Ocena AI/Critica dla odrzuconych kandydatów (ta tabela jej nie ma —
  `generation_result`/ocena użytkownika dotyczy tylko kandydatów, które
  przeszły do finałowej puli, osobny mechanizm z T-094).
- Zmiana logiki filtrowania/przycięcia — czysto podgląd, bez wpływu na
  wybór.

## Kryteria akceptacji
- [ ] endpoint zwraca pełną pulę dla generacji `wide`, pustą listę dla `classic`
- [ ] niezgodność jokeId/właściciela → 404, zero danych
- [ ] UI: przycisk „Pokaż wszystkie puenty" jest zawsze widoczny po zakończeniu streamu (serwer nie ujawnia trybu pipeline do frontendu, więc pustka jest ujawniana dopiero po kliknięciu — pojawia się komunikat zamiast listy; jest to świadoma decyzja); leniwe pobranie
- [ ] etykiety statusu po polsku, czytelne powody odrzucenia
- [ ] reset stanu sekcji przy nowej generacji

## Testy
Backend: IT endpointu (wide z mieszanką accepted/rejected, classic pusty,
izolacja właściciela/żartu). Frontend: render sekcji (pusta/niepusta),
leniwe pobranie, mapowanie statusów, reset przy nowej generacji.
