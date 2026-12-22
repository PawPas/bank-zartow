---
id: T-114
epic: E-TR
title: Ranker widzi REJECT Critica, ocena 1-5 na pelnej liscie kandydatow
status: todo
depends_on: [T-113]
manual_review: true
---

## Cel
Właściciel regularnie widzi w liście "wszystkie puenty" kandydatów odrzuconych przez Critica
(REJECT), które jego zdaniem są dobre. Dziś REJECT jest twardym murem: taki kandydat nigdy nie
trafia do rankera (T-112 wyklucza go z puli) i nigdy nie można go ocenić 1-5 (ocena z T-094/T-095
działa tylko dla finałowych propozycji z `generation_result`, a REJECT nigdy tam nie trafia).
Dwie zmiany: ranker dostaje szansę ocenić też kandydatów REJECT (może się z Criticiem nie zgodzić),
a właściciel może ocenić 1-5 KAŻDĄ puentę na pełnej liście, niezależnie od decyzji Critica i od tego,
czy weszła do finału — żeby zbierać dowody na to, że Critic jest zbyt surowy.

## Zakres

### Część 1: ranker widzi REJECT
- Pula rankera w `WidePipelineOrchestrator` (rozszerzona w T-112) dodatkowo zawiera kandydatów
  z decyzją REJECT Critica. Mają swój `composite` z pierwszego przejścia Critica (REJECT to wciąż
  ocena, nie brak oceny).
- Priorytet przy przycinaniu do `ranker-pool-size` (gdy pula przekracza limit): REJECT ma
  NAJNIŻSZY priorytet ze wszystkich (niżej niż kandydaci bez oceny z T-112) — to jedyna zmiana
  kolejności tierów z T-112, reszta bez zmian.
- Kandydat REJECT, którego ranker wskaże wystarczająco wysoko, MOŻE trafić do finału — to jest
  zamierzony efekt, nie błąd. Zero dodatkowej logiki blokującej.
- Zapis `ai_composite_score`/`ranker_score`/`ranker_position` dla kandydatów REJECT działa
  dokładnie tak jak dla pozostałych (bez zmian w `GenerationCandidateService`/T-110/T-113 — REJECT
  już dziś ma zapisany `ai_composite_score`, teraz dostanie też `ranker_score`/`ranker_position`
  gdy trafi do puli rankera).
- Telemetria `ranker_pool_count` rośnie odpowiednio (REJECT liczy się do puli wysłanej do rankera).

### Część 2: ocena 1-5 na pełnej liście, niezależna od Areny
- Istniejący mechanizm oceny z T-094/T-095 (`joke_candidate_rating`, klucz `(candidate_id,
  owner_user_id)` gdzie `candidate_id` to `joke_candidate.id` z Areny) NIE jest tu używany — REJECT
  i odfiltrowani przez filtr deterministyczny nigdy nie stają się `joke_candidate` (nie trafiają do
  Areny). Potrzebny jest NOWY, prostszy mechanizm oceny, przypięty wprost do efemerycznego
  `generation_candidate.id` (ten konkretny wiersz z tej konkretnej generacji), bez łańcucha
  walidacji przez `generation_result`/`generation_job`.
- Nowa tabela `generation_candidate_rating`: `id` (UUID), `candidate_id` (BIGINT, logiczne
  odwołanie do `generation_candidate.id`, bez FK), `owner_user_id` (TEXT), `user_score` (SMALLINT,
  1–5), `created_at`, `updated_at`. Unikalność `(candidate_id, owner_user_id)`. Upsert
  (`INSERT ... ON CONFLICT DO UPDATE`) — tu NIE ma "zamrożonej pierwszej oceny" (to nie jest
  wielokrotne wystąpienie tego samego pomysłu w czasie jak w T-094, to jednorazowy wiersz z jednej
  generacji), więc każda kolejna ocena po prostu nadpisuje poprzednią.
