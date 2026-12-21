---
id: T-111
epic: E-TR
title: Ranker listowy puli
status: todo
depends_on: [T-063, T-073]
manual_review: true
---

## Cel
O składzie i kolejności finału ma decydować jedno porównanie całej zaakceptowanej puli przez mocny model, a nie suma ocen bezwzględnych Critica z osobnych paczek. Critic zostaje odsiewem złych tekstów. W trybie `wide` ranker ustala finał; w trybie `tournament` jest przesiewem przed turniejem i zastępuje T-080 (D-TP-10).

## Uwaga o numeracji
Pierwotna propozycja tego taska wskazywała numer T-110. W momencie przygotowania patcha T-110
było już zajęte przez niezależnie zmergowany task "ocena Critica dla wszystkich zaakceptowanych
kandydatów" (zapis `ai_composite_score` dla każdego ocenianego kandydata, nie tylko finałowych).
Ten task dostał numer T-111, żeby uniknąć kolizji. Oba taski są komplementarne: T-110 zapisuje
surową ocenę Critica per kandydat (telemetria/podgląd), T-111 używa jednego zbiorczego porównania
rankera do wyboru finału — nie są ze sobą sprzeczne.

## Zakres
- `RankerRole`: na wejściu wstęp i lista puent, na wyjściu uszeregowana lista identyfikatorów najlepszych puent, od najśmieszniejszej.
- Prompt rankera w pliku z wersją (`prompts/ranker/v1.txt`). Zawiera:
  - jedyne kryterium: która puenta bardziej rozśmieszy odbiorcę po usłyszeniu wstępu,
  - regułę wariantów: jeśli kilka puent realizuje ten sam pomysł (ten sam motyw lub rekwizyt, niezależnie od sformułowania), na liście może znaleźć się tylko najlepsza z nich,
  - liczbę puent do zwrócenia.
- Konfiguracja roli `app.post.roles.ranker.{provider,model,timeout}`, domyślnie `anthropic`, `claude-opus-5-5`, `60s`. Thinking włączony.
- Flaga `app.post.pipeline.ranker-enabled`, domyślnie `true`.
- `app.post.pipeline.ranker-top-size`, domyślnie `10`: ile puent ranker ma zwrócić.
- `app.post.pipeline.ranker-pool-size`, domyślnie `48`: górny limit puli wejściowej. Limit jest bezpiecznikiem; przy domyślnym pokoju scenarzystów (48 kandydatów) do rankera trafia cała pula.
- W `WidePipelineOrchestrator`, po zbudowaniu listy ocenionych kandydatów: do rankera trafiają wszyscy kandydaci z ACCEPT oraz najlepsze wersje po Doctorze. Gdy jest ich więcej niż `ranker-pool-size`, odpadają ci o najniższym `composite`.
- Kolejność prezentacji w prompcie jest losowana, a identyfikatory w prompcie są neutralne (`p1`, `p2`, …) i mapowane z powrotem po odpowiedzi.
- Wybór finału (`applyMechanismLimit`: limit na mechanizm i na pierwsze słowo) działa na kolejności rankera zamiast na `composite`. Wynik nie jest ponownie sortowany po `composite`.
- Kandydaci niezwróceni przez rankera zostają za jego listą, w kolejności `composite`, i służą tylko do dopełnienia finału, gdy lista rankera po limitach nie wystarcza.
- Naprawa odpowiedzi: nieznane identyfikatory są pomijane, z duplikatów liczy się pierwsze wystąpienie, lista krótsza albo dłuższa niż `ranker-top-size` jest przyjmowana (dłuższa przycinana).
- Błąd wywołania, timeout, odpowiedź spoza formatu albo pusta lista: finał powstaje jak dziś, po `composite`. Generacja nie kończy się błędem z powodu rankera.
- Zdarzenie etapu `ranker` w strumieniu postępu oraz jego etykieta w UI.
- Wywołanie rankera przechodzi przez `LlmPort` z nazwą roli `ranker`, więc trafia do telemetrii i do limitu budżetu jak pozostałe role.
- Pole `composite` w zwracanej puencie pozostaje oceną Critica (ukryta ocena AI z T-094 bez zmian).

## Poza zakresem
- Mecze parami, Bradley-Terry i orkiestracja turnieju (T-077..T-081).
- Użycie rankera w trybie `tournament` (T-081, T-083); ten task dostarcza rolę i jej użycie w trybie `wide`.
- Zmiana kryteriów, wag i modelu Critica.
- Zmiana domyślnego `max-per-mechanism`.
- Deterministyczne wykrywanie wariantów jednego pomysłu (embeddingi i klastrowanie: T-075, T-076, T-082). Tutaj robi to wyłącznie reguła w prompcie.
- Usuwanie wariantów wśród kandydatów dopełniających finał po `composite`.
- Tryb `classic`.
- Zapis kolejności rankera w bazie.

## Kryteria akceptacji
- [ ] prompt rankera nie zawiera techniki, autora, modelu ani ocen Critica
- [ ] prompt rankera zawiera regułę wariantów i liczbę puent do zwrócenia z konfiguracji
- [ ] do rankera trafiają wszyscy kandydaci z ACCEPT i najlepsze wersje po Doctorze, niezależnie od `composite`, dopóki mieszczą się w `ranker-pool-size`
- [ ] kandydat o najniższym `composite` w puli, wskazany przez rankera jako pierwszy, jest pierwszy w finale
- [ ] kolejność finału odpowiada kolejności rankera, z zachowaniem limitu na mechanizm i na pierwsze słowo
- [ ] ta sama odpowiedź rankera daje ten sam finał niezależnie od wylosowanej kolejności prezentacji
- [ ] gdy lista rankera po limitach daje mniej puent niż `max-count`, finał jest dopełniany po `composite` z kandydatów spoza listy
- [ ] przy jednym kandydacie ranker nie jest wywoływany
- [ ] odpowiedź z nieznanym albo zdublowanym identyfikatorem, krótsza albo dłuższa niż oczekiwana, daje poprawny finał bez wyjątku
- [ ] błąd, timeout, odpowiedź spoza formatu albo pusta lista dają finał po `composite`, taki jak przed tym taskiem
- [ ] `ranker-enabled=false` daje zachowanie identyczne z obecnym
- [ ] aplikacja nie startuje, gdy ranker jest włączony, a jego model nie ma cennika (jak dla pozostałych ról)
- [ ] wywołanie rankera jest widoczne w telemetrii pod rolą `ranker` i wliczane do miesięcznego limitu
- [ ] tryb `classic` działa jak dziś

## Testy
`RankerRoleTest`: poprawna odpowiedź, różne kolejności prezentacji, nieznane i zdublowane identyfikatory, lista krótsza i dłuższa, pusta lista, odpowiedź spoza formatu, błąd portu; treść promptu (brak techniki i ocen, obecność reguły wariantów i liczby puent). Testy `WidePipelineOrchestrator` na zaślepce rankera: cała pula ACCEPT trafia do rankera, kandydat z najniższym `composite` wygrywa po wskazaniu przez rankera, limit mechanizmu i pierwszego słowa na kolejności rankera, dopełnienie po `composite`, przycięcie do `ranker-pool-size`, fallback po błędzie, flaga wyłączona, pojedynczy kandydat. Test konfiguracji: brak cennika modelu rankera blokuje start. Testy `classic` bez zmian.

## Blokada
