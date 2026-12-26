---
id: T-121
epic: E1
title: Propozycje AI trwale widoczne w osobnej sekcji, odłączone od puent alternatywnych
status: todo
depends_on: [T-120]
manual_review: true
---

## Cel
T-120 automatycznie zapisywał wygenerowane propozycje jako `Punchline` (sekcja „Puenty
alternatywne”), żeby nie znikały. Użytkownik doprecyzował: to nie jest to, czego chciał —
propozycje z generacji mają być trwałe, ale we WŁASNEJ, osobnej sekcji na dole (tej z ocenami AI/
użytkownika, dziś zwanej „Propozycje AI”), BEZ mieszania z „Puenty alternatywne” (które pozostają
ręczną, kuratorowaną listą, dodawaną przez istniejący formularz „Dodaj puentę”). Cytat:
„Generowanie powinno być zapisane ale w sekcji na dole z ocenami nie mieszać się z sekcją
wybranych puent”.

## Zakres
- **Cofnięcie mieszania z T-120**: usuń automatyczne wywołanie bulk-zapisu do `Punchline` po
  zakończeniu strumienia (`onEnd` w `JokeDetails.tsx`). Endpoint `POST /{id}/punchlines/bulk`
  (T-120) może zostać w kodzie nieużywany albo zostać usunięty — zdecyduj przy implementacji i
  opisz wybór (rekomendacja: usunąć, żeby nie zostawiać martwego kodu sugerującego dawne
  zachowanie). Istniejący ręczny formularz „Dodaj puentę” (`addPunchline`, pojedynczy, T-018) i
  cała reszta mechanizmu „Puenty alternatywne” (wybór/usuwanie) zostają BEZ ZMIAN.
- **Trwałość propozycji AI bez automatycznego dodawania do Punchline**: propozycje z generacji są
  już i tak trwale zapisane w tabeli `generation_candidate` (działa to od dawna, niezależnie od
  T-120 — to dane telemetryczne/ocen). Problem dziś: widok „Propozycje AI” pokazuje WYŁĄCZNIE
  aktualny, żywy strumień SSE (stan w pamięci przeglądarki) — po nawigacji do innego żartu albo
  odświeżeniu strony ten widok jest pusty, mimo że dane istnieją w bazie. Trzeba to naprawić:
  - Nowa metoda repozytorium/zapytanie: znajdź NAJNOWSZĄ (po `createdAt` zlecenia generacji)
    zakończoną generację (`GenerationJob`) dla danego `jokeId`, a potem wszystkie jej
    `GenerationCandidate` (z ocenami AI/rankera/użytkownika, tak jak dziś pokazuje UI).
  - Nowy endpoint `GET /api/jokes/{id}/candidates/latest` zwracający tę listę (pusta lista jeśli
    żart nie miał jeszcze żadnej generacji) — kształt odpowiedzi SPÓJNY z istniejącym `GET
    /{id}/alternate-endings/{generationId}/candidates` (ten sam DTO `GenerationCandidateDto` czy
    jak się nazywa, żeby frontend mógł użyć tego samego renderowania).
  - Frontend: przy otwarciu żartu (mount `JokeDetails`), JEŚLI nie ma aktywnie trwającej generacji
    (strumień), pobierz `GET /{id}/candidates/latest` i wyświetl w sekcji „Propozycje AI”
    DOKŁADNIE tak jak dziś wyświetlane są żywe propozycje ze strumienia (te same komponenty/UI,
    oceny AI/rankera/użytkownika działają identycznie — to już istnieje dla panelu „Zobacz całą
    pulę” z T-096, prawdopodobnie da się ZREUŻYĆ ten sam komponent/logikę renderowania zamiast
    pisać nowy).
  - Gdy użytkownik uruchamia NOWĄ generację — żywy strumień zastępuje widok (tak jak dziś), a po
    jego zakończeniu to ON staje się „najnowszą generacją” widoczną po kolejnym powrocie do żartu
    (naturalna semantyka „zastąpić nowym generowaniem” z pierwotnego zgłoszenia).
