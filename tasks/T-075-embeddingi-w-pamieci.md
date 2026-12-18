---
id: T-075
epic: E-FL
title: Port embeddingów liczonych w pamięci
status: todo
depends_on: [T-065]
manual_review: false
---

## Cel
Do klastrowania potrzebne są wektory puent; decyzja właściciela: liczone na czas generacji, bez bazy wektorowej.

## Zakres
- Port embeddingów z adapterem dostawcy wskazanego w T-064 i mockiem dla testów.
- Wektory trzymane wyłącznie w pamięci na czas generacji.
- Wywołania zapisywane w `llm_call`.

## Poza zakresem
- pgvector i jakakolwiek migracja.
- Wyszukiwanie podobnych puent w historii.

## Kryteria akceptacji
- [ ] wektory nie są zapisywane w bazie ani logowane
- [ ] błąd lub timeout embeddingów pomija klastrowanie i nie przerywa generacji
- [ ] wywołanie embeddingów trafia do `llm_call` i liczy się do budżetu z T-057
- [ ] bez skonfigurowanego dostawcy embeddingów etap jest pomijany

## Testy
Testy na MockWebServer i mocku portu: sukces, błąd, brak konfiguracji. Uwaga: jeśli T-064 wskaże Gemini zamiast OpenAI, właściciel zmienia `depends_on` na T-066.

## Blokada
