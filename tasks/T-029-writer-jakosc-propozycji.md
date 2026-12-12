---
id: T-029
epic: E2
title: WriterRole — mniej propozycji, self-score, unikalne techniki, few-shot
status: done
depends_on: [T-018]
manual_review: true
---

## Cel
Podnieść jakość bazowych puent generowanych przez Writer, przed przekazaniem do Critic/Doctor. Motywacja: ślepy test A/B właściciela (6 par, oryginał vs wersja Doctora, pytanie „którą bym opublikował bez dopisków") wykazał że w 50% przypadków **żadna** z dwóch wersji nie była publikowalna — problem leży w bazowej jakości Writer, nie w logice Critic/Doctor (Doctor nigdy nie wypadł gorzej niż oryginał w tej próbce).

## Zakres
- Limit propozycji Writer: 12 → 7 (mniej, głębiej przemyślanych)
- Wymagany `selfScore` (1-10) per propozycja w schemacie JSON; programowy filtr `selfScore < 7` → odrzucenie (fail-closed: brak/niepoprawne pole = 0)
- Wymuszona unikalność mechanizmu komediowego (`technique`) między propozycjami; deduplikacja case-insensitive/trim, przy remisie/duplikacie zachowuje wyższy `selfScore` (przy równym — pierwszą deterministycznie)
- 3 przykłady few-shot w `SYSTEM_PROMPT` (neutralne, wymyślone, PL) kalibrujące styl dobrej vs przeciętnej puenty

## Poza zakresem
- zmiany w CriticRole/DoctorRole (ocena/orkiestracja)
- zmiana kontraktu SSE/API

## Kryteria akceptacji
- [x] prompt żąda max 7 propozycji, nie 12
- [x] propozycja z `selfScore < 7` lub bez poprawnego pola jest odrzucona programowo (nie tylko instrukcją w prompcie)
- [x] dwie propozycje z tą samą `technique` (niezależnie od wielkości liter/spacji) nie trafiają razem na wyjście — zostaje ta z wyższym `selfScore`
- [x] `SYSTEM_PROMPT` zawiera przykłady few-shot (dobra vs słaba puenta z uzasadnieniem)
- [x] zero regresji w CriticRole/DoctorRole/kontrakcie SSE

## Testy
- unit (`WriterRoleTest`): parsowanie selfScore, filtrowanie <7, brak pola → odrzucenie, deduplikacja technik (remis/case/trim), asercje promptu (max 7, few-shot)
- `JokeOrchestratorTest`: dane testowe zaktualizowane o `selfScore`/unikalne techniki, bez zmiany logiki orkiestracji

## Uwaga
Ocena skuteczności tej zmiany wymaga kolejnego ślepego testu A/B na produkcji po wdrożeniu (porównanie wskaźnika „żadna z dwóch" przed/po) — nie jest zautomatyzowana, decyzja o kolejnym teście należy do właściciela.
