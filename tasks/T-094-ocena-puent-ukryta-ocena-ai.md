---
id: T-094
epic: E-RT
title: Ocena puent przez użytkownika z ukrytą oceną AI
status: todo
depends_on: []
manual_review: true
---

## Cel
Użytkownik ocenia zwrócone przez AI puenty (skala 1-5) zanim zobaczy ocenę
Critica. Po ocenie konkretnej puenty jej ocena AI zostaje odsłonięta. Obie
oceny trafiają do bazy, żeby móc później sporządzić raport rozbieżności.

## Zakres

### 1. Trwały zapis oceny AI (Critic composite) per zwrócona puenta
- `AlternateEnding` (record, dziś tylko `text`) dostaje nowe pole
  `compositeScore` (nullable `Double`) — kompatybilny wstecznie konstruktor
  jednoargumentowy ustawia `null` (dla miejsc, które nie mają oceny, np.
  `MockAlternateEndingsGenerator`).
- `JokeOrchestrator` (classic) i `WidePipelineOrchestrator` (wide) muszą
  wypełnić `compositeScore` wartością `CriticRole.CriticReview.composite()`
  danego kandydata we WSZYSTKICH miejscach budujących finalną listę
  (`buildFinalList`/`buildScoredList`/ekwiwalenty) — gdy Critic jest
  wyłączony (`criticEnabled=false`), `compositeScore` zostaje `null`.
- Nowa kolumna `ai_composite_score` (nullable) na `joke_candidate` — migracja
  Flyway kolejnym wolnym numerem.
- `CandidateWriteService.saveOrFind(...)` przyjmuje i zapisuje
  `compositeScore`; `AlternateEndingSseController` przekazuje
  `ep.ending().compositeScore()` przy wywołaniu.

### 2. Ocena użytkownika (1-5) per kandydat
- Nowa tabela `joke_candidate_rating`: `id`, `candidate_id` (FK logiczny do
  `joke_candidate.id`, bez wymuszania FK na poziomie bazy — spójnie z
  `source_joke_id` w `JokeCandidate`), `owner_user_id`, `user_score`
  (smallint 1-5), `created_at`. Unikalny indeks `(candidate_id,
  owner_user_id)` — ponowna ocena tej samej puenty przez tego samego
  właściciela aktualizuje istniejący wiersz (upsert), nie tworzy duplikatu.
- `POST /api/jokes/{jokeId}/candidates/{candidateId}/rating` — body
  `{"score": 1-5}`. Walidacja zakresu (422 poza zakresem). Właściciel
  zweryfikowany przez `ownerUserId` kandydata (404 dla cudzego/innego
  żartu, analogicznie do istniejących wzorców autoryzacji w Arenie).

### 3. Ukrycie i odsłonięcie oceny AI — egzekwowane po stronie serwera
- Dopóki `owner_user_id` NIE ocenił danego `candidate_id`, ŻADNA odpowiedź
  API (w tym SSE, `GET /api/jokes/{id}`) nie ujawnia `ai_composite_score`
  tego kandydata temu właścicielowi.
- Odpowiedź `POST .../rating` (albo nowy `GET
  /api/jokes/{jokeId}/candidates/{candidateId}/rating`, do wyboru
  implementującego — udokumentuj decyzję) zwraca `aiScore` TYLKO dla
  kandydatów już ocenionych przez tego właściciela; `null`/brak pola gdy
  `ai_composite_score` nigdy nie zostało zapisane (np. Critic wyłączony,
  tryb mock).

### 4. Prosty raport rozbieżności (bez automatycznego dostrajania — poza
   zakresem, patrz niżej)
- `GET /api/jokes/candidates/rating-report` (zakres właściciela) — lista
  `{candidateId, userScore, aiScore, createdAt}` dla wszystkich ocenionych
  kandydatów tego właściciela. Bez normalizacji skal, bez agregacji —
  surowe dane do dalszej analizy właściciela.

## Poza zakresem
- UI (osobny task T-095).
- Automatyczne dostrajanie promptów/wag Critica na podstawie rozbieżności —
  tylko zapis danych pod przyszły ręczny/osobny raport.
- Zmiana zachowania generacji poza dodaniem `compositeScore` do
  `AlternateEnding` (zero zmiany logiki wyboru/przycięcia w obu trybach).

## Kryteria akceptacji
- [ ] `ai_composite_score` zapisywany dla każdej finalnie zwróconej puenty
      w obu trybach (classic i wide), `null` gdy Critic wyłączony/mock
- [ ] ocena użytkownika 1-5 zapisana, powtórna ocena aktualizuje (nie
      duplikuje) istniejący wiersz
- [ ] `aiScore` NIE jest zwracany przez żadne API dla kandydata, którego
      ten właściciel jeszcze nie ocenił
- [ ] `aiScore` jest zwracany po ocenieniu danego kandydata przez tego
      właściciela
- [ ] drugi użytkownik nie widzi cudzej oceny ani cudzej odsłoniętej oceny
      AI (autoryzacja po `ownerUserId`)
- [ ] raport rozbieżności zwraca wyłącznie dane właściciela żądania

## Testy
IT: zapis compositeScore w obu trybach (zaślepki LlmPort), ocena +
upsert, egzekwowanie ukrycia przed oceną / odsłonięcia po ocenie, izolacja
między właścicielami, raport rozbieżności.

## Blokada
