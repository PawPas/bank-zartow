# T-050: Pokrycie testowe kryteriów MVP §12 briefu

Data: 2026-12-15

Dla każdego kryterium z §12 briefu v1.1 wskazany jest co najmniej jeden test potwierdzający
spełnienie kryterium. Testy „dodane w T-050" to testy uzupełnione przez ten task.

---

## Tabela mapowania kryterium → test

| Kryterium §12 | Test(y) | Status |
|---|---|---|
| **1.** Wszystkie prawidłowe propozycje AI mają trwałe identyfikatory i dostępne snapshoty. | `CandidatePersistenceIT.eachProposalInSseCreatesOneJokeCandidate` — każde zdarzenie SSE tworzy wiersz `JokeCandidate` z `candidateId`; `JokeCandidateIT.savesAndReadsAiGeneratedCandidate` — wszystkie pola snapshotu utrwalone i odczytywalne. | ✅ POKRYTE |
| **2.** Zapisanie jednej puenty do Banku nie usuwa pozostałych kandydatów i nie tworzy drugiej tożsamości rankingowej. | `BankSaveCandidateLinkIT.aiProposalSavedToBankReusesCandidateFromSse` — reużycie istniejącego `AI_GENERATED` kandydata zamiast duplikatu; `BankSaveCandidateLinkIT.deletingPunchlineDoesNotDeleteCandidate` — usunięcie puenty z Banku nie usuwa kandydata. | ✅ POKRYTE |
| **3.** Użytkownik może przeprowadzić pojedynek dwóch pełnych żartów oraz dwóch puent do identycznego wstępu, jeżeli posiada odpowiednie dane. | `DuelPairingIT.returnsPairForOwnerWithTwoCandidates` — tryb `ARENA_JOKES` działa. **ARENA_PUNCHLINES nie jest zaimplementowane w MVP** (`DuelPairingIT.rejectsArenaPunchlinesMode` zwraca 400). | ⚠️ LUKA FUNKCJONALNA (MVP, nie T-050) |
| **4.** Obsługiwane są wygrana A/B, remis, odrzucenie obu i pominięcie zgodnie z regułami Elo. | `EloRatingTest` — testy jednostkowe dla wszystkich 5 wyników (A_WINS, B_WINS, EQUALLY_FUNNY, BOTH_UNFUNNY, SKIPPED); `VoteIT.aWinsUpdatesEloFrom1500to1516And1484`; `VoteIT.bWinsUpdatesEloFrom1500to1484And1516` (**dodane T-050**); `VoteIT.equallyFunnyLeavesEloUnchangedAndIncrementsDrawsForBoth` (**dodane T-050**); `VoteIT.bothUnfunnyIncrementsNegativeCountWithoutChangingElo`; `VoteIT.skippedDoesNotCreateOrUpdateAnyRating`. | ✅ POKRYTE (uzupełnione T-050) |
| **5.** Ranking zmienia się dokładnie raz na ważny głos; retry i równoległe żądania nie psują punktacji. | `VoteIT.retryWithSameDuelIdDoesNotChangeRatingSecondTime`; `VoteIT.concurrentRequestsWithSameDuelIdResultInOnlyOneRatingUpdate`. | ✅ POKRYTE |
| **6.** Edycja źródłowego żartu nie zmienia historycznego tekstu ocenianej wersji. | `BankSaveCandidateLinkIT.editingJokeContentDoesNotChangeExistingCandidates` — setup i punchline kandydata pozostają zamrożone po edycji żartu-źródła. | ✅ POKRYTE |
| **7.** Jedyny użytkownik widzi swój prywatny ranking i rozpoznaje ratingi wstępne; dane nie są publiczne. | `RankingReadIT.returnsCandidatesSortedByEloDescWithCorrectProvisionalFlag` — flaga `provisional` dla `comparisonCount < 5`; `RankingReadIT.otherOwnerRatingsAreNotVisible` — izolacja właścicieli; `RankingReadIT.unauthenticatedRankingRequestReturns401` (**dodane T-050**) — dane nie są publiczne; `ArenaRanking.test.tsx` — komponent pokazuje odznakę „wynik wstępny" tylko dla wstępnych ratingów. | ✅ POKRYTE (uzupełnione T-050) |
| **8.** Backend może odtworzyć ranking z historii zdarzeń. | `RatingReplayIT.replayProducesBitIdenticalRatingsToIncrementalUpdates` — odtworzony ranking bit-identyczny z przyrostowym; `RatingReplayIT.replayIsIdempotent` — wielokrotny replay daje ten sam wynik. | ✅ POKRYTE |
| **9.** Funkcjonalność Areny nie wymaga LLM, a generowanie działa również bez danych o preferencjach. | Wszystkie integracyjne testy Areny (`JokeCandidateIT`, `JokeComparisonIT`, `VoteIT`, `DuelPairingIT`, `RankingReadIT`, `RatingReplayIT`) ustawiają `app.post.anthropic.enabled=false` — Anthropic API jest wyłączone. `CandidatePersistenceIT` weryfikuje, że mock generator produkuje kandydatów bez LLM. `ArenaEndToEndIT.generateCandidatesWithoutLlmThenPlayArenaAndSeeUpdatedRanking` (**dodane T-050**) — cała ścieżka Arena od generowania do rankingu bez LLM. | ✅ POKRYTE (uzupełnione T-050) |
| **10.** Istnieją testy jednostkowe Elo, integracyjne zapisu głosu, idempotencji, autoryzacji i replayu oraz testy podstawowej ścieżki UI. | `EloRatingTest` (jednostkowe Elo); `VoteIT` (integracja głosu + idempotencja + autoryzacja); `RatingReplayIT` (replay); `DuelPairingIT.unauthenticatedRequestReturns401` + `VoteIT.unauthenticatedVoteReturns401` + `VoteIT.voteOnCandidateOwnedByOtherUserReturns404` (autoryzacja); `ArenaDuel.test.tsx` + `ArenaRanking.test.tsx` (UI). | ✅ POKRYTE |
| **11.** Ustalono i wdrożono zasady przechowywania i usuwania danych MVP. | Brak testów — **T-049 (retencja) jest wstrzymany**. Kryterium nie jest spełnione w obecnej implementacji. | ❌ LUKA (T-049 blocked) |

---

## Testy dodane w T-050

| Plik | Metoda | Pokrywane kryterium |
|---|---|---|
| `VoteIT` | `bWinsUpdatesEloFrom1500to1484And1516` | §12 kryterium 4 (B_WINS integration) |
| `VoteIT` | `equallyFunnyLeavesEloUnchangedAndIncrementsDrawsForBoth` | §12 kryterium 4 (EQUALLY_FUNNY integration) |
| `RankingReadIT` | `unauthenticatedRankingRequestReturns401` | §12 kryterium 7 (dane nie są publiczne) |
| `ArenaEndToEndIT` | `generateCandidatesWithoutLlmThenPlayArenaAndSeeUpdatedRanking` | §12 kryteria 9+10 (ścieżka E2E bez LLM) |

---

## Znane luki (poza zakresem T-050)

- **Kryterium 3 / ARENA_PUNCHLINES**: tryb `ARENA_PUNCHLINES` nie jest zaimplementowany w MVP.
  Wymagana osobna decyzja i task (poza T-050).
- **Kryterium 11 / retencja**: T-049 jest wstrzymany przez właściciela — brak implementacji
  i testów zasad przechowywania/usuwania danych.
