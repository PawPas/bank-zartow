---
id: T-067
epic: E-AS
title: Zdarzenia postępu etapów w strumieniu SSE
status: done
depends_on: []
manual_review: false
---

## Cel
Przy generacji trwającej minuty użytkownik ma widzieć, na jakim etapie jest pipeline.

## Zakres
- Nowy typ zdarzenia SSE z nazwą etapu, emitowany przy każdym przejściu między etapami.
- Port generatora rozszerzony o sygnał etapu; mock emituje etapy.
- Typ zdarzenia w kliencie API frontendu.

## Poza zakresem
- Zmiany w UI poza obsługą typu w kliencie (T-088).
- Procentowy postęp.

## Kryteria akceptacji
- [ ] strumień emituje zdarzenie etapu przy każdym przejściu, w kolejności wykonania
- [ ] zdarzenia propozycji, błędu i heartbeat pozostają bez zmian
- [ ] obecny widok JokeDetails działa bez zmian przy nowych zdarzeniach
- [ ] `AlternateEndingSseIT` jest zaktualizowany: dotychczasowe asercje (dokładnie trzy propozycje i pole `text`) dotyczą wyłącznie zdarzeń typu `proposal`

## Testy
IT strumienia z mockiem; aktualizacja `AlternateEndingSseIT` tak, by jej dotychczasowe asercje działały na przefiltrowanych zdarzeniach `proposal` (nowe zdarzenia `stage` ich nie łamią); osobny nowy test sprawdzający pełną kolejność wszystkich zdarzeń, w tym `stage`; test klienta API.

## Blokada
