---
id: T-129
epic: "Etap 2: Warsztat autora (Faza 2)"
title: "Podział JokeDetails.tsx"
status: done
depends_on: [T-125]
manual_review: true
---

## Cel
`JokeDetails.tsx` ma 1860 linii (stan po T-146) i rośnie z każdym kolejnym taskiem UI tego
etapu (T-131 redakcja kopii, T-133 porównanie, T-138 panel opcji — wszystkie dodadzą UI do tego
samego pliku, jeśli się nie podzieli). Czysto refaktoryzacyjny task — BEZ ZMIANY ZACHOWANIA.

## Zakres
Wydzielić z `JokeDetails.tsx` do osobnych plików/komponentów w `frontend/src/joke/`:
1. **Propozycje AI** (sekcja "Propozycje AI" z T-121/T-122, przyciski "Ustaw jako główną
   puentę") → np. `AiProposalsSection.tsx`.
2. **Alternatywy** (lista "Puenty alternatywne", dodawanie/wybór/usuwanie) → np.
   `AlternativesSection.tsx`.
3. **Sterowanie generacją** (przycisk start, pasek postępu SSE, panel "Zobacz całą pulę" z
   T-096/T-123-fix) → np. `GenerationControlSection.tsx`.

`JokeDetails.tsx` zostaje kompozytorem — trzyma stan współdzielony (np. `detail`, `editorState`
z `useJokeEditor`) i przekazuje go jako propsy do wydzielonych sekcji. Historia wersji
(`JokeVersionHistory.tsx`, T-125) i eksport/plan publikacji (`SlidePreview`/`ExportPanel`/
`MetricsForm`, T-142/143/146) SĄ JUŻ osobnymi komponentami — nie ruszać ich, tylko upewnić się
że import/montowanie w `JokeDetails.tsx` pozostaje identyczne.

## Poza zakresem
- JAKAKOLWIEK zmiana zachowania, stylu, tekstu UI.
- Zmiany backendowe.
- Nowe funkcje (to przyjdzie w T-130/131/133/138).

## Kryteria akceptacji
- [ ] WSZYSTKIE istniejące testy `JokeDetails.test.tsx` przechodzą BEZ ZMIANY ASERCJI (zero
      edycji oczekiwanych wartości w testach — jeśli trzeba zmienić test, to tylko import/setup,
      nigdy `expect(...)`)
- [ ] `JokeDetails.tsx` wyraźnie mniejszy (docelowo <800 linii, do potwierdzenia w PR)
- [ ] każda wydzielona sekcja ma WŁASNY plik testowy (migracja istniejących testów z
      `JokeDetails.test.tsx` do nowych plików, jeśli dotyczą wyłącznie wydzielonej sekcji —
      NIE duplikować testów, przenieść)
- [ ] zero zmian w zachowaniu widocznym dla użytkownika (manualna weryfikacja w PR: zrzut
      ekranu przed/po identyczny)

## Testy
Wyłącznie refaktoryzacja istniejących testów Vitest+RTL — migracja, nie nowe przypadki. Pełny
`make test` zielony jako jedyny dowód braku regresji.