- Nowy endpoint `POST /api/jokes/{jokeId}/generation-candidates/{candidateId}/rating` (body:
  `{"score": 1-5}`). Walidacja: `candidateId` musi być `generation_candidate` należącym do
  generacji powiązanej z `jokeId` i z `owner_user_id` zalogowanego użytkownika (sprawdź przez
  `generation_candidate.generation_id` → `generation_job` → `jokeId`, analogicznie do istniejącego
  łańcucha w `CandidateRatingService`, ale bez wymogu `resultId`/`generation_result`). 404 gdy
  kandydat nie istnieje albo nie należy do tego żartu/właściciela. 422 gdy `score` poza 1–5.
- `GenerationCandidateDto` (lista "wszystkie puenty", T-096): nowe pole `userScore` (Integer,
  nullable) — ocena właściciela TEGO konkretnego kandydata, jeśli istnieje.
- UI, lista "wszystkie puenty" (`JokeDetails.tsx`): przy KAŻDEJ puencie (niezależnie od statusu
  ACCEPTED/REJECTED) widget oceny 1-5, analogiczny wizualnie do widgetu z T-095, ale podpięty pod
  nowy endpoint. Ocena jest widoczna od razu (bez ukrywania — ta lista już dziś pokazuje
  `aiScore`/`rankerScore` bez ukrywania, więc symetrycznie ocena właściciela też bez ukrywania;
  to inny mechanizm niż "ukryta ocena AI do czasu oceny właściciela" z T-094, który dotyczy tylko
  finałowych propozycji).
- Brak własnej oceny — widget pokazuje możliwość oceny (1-5, nic jeszcze nie wybrane), nie napis
  błędu.
- Logi/telemetria tego zapisu nie zawierają treści puenty (ta sama zasada co wszędzie).

## Poza zakresem
- Zmiana mechanizmu oceny finałowych propozycji z T-094/T-095 (zostaje bez zmian, osobny mechanizm).
- Raport rozbieżności AI vs właściciel dla tej nowej oceny (może być przyszły task, jeśli dane się
  przydadzą).
- Promowanie ocenionego przez właściciela kandydata REJECT z powrotem do Areny jako `joke_candidate`.
- Zmiana progu/kryteriów Critica.
- Zmiana reguły REJECT z filtra deterministycznego (ci nadal nigdy nie trafiają do rankera/puli —
  dotyczy wyłącznie REJECT **Critica**, nie REJECT filtra).
- Tryb `classic`.

## Kryteria akceptacji
- [ ] kandydat z decyzją REJECT Critica, wskazany przez rankera jako pierwszy, jest pierwszy w finale
- [ ] przy przycinaniu puli do `ranker-pool-size`, REJECT odpada jako pierwszy (niżej niż
      bez-oceny/REVISE-original z T-112)
- [ ] REJECT, który trafił do puli rankera, dostaje zapisany `ranker_score`/`ranker_position` jak
      każdy inny kandydat w puli
- [ ] kandydat REJECT, który NIE trafił do finału, nadal ma dostępną ocenę 1-5 na pełnej liście
- [ ] ocena 1-5 na pełnej liście działa dla KAŻDEGO statusu (ACCEPTED i REJECTED), niezależnie od
      tego czy kandydat wszedł do finału
- [ ] druga ocena tego samego kandydata przez właściciela nadpisuje pierwszą (brak zamrażania)
- [ ] ocena kandydata spoza żartu/właściciela albo nieistniejącego daje 404
- [ ] ocena poza zakresem 1–5 daje 422
- [ ] telemetria i logi nowego zapisu nie zawierają treści puenty
- [ ] filtr deterministyczny (odrzucenia przed Criticiem) działa jak dziś — ich REJECT to nadal
      twardy mur, bez zmian
- [ ] tryb `classic` działa jak dziś

## Testy
Testy `WidePipelineOrchestrator`: REJECT w puli rankera, REJECT wygrywa finał gdy ranker go wskaże
pierwszym, priorytet odpadania REJECT przy przycinaniu puli, zapis ranker_score/position dla REJECT.
IT nowego endpointu oceny: upsert bez zamrażania, 404 dla obcego/nieistniejącego kandydata, 422 dla
złego zakresu, zapis i odczyt przez `GenerationCandidateDto.userScore`. Test frontendu: widget oceny
widoczny dla ACCEPTED i REJECTED, zapis przez nowy endpoint, stan bez własnej oceny. Testy `classic`
bez zmian.

## Blokada
