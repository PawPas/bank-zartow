---
id: T-120
epic: E1
title: Automatyczny zapis puent po zakończeniu generacji AI
status: todo
depends_on: [T-018, T-117]
manual_review: true
---

## Cel
Dziś propozycje puent z generacji AI żyją wyłącznie w stanie widoku (`proposals` w
`JokeDetails.tsx`) i wymagają ręcznego kliknięcia „Zapisz” na KAŻDEJ z osobna. Zmiana żartu,
rozpoczęcie nowej generacji albo po prostu zamknięcie karty czyści tę listę — niezapisane
propozycje znikają bezpowrotnie. Zgłoszenie użytkownika: „Znikają mi puenty wygenerowane przez
AI. Chciałbym żeby po generowaniu były przypisane do żartu i nie ginęły. Można oczywiście
przyciskiem usunąć każdą z nich ew. zastąpić nowym generowaniem”.

Cel: po pomyślnym zakończeniu strumienia generacji WSZYSTKIE zwrócone propozycje są automatycznie
zapisywane jako alternatywne puenty (`Punchline`, T-018) przypisane do żartu — bez wymogu
ręcznego zapisu. Użytkownik nadal może usunąć dowolną z nich (istniejący `DELETE
/{id}/punchlines/{pid}`) albo zastąpić całą pulę nową generacją.

## Zakres
- Nowy endpoint backendowy `POST /api/jokes/{id}/punchlines/bulk` — przyjmuje listę treści
  (`{contents: string[], version: number}`), w JEDNEJ transakcji dodaje wszystkie jako nowe
  `Punchline` (ta sama normalizacja i walidacja pustej treści co pojedynczy `addPunchline`,
  pierwsza dodana puenta zostaje automatycznie wybrana jeśli żart nie miał wcześniej żadnej
  wybranej), sprawdza wersję żartu RAZ na początku (409 przy niezgodności, bez częściowego
  zapisu), zwraca zaktualizowany `JokeDetail`.
- Frontend: po zdarzeniu zakończenia strumienia (`onEnd`, `streamStatus -> "done"`) bez błędu,
  JEŚLI sa jakiekolwiek propozycje z `resultId` (zaakceptowane przez pipeline, pomijając już
  ewentualnie ręcznie zapisane) — wywołaj nowy bulk-endpoint z treściami WSZYSTKICH propozycji z
  tej generacji, zamiast czekać na ręczne „Zapisz”.
- Przycisk „Zapisz” per-propozycja (T-? istniejący UI) staje się zbędny dla nowych generacji —
  ZDECYDUJ przy implementacji czy go usunąć czy zostawić jako no-op/ukryty (propozycje są już
  zapisane automatycznie) — udokumentuj wybór w PR. Rekomendacja: usunąć przycisk „Zapisz” i
  zamiast niego pokazywać informację/odznakę że puenta jest już zapisana w żarcie (odwołującą się
  do istniejącej listy `detail.punchlines`), żeby UI nie sugerował zbędnej akcji.
- Usuwanie pojedynczej automatycznie zapisanej puenty działa identycznie jak dziś (istniejący
  przycisk „Usuń” przy alternatywnej puentcie, `DELETE /{id}/punchlines/{pid}`).
- Nowa generacja (kolejne „Zaproponuj puenty”) NIE usuwa automatycznie poprzednio zapisanych
  puent — dokłada nowe obok istniejących (zgodnie z modelem T-018: żart może mieć wiele
  alternatywnych puent). Użytkownik usuwa niechciane ręcznie, zgodnie z treścią zgłoszenia
  („można oczywiście przyciskiem usunąć każdą z nich”).
- Błąd podczas automatycznego zapisu (409 konflikt wersji, sieć) — pokazuje czytelny komunikat z
  możliwością ponowienia, ANALOGICZNIE do istniejącej obsługi błędów zapisu w tym widoku; NIE
  gubi treści propozycji z widoku (one nadal są w `proposals`, użytkownik może spróbować ponownie
  albo zapisać pojedynczo istniejącym mechanizmem jako fallback).

## Poza zakresem
- Zmiana logiki samego pipeline'u generacji (Analyzer/Writer/Critic/Doctor/ranker) — bez zmian.
- Limit liczby alternatywnych puent na żart (jeśli dziś go nie ma, nie wprowadzamy go w tym
  tasku).
- Zmiana zachowania `addPunchline` (pojedynczy, ręczny zapis) — zostaje bez zmian, bulk to
  dodatkowy endpoint obok niego.

## Kryteria akceptacji
- [ ] po pomyślnym zakończeniu generacji (streamStatus "done", bez błędu) wszystkie zwrócone
      propozycje są automatycznie widoczne w `detail.punchlines` żartu, BEZ ręcznego klikania
      „Zapisz”
- [ ] odświeżenie strony / ponowne otwarcie żartu nadal pokazuje te puenty (bo są trwale
      zapisane w bazie, nie tylko w stanie widoku)
- [ ] każdą automatycznie zapisaną puentę można usunąć przyciskiem „Usuń”, tak jak dziś
      dla ręcznie dodanych
- [ ] kolejna generacja dokłada nowe puenty obok istniejących, nie kasuje poprzednich
- [ ] błąd zapisu wersji (409) podczas automatycznego zapisu nie gubi treści propozycji z widoku
      i pozwala na ponowienie
- [ ] pusta/błędna treść propozycji (nie powinna wystąpić przy prawidłowym pipeline, ale
      zabezpieczenie na poziomie bulk-endpointu jak w pojedynczym `addPunchline`) nie psuje
      zapisu pozostałych prawidłowych propozycji w tej samej paczce — ZDECYDUJ: albo cała paczka
      odrzucona (prostsze, spójne z resztą API) albo pomiń błędną i zapisz resztę — udokumentuj
      wybór w PR (rekomendacja: cała paczka atomowo, prostsze i bezpieczniejsze; w praktyce
      pipeline nie powinien nigdy zwrócić pustej propozycji)

## Testy
- IT (`*IT`): bulk-dodanie N propozycji tworzy N nowych `Punchline` przypisanych do żartu w
  jednej transakcji; pierwsza zapisana zostaje automatycznie wybrana gdy żart nie miał wcześniej
  żadnej wybranej puenty; nieaktualna wersja żartu → 409, ZERO zapisanych wierszy (cała paczka
  odrzucona); pusta treść w paczce → błąd, ZERO zapisanych wierszy.
- frontend (Vitest + RTL): zakończenie strumienia bez błędu wywołuje nowy klient bulk-zapisu z
  treściami wszystkich propozycji; po sukcesie propozycje są widoczne jako część
  `detail.punchlines` (bez przycisku „Zapisz” albo z odznaką „zapisana”); błąd zapisu (409)
  pokazuje komunikat z możliwością ponowienia i NIE czyści `proposals`.