- **Usuwanie pojedynczej propozycji AI (miękkie)**: dodaj możliwość odrzucenia/ukrycia pojedynczej
  propozycji z widoku „Propozycje AI” przyciskiem „Usuń”, BEZ twardego usuwania wiersza z bazy
  (dane telemetryczne/ocen pozostają nienaruszone dla analityki/rankera — to inny wymóg niż
  `Punchline`, gdzie usuwanie jest twarde). Migracja Flyway (kolejny wolny numer): nowa, nullable
  kolumna `dismissed_at timestamptz` na `generation_candidate`. Nowy endpoint `POST
  /api/jokes/{id}/candidates/{candidateId}/dismiss` ustawiający `dismissed_at = now()` (idempotentny
  — ponowne wywołanie na już odrzuconej propozycji to no-op, nie błąd). Zapytanie z poprzedniego
  punktu (`/candidates/latest`) pomija odrzucone (`dismissed_at IS NULL`).
- Oceny (AI/rankera/użytkownika, T-094/T-110/T-111/T-114) działają identycznie dla propozycji
  wyświetlanych z `/candidates/latest` jak dziś dla żywego strumienia — żadnych zmian w logice
  ocen.

## Poza zakresem
- Zmiana logiki pipeline'u generacji, Critica, Doctora, rankera.
- Twarde usuwanie wierszy `generation_candidate` (tylko miękkie odrzucenie przez `dismissed_at`).
- Historia WSZYSTKICH generacji żartu w jednym widoku (tylko najnowsza — starsze generacje
  pozostają w bazie dla telemetrii/analityki, ale nie są pokazywane w tym widoku po
  zastąpieniu nowszą).
- Zmiana mechanizmu „Puenty alternatywne” (dodawanie ręczne, wybór, usuwanie) — zostaje bez zmian.

## Kryteria akceptacji
- [ ] zakończenie generacji NIE dodaje automatycznie niczego do „Puenty alternatywne”
      (sekcja ta zmienia się WYŁĄCZNIE przez ręczny formularz „Dodaj puentę” albo istniejące
      „Ustaw jako wybraną”/„Usuń”)
- [ ] po odświeżeniu strony albo powrocie do żartu z listy, sekcja „Propozycje AI” pokazuje
      propozycje z OSTATNIEJ zakończonej generacji tego żartu (z ocenami), nie jest pusta
- [ ] propozycja odrzucona przyciskiem „Usuń” znika z widoku „Propozycje AI” i NIE wraca po
      odświeżeniu strony
- [ ] odrzucenie propozycji NIE usuwa wiersza `generation_candidate` z bazy (dane telemetryczne
      zostają, weryfikowalne w IT)
- [ ] kolejna generacja (nowe „Zaproponuj puenty”) zastępuje widoczną listę propozycji swoją
      własną, nowszą (po jej zakończeniu i powrocie do żartu widoczna jest TA nowsza, nie stara)
- [ ] oceny AI/rankera/użytkownika nadal widoczne i edytowalne dla propozycji z `/candidates/latest`
      identycznie jak dla żywego strumienia

## Testy
- IT (`*IT`): `GET /{id}/candidates/latest` zwraca kandydatów z najnowszej generacji żartu (nie
  starszej, gdy żart miał więcej niż jedną generację); pusta lista dla żartu bez generacji;
  `POST /{id}/candidates/{cid}/dismiss` ustawia `dismissed_at`, kandydat znika z wyniku
  `/candidates/latest`, ale WIERSZ NADAL ISTNIEJE w tabeli (policz przed/po); ponowne wywołanie
  dismiss na już odrzuconym kandydacie jest no-op (nie błąd).
- frontend (Vitest + RTL): mount `JokeDetails` bez aktywnego strumienia pobiera i renderuje
  `/candidates/latest` w sekcji „Propozycje AI”; kliknięcie „Usuń” przy propozycji wywołuje
  dismiss i usuwa ją z widoku; zakończenie generacji NIE wywołuje już żadnego zapisu do
  `Punchline` (zastąp/usuń stare testy z T-120 sprawdzające automatyczny bulk-zapis).
