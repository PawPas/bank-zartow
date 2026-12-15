---
status: done
---

# T-051: Hotfix — ranking Areny permanentnie pusty + stara etykieta przycisku

## Kontekst
Zgłoszenie użytkownika: "Tylko że oddałem głos" (ranking pusty mimo głosowania) oraz "Czemu
zwraca tylko dwie puenty?" (stara etykieta przycisku z czasów przed T-036).

## Przyczyna (bug 1 — krytyczny)
`VoteTransactor.applyVote` zapisywał `UserJokeRating` pod `rankingScope` wyliczonym jako
`language + "-jokes-v1"` (dla `"pl"`: `"pl-jokes-v1"`), a `ArenaController.getRanking`
domyślał parametr `rankingScope` na niezwiązany literal `"PRIVATE_JOKES"`. Frontend nigdy nie
wysyła `rankingScope` jawnie, więc zawsze trafiał w błędny default — ranking był permanentnie
pusty niezależnie od liczby oddanych głosów.

Dlaczego nie złapał tego żaden wcześniejszy test: `RankingReadIT` (T-045) używał własnego
`SCOPE="PRIVATE_JOKES"` po obu stronach (zapis bezpośrednio przez repozytorium, nie przez
prawdziwy `POST /vote`) — wewnętrznie spójny, ale nigdy nie przechodził przez realny
`VoteTransactor`.

## Fix
- `RankingScopes.java` — jedno źródło prawdy: `jokesScope(language)` (używane przez
  `VoteTransactor`) i `DEFAULT_PRIVATE_JOKES_SCOPE` (używane przez `ArenaController` jako
  `@RequestParam defaultValue`), oba dają identyczny string `"pl-jokes-v1"`.
- `RankingReadIT.SCOPE` zmieniony na realną wartość.
- Nowy test regresji `voteCastViaApiIsVisibleInRankingReadWithoutExplicitScopeParam` —
  przechodzi przez prawdziwy `POST /vote` i odczytuje ranking BEZ jawnego `rankingScope`
  (dokładnie jak frontend) — złapałby tę klasę błędu.

## Fix (bug 2 — kosmetyczny)
"Zaproponuj 3 puenty" → "Zaproponuj puenty" w `JokeDetails.tsx` (i testach) — liczba propozycji
nie jest już wymuszona od T-036, model sam decyduje ile dobrych pomysłów zwrócić.

## Kryteria akceptacji
- [x] test regresji łapiący dokładnie klasę błędu (prawdziwy vote-flow, bez jawnego scope)
- [x] `make test` zielony lokalnie (247 testów backend)
- [x] CI zielone dla finalnego HEAD przed merge
