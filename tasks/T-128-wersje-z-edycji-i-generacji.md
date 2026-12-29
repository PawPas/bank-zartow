---
id: T-128
epic: "Etap 2: Warsztat autora (Faza 2)"
title: "Wersje z edycji i generacji"
status: todo
depends_on: [T-124]
manual_review: true
---

## Cel
Dziś `joke_version` (T-123) zapisuje migawkę tylko PRZED wyborem/przywróceniem puenty. Edycja
treści w edytorze (autosave, T-116/117) i start generacji NIE tworzą żadnej wersji — jeśli autor
zepsuje tekst w trakcie wielu autosave'ów, nie ma do czego wrócić poza ostatnim jawnym wyborem
puenty. Ten task rozszerza mechanizm wersjonowania o dwa nowe triggery: sesję edycji i start
generacji.

## Kontekst
`useJokeEditor.ts` (T-115/116/117): debounce autosave 1,5s po ostatniej zmianie,
`flushPendingSave()` wymusza natychmiastowy zapis. `JokeVersionService.snapshot(joke, reason)`
(T-123) — istniejący mechanizm zapisu migawki w tej samej transakcji co mutacja.
`generation_job` (V13): `joke_id`, `input_version_hash` (T-126: SHA-256), BRAK pola wersji
wejściowej.

## Zakres
1. **Sesja edycji → jedna wersja**: pierwszy autosave po co najmniej 10 minutach bez zapisu (albo
   pierwszy autosave w ogóle dla tego żartu) zapisuje migawkę ze STANEM SPRZED tej zmiany
   (`reason="BEFORE_EDIT_SESSION"`), ZANIM nowa treść zostanie zapisana. Kolejne autosave'y w
   ciągu tych samych 10 minut NIE tworzą nowych wersji (dziesięć autosave'ów pod rząd w oknie
   10 min = jedna wersja). Okno 10 min liczone od CZASU OSTATNIEGO ZAPISU (nie od początku sesji
   — przesuwające się okno, zgodnie z tabelą planu "nowa sesja po 10 min bez zapisu").
2. **Przycisk "Zapisz wersję"**: jawne wywołanie przez autora, zapisuje migawkę NIEZALEŻNIE od
   okna 10 min (nawet jeśli ostatni autosave był sekundę temu), `reason="MANUAL_SAVE"`.
3. **Start generacji zapisuje wersję wejściową**: `AlternateEndingSseController.startGeneration`
   (lub serwis generacji) PRZED wystartowaniem zlecenia zapisuje migawkę biężącego stanu żartu
   (`reason="BEFORE_GENERATION"`), a `generation_job` dostaje nową kolumnę `input_joke_version_id`
   (BIGINT, NULLABLE — stare wiersze przed tym taskiem mają `NULL`) wskazującą tę migawkę
   (BEZ FK, luzna referencja wzorem reszty projektu).
4. Migracja: `ALTER TABLE generation_job ADD COLUMN input_joke_version_id BIGINT;` — JEDNA nowa
   kolumna, NULLABLE, bez wartości domyślnej.

## Poza zakresem
- Podział `JokeDetails.tsx` (T-129).
- Pochodzenie puenty/propozycji (T-130).
- UI historii wersji nie wymaga zmian (T-125 już obsługuje listę wersji niezależnie od ich
  liczby/przyczyny — nowe `reason` wartości po prostu pojawią się na liście, UI je już renderuje
  ogólnie, SPRAWDŹ czy potrzebne jest dopisanie tłumaczenia PL dla nowych `reason` w
  `JokeVersionHistory.tsx`, T-125).

## Kryteria akceptacji
- [ ] dziesięć autosave'ów pod rząd w oknie 10 minut tworzy DOKŁADNIE JEDNĄ wersję (migawkę
      sprzed pierwszej z tych zmian)
- [ ] autosave PO przerwie >10 minut od ostatniego zapisu tworzy NOWĄ wersję (nowe okno)
- [ ] przycisk "Zapisz wersję" tworzy migawkę niezależnie od okna czasowego
- [ ] start generacji zapisuje `input_joke_version_id` w `generation_job`; stare wiersze (przed
      tą migracją) mają `NULL` i aplikacja się na tym nie wywraca (nullable, odczyt bezpieczny)
- [ ] migracja dodaje WYŁĄCZNIE nową kolumnę, NIE rusza V13/V24/V25 (sprawdzić numer — ostatnia
      dziś to V28 z T-146, więc to V29)
- [ ] zero regresji T-115/116/117/123/124/125/126/127

## Testy
IT: symulacja 10 autosave'ów w krótkim czasie (zegar testowy/Clock wstrzyknięty, SPRAWDŹ czy
`JokeService`/`PunchlineService` już mają `Clock` czy trzeba dodać) → 1 nowa wersja; autosave po
symulowanej przerwie >10 min → 2 wersje; "Zapisz wersję" w dowolnym momencie → nowa wersja;
start generacji zapisuje poprawne `input_joke_version_id`. Vitest+RTL: przycisk "Zapisz wersję"
w edytorze wywołuje odpowiedni endpoint.
