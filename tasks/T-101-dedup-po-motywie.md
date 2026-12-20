---
id: T-101
epic: E-RT
title: "Deduplikacja po motywie zamiast po początku"
status: todo
depends_on: []
manual_review: true
---

## Problem
Filtr „powtarzalny początek” (T-093, REPEATED_PREFIX) działa
niekonsekwentnie (odrzuca „Dwie: jedna je, a druga tłumaczy…”, przepuszcza
„Dwie: jedna je, druga dobiera filtr” i dwa razy „Trzy: jedna je…”).
Faktycznie powtarza się MOTYW: książę i całowanie wracają w ok. 8
puentach, a w top 5 trzy puenty zaczynają się od „Żadnej”.

## Zmiana
Filtr „powtarzalny początek” (REPEATED_PREFIX) ZASTĘPUJE deduplikacja
semantyczna na embeddingach liczonych W PAMIĘCI (bez pgvector/bazy
wektorowej — zgodnie z wcześniejszą decyzją architektoniczną). Początek
liczbowy („Żadnej.”, „Jedną.”, „Dwie:”) jest pomijany przy porównaniu
semantycznym (liczyć embedding z tekstu BEZ tego początku, albo z
pominięciem pierwszego tokenu-liczebnika — ustal dokładny sposób przy
implementacji, udokumentuj decyzję). Do tego limit różnorodności w top 5
(≥3 różne kategorie, ≤2 puenty z tym samym pierwszym słowem).

## Kryteria akceptacji
- [ ] Próg podobieństwa jest w konfiguracji; z klastra zostaje puenta z
      najwyższą oceną.
- [ ] Powód odrzucenia brzmi „duplikat motywu” i wskazuje puentę, która
      wygrała.
- [ ] Na fixture z 38 puent z tego żartu „Dwie: jedna je, a druga
      tłumaczy…” NIE jest odrzucana za sam początek.
- [ ] Na tym samym fixture z puent o całowaniu i księciu zostają
      najwyżej 3.
- [ ] W top 5 są co najmniej 3 różne kategorie i najwyżej 2 puenty z tym
      samym pierwszym słowem.
- [ ] Wynik jest deterministyczny dla tych samych danych wejściowych.

## Uwaga
Próg podobieństwa trzeba dostroić na prawdziwych danych; pierwsza
wartość jest strzałem — oznacz to w kodzie/konfiguracji jako wartość
wymagającą dalszej kalibracji.

## Blokada
Implementować PO T-100 (etykiety kategorii) — nieobowiązkowe, ale
ułatwia pisanie czytelnych powodów odrzucenia w testach. Dotyka
pipeline'u generacji (DeterministicCandidateFilter) — realizować PO
T-097…T-100 (czysto frontendowe, bezpieczniejsze), PRZED T-102 (też
pipeline, zależne tematycznie).
