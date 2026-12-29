---
id: T-130
epic: "Etap 2: Warsztat autora (Faza 2)"
title: "Pochodzenie puenty (dane i API)"
status: done
depends_on: [T-123]
manual_review: true
---

## Cel
Dziś `punchline` nie zapisuje SKĄD pochodzi jej treść — czy autor napisał ją ręcznie, czy to
propozycja AI zaakceptowana bez zmian, czy propozycja AI którą autor zredagował. Ten task dodaje
etykietę pochodzenia, widoczną nawet po wygaśnięciu/usunięciu źródłowej propozycji (T-121
propozycje AI żyją tylko 7 dni zanim zostaną wyczyszczone retencją — etykieta MUSI przetrwać to
wygaśnięcie).

## Zakres
1. Migracja `V29__add_punchline_origin.sql` (lub kolejny wolny numer): `ALTER TABLE punchline
   ADD COLUMN origin VARCHAR NOT NULL DEFAULT 'UNKNOWN' CHECK (origin IN ('UNKNOWN','USER','AI',
   'AI_EDITED')); ALTER TABLE punchline ADD COLUMN source_candidate_id BIGINT;` (BEZ FK, luzna
   referencja do `generation_candidate`/`joke_candidate` wzorem reszty projektu). Stare wiersze:
   `origin='UNKNOWN'` (DEFAULT załatwia to automatycznie dla istniejących danych).
2. Przy dodawaniu puenty RĘCZNIE przez autora (istniejący `POST /jokes/{id}/punchlines`) —
   `origin='USER'`, `source_candidate_id=NULL`.
3. Przy zapisywaniu propozycji AI jako puenty (mechanizm z T-121 — "Ustaw jako główną puentę"/
   dodanie do alternatyw z sekcji "Propozycje AI") — KLIENT przekazuje ID propozycji
   (`generation_candidate.id` lub `joke_candidate.id`, w zależności które dziś identyfikuje
   propozycję — SPRAWDŹ dokładnie w T-121/T-122 jaki identyfikator trafia do klienta), SERWER
   PORÓWNUJE treść przekazaną przez klienta z treścią propozycji o tym ID: identyczna →
   `origin='AI'`, różna (autor edytował przed zaakceptowaniem) → `origin='AI_EDITED'`. NIE ufać
   klientowi co do rozróżnienia AI/AI_EDITED — to serwer decyduje po porównaniu treści.
4. `source_candidate_id` zapisywany zawsze gdy pochodzenie to AI/AI_EDITED, nawet jeśli źródłowy
   wiersz zostanie później wyczyszczony retencją (7 dni, T-049) — etykieta `origin` w
   `punchline` jest NIEZALEŻNA od istnienia źródła, `source_candidate_id` staje się "wiszącym"
   odnośnikiem (jak wszystkie luzne referencje w projekcie) ale `origin` zostaje czytelne.
5. API: `PunchlineResponse`/`JokeDetail` (lub gdziekolwiek puenty są dziś zwracane klientowi)
   zyskuje pole `origin` (string) — DODATKOWE, opcjonalne pole, nie zmienia istniejącego kształtu
   (stary frontend działa bez zmian podczas wdrożenia, zgodnie z zasadą wdrożenia Etapu 2).

## Poza zakresem
- UI etykiety pochodzenia (to T-131, "lista pokazuje etykietę pochodzenia").
- Redakcja/edycja kopii propozycji (T-131).

## Kryteria akceptacji
- [ ] ręcznie dodana puenta ma `origin='USER'`
- [ ] propozycja AI zaakceptowana BEZ zmian ma `origin='AI'`
- [ ] propozycja AI zaakceptowana PO edycji treści przez autora ma `origin='AI_EDITED'`
      (porównanie treści po stronie serwera, nie zaufanie klientowi)
- [ ] etykieta `origin` przetrwa wygaśnięcie/usunięcie źródłowej propozycji (`source_candidate_id`
      może wskazywać nieistniejący wiersz, `origin` pozostaje czytelne)
- [ ] stare puenty (sprzed migracji) mają `origin='UNKNOWN'`
- [ ] migracja dodaje WYŁĄCZNIE nowe kolumny z CHECK/DEFAULT, nie rusza istniejących migracji
- [ ] zero regresji T-121/T-122/T-123

## Testy
IT: dodanie ręczne → USER; akceptacja propozycji AI bez zmian → AI; akceptacja z edycją treści
→ AI_EDITED (test porównania treści: wyślij zmienioną treść z tym samym `source_candidate_id`,
sprawdź AI_EDITED, nie AI); etykieta przetrwa symulowane usunięcie źródła (retencja/T-127);
stare dane mają UNKNOWN po migracji (IT migracji na istniejących wierszach, wzorem T-126/T-127).
