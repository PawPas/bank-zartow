---
id: T-048
epic: E-AR
title: Telemetria generowania (powiązana z candidateId)
status: done
depends_on: [T-038]
manual_review: false
---

## Cel
Zebrać podstawowe metryki generowania (brief §9) powiązane z `candidateId`, bez kopiowania
prywatnych treści żartów do ogólnodostępnych/agregowanych logów.

## Zakres
- Minimalny zestaw pól (część może już istnieć jako nullable w `joke_candidate` z T-037/T-038:
  `generation_id, model, prompt_version`) + nowa tabela lub rozszerzenie istniejącego logowania
  o: czas odpowiedzi, liczbę kandydatów w danej generacji, błędy (typ, nie treść żartu),
  konfigurację pipeline'u (`analyzerEnabled`/`criticEnabled`/`doctorEnabled` z danej generacji).
- Metryki z briefu, które da się policzyć z już zebranych danych bez dodatkowej infrastruktury:
  liczba wygenerowanych vs zapisanych do Banku, koszt na zapisaną puentę (jeśli koszt dostępny
  — dziś nie jest, patrz Ryzyka w roadmapie; zostaw pole nullable, nie blokuj na tym taska).

## Poza zakresem
- Dashboard/UI metryk — poza MVP.
- Realny koszt tokenów (Anthropic API nie zwraca go dziś w kodzie — osobne ustalenie, czy
  wyciągać z nagłówków odpowiedzi API).

## Kryteria akceptacji
- [ ] każda generacja ma identyfikowalny `generation_id` powiązany z jej kandydatami
- [ ] logi telemetrii nie zawierają treści żartów (tylko identyfikatory/metadane)
- [ ] konfiguracja pipeline'u (toggles) zapisana per generacja

## Testy
- Test integracyjny: generacja → telemetria zapisana z poprawnymi polami, bez treści żartu
  w logu ogólnym.
