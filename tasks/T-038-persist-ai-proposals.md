---
id: T-038
epic: E-AR
title: Persystencja propozycji AI przy generowaniu (candidateId w SSE)
status: todo
depends_on: [T-037]
manual_review: true
---

## Cel
Dziś niewybrane propozycje AI giną bezpowrotnie po odświeżeniu (SSE wysyła sam tekst,
kontroler "niczego nie zapisuje"). Każda pokazana użytkownikowi propozycja musi dostać
trwałe `candidateId` i snapshot, zanim Arena może z niej korzystać.

## Zakres
- Po walidacji odpowiedzi pipeline'u (w `AlternateEndingSseController` lub nowym serwisie
  wywoływanym stamtąd) zapisać każdą pokazaną propozycję jako `JokeCandidate`
  (`origin=AI_GENERATED`, `setup` = intro użyte w generowaniu, `punchline` = tekst propozycji,
  `setup_group_id` = hash/normalizacja intro+language, `language='pl'`, `owner_user_id` z
  `Principal`, `status=GENERATED`).
- Rozszerzyć `AlternateEndingProposalEvent` o pole `candidateId` — **dodatkowe pole, wstecznie
  kompatybilne** (frontend dziś czyta tylko `text`, nowe pole może być ignorowane do T-039/T-046).
- Idempotencja zapisu: jeśli ten sam `content_hash` dla tego właściciela już istnieje, użyć
  istniejącego `candidateId` zamiast tworzyć duplikat (patrz indeks z T-037).
- Błąd zapisu kandydata nie może zablokować wysłania propozycji w SSE (degradacja: wyślij
  tekst bez `candidateId`, zaloguj błąd) — ale takiej propozycji NIE pokazywać jako gotowej
  do głosowania w Arenie (brak ID = brak Areny dla niej).

## Poza zakresem
- Zmiana zachowania zapisu do Banku (T-039).
- Telemetria generowania pełna (T-048) — tu tylko minimalne pola potrzebne do kandydata.

## Kryteria akceptacji
- [ ] każda propozycja wysłana w SSE ma odpowiadający wiersz `joke_candidate` (poza
      udokumentowaną ścieżką degradacji błędu zapisu)
- [ ] retry/duplikat tego samego tekstu dla tego samego właściciela nie tworzy drugiego wiersza
- [ ] event SSE nadal parsowalny przez dotychczasowy frontend (pole `candidateId` dodatkowe,
      nieobowiązkowe dla istniejącego kontraktu)
- [ ] zero zmian w `AlternateEndingsService`/`AlternateEndingsGenerator` (limity, timeout, cancel)

## Testy
- Test integracyjny: generowanie → N propozycji w SSE → N wierszy `joke_candidate`.
- Test idempotencji: dwa identyczne żądania nie dubli kandydata.
- Test degradacji: zapis kandydata rzuca wyjątek → SSE i tak dostaje tekst (bez candidateId).
