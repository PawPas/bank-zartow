---
id: T-102
epic: E-RT
title: "Zgodność gramatyczna odpowiedzi (przypadek liczebnika)"
status: done
depends_on: [T-101]
manual_review: true
---

## Problem
Puenty zaczynają się raz od „Jedną”, raz od „Jedna”, a po „ile potrzeba”
poprawna forma to „Jednej” (tak jak „Żadnej”).

## Zmiana
Prompt generujący dostaje regułę: liczebnik w odpowiedzi ma przypadek
wymagany przez pytanie. Walidator PO generacji wyłapuje niezgodność i
naprawia ją albo odrzuca puentę.

## Kryteria akceptacji
- [ ] Dla wstępu „Ile blondynek potrzeba do…” żadna zaakceptowana
      puenta nie zaczyna się od „Jedną” ani „Jedna”.
- [ ] Dla wstępu z biernikiem (np. „Ile blondynek widzisz?”) „Jedną”
      przechodzi.
- [ ] Odrzucenie ma powód „niezgodność gramatyczna”.
- [ ] Testy walidatora obejmują co najmniej 3 typy pytań: z
      dopełniaczem, z biernikiem i bez liczebnika.

## Blokada
Implementować PO T-101 (jeden po drugim, oba dotykają pipeline'u
generacji/filtrowania — mniejsze ryzyko konfliktów rebase i łatwiejsza
izolacja regresji).

## Uwaga o zakresie

Reguła GRAMMAR_MISMATCH (reguła 5 w `DeterministicCandidateFilter`) działa
**wyłącznie w trybie wide** (przez `filterExisting`), bo tylko tam dostępny
jest `intro` z `AlternateEndingsRequest`.

Tryb classic (`JokeOrchestrator`) nie używa `DeterministicCandidateFilter`
w ogóle — nie ma w nim żadnej infrastruktury deterministycznego filtrowania.
Dodanie analogicznej walidacji gramatycznej do trybu classic to osobne,
przyszłe zadanie i świadoma decyzja podjęta w ramach tego taska.
Metoda `filter(List<CandidateInput>, List<String>)` (wariant testowy/classic)
przekazuje `intro=null`, co powoduje że `GrammarAgreementValidator`
natychmiast zwraca `null` i nie blokuje żadnych kandydatów.
