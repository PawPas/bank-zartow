---
id: T-113
epic: E-TR
title: Oceny rankera zapisane przy kandydatach i osobny ranking w UI
status: todo
depends_on: [T-112]
manual_review: true
---

## Cel
Dziś po rankerze zostaje tylko kolejność finału; nie widać, jak ocenił resztę puli, i nie da się go porównać z Criticiem ani z ocenami właściciela. Ranker ma wystawiać ocenę każdej puencie z puli, oceny mają być zapisane, a UI ma pokazywać osobny ranking rankera obok oceny Critica.

## Zakres
- Nowa wersja promptu rankera (`prompts/ranker/v2.txt`). Ranker w jednym wywołaniu:
  - wystawia każdej puencie z puli ocenę całkowitą 0–100 (jak bardzo rozśmieszy odbiorcę po usłyszeniu wstępu), widząc wszystkie puenty naraz,
  - zwraca uszeregowaną listę `ranker-top-size` najlepszych, z zachowaniem reguły wariantów (wariant pominięty na liście nadal dostaje ocenę).
- Format odpowiedzi: `{"scores":{"p1":62,"p2":88,…},"ranking":["p2","p7",…]}`.
- `RankerRole` zwraca wynik z dwiema częściami: kolejnością (jak dziś) i mapą ocen. Oceny są przycinane do 0–100; nieznane identyfikatory pomijane; brakująca ocena to `null`.
- O finale decyduje wyłącznie lista `ranking`. Oceny nie zmieniają kolejności, także gdy są z nią niespójne.
- Odpowiedź z poprawnym `ranking`, ale bez `scores` albo z błędnym `scores`: ranker działa jak dziś, oceny pozostają puste. Odpowiedź z poprawnym `scores`, ale bez `ranking`: fallback jak w T-112, oceny są mimo to zapisywane.
- Migracja Flyway kolejnym wolnym numerem: na `generation_candidate` kolumny `ranker_score` (integer, nullable) i `ranker_position` (integer, nullable; miejsce na liście `ranking` liczone od 1).
- `GenerationCandidateService`: zapis oceny i miejsca rankera dla kandydatów z puli, wzorem zapisu `ai_composite_score` z T-110.
- Finałowe propozycje (`GenerationResult`) dostają te same dwa pola. Dotyczy to także wersji po Doctorze, która nie ma własnego wiersza w `generation_candidate`: jej ocena i miejsce są zapisane tylko przy finałowej propozycji.
- `GenerationCandidateDto` oraz DTO finałowej propozycji: nowe pola `rankerScore` i `rankerPosition` (nullable).
- UI, karta finałowej propozycji: obok „Critic 7,15/10” linia „Ranker 88/100 · miejsce 2”. Ocena rankera podlega tej samej zasadzie ukrycia co ocena Critica z T-094 (widoczna dopiero po ocenie właściciela).
- UI, lista „wszystkie puenty”: przy puencie ocena rankera („Ranker: 88/100”, przy puentach z listy `ranking` także miejsce) obok „Ocena AI”. Przełącznik sortowania listy: domyślnie (jak dziś), według rankera, według Critica. W sortowaniu według rankera najpierw puenty z listy `ranking` w jej kolejności, potem pozostałe malejąco po ocenie, na końcu bez oceny.
- Brak oceny rankera (ranker wyłączony, fallback, kandydat poza pulą): „Brak oceny rankera” na liście, linia pominięta na karcie.

## Poza zakresem
- Ocenianie 1–5 przez właściciela puent spoza finału.
- Raport zgodności rankera i Critica z ocenami właściciela.
- Zmiana składu puli rankera, limitu czasu i obsługi fallbacku (T-112).
- Zmiana modelu i poziomu thinkingu rankera.
- Zapis uzasadnień rankera.
- Tryb `classic`.

## Kryteria akceptacji
- [ ] po udanym wywołaniu każdy kandydat z puli rankera ma zapisaną ocenę 0–100, a kandydaci z listy `ranking` także miejsce
- [ ] kandydat poza pulą rankera (odrzucony przez filtr, REJECT Critica) ma oba pola puste
- [ ] kolejność finału wynika z listy `ranking`, także gdy oceny wskazują inną kolejność
- [ ] ocena spoza zakresu jest przycinana do 0–100; ocena nieliczbowa daje pole puste bez wyjątku
- [ ] odpowiedź bez `scores` daje finał według `ranking` i puste oceny
- [ ] odpowiedź bez `ranking` daje fallback z T-112, a poprawne oceny są zapisane
- [ ] wersja po Doctorze, która weszła do finału, ma ocenę i miejsce rankera przy finałowej propozycji
- [ ] karta finałowej propozycji pokazuje ocenę i miejsce rankera dopiero po ocenie właściciela
- [ ] lista „wszystkie puenty” pokazuje ocenę rankera i daje się posortować według rankera oraz według Critica
- [ ] przy fallbacku albo wyłączonym rankerze UI pokazuje „Brak oceny rankera” i nie pokazuje sortowania według rankera
- [ ] telemetria i logi nie zawierają treści puent
- [ ] tryb `classic` działa jak dziś

## Testy
`RankerRoleTest`: format v2, przycinanie ocen, brak `scores`, brak `ranking`, ocena nieliczbowa, nieznane identyfikatory. Testy `WidePipelineOrchestrator`: zapis ocen i miejsc dla puli, puste pola poza pulą, kolejność z `ranking` przy niespójnych ocenach, wersja po Doctorze w finale. IT migracji i zapisu obu kolumn. Testy frontendu: linia rankera na karcie po ocenie właściciela, ocena na liście, trzy tryby sortowania, stan bez ocen rankera. Testy `classic` bez zmian.

## Blokada
