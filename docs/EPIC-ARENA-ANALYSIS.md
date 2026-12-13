Poniżej pełna treść analizy i roadmapy, bez skracania.

---

# Bank żartów — Arena humoru: analiza briefu v1.1 wobec realnego repo + roadmapa E1–E4

Data: 2026-12-13
Autor: analiza na podstawie inspekcji repozytorium `bank-zartow` (detached HEAD na `origin/main`, HEAD `49f6006`)
Zakres: odpowiedzi na „Otwarte decyzje" (sekcja 13 briefu), słabe punkty briefu wobec kodu, roadmapa Etapu 1 (E1–E4). **Bez kodu, bez branchy, bez PR.**

---

## 0. Realny stan repozytorium (fakty, nie brief)

### 0.1. Stack — brief się myli co do bazy

- **Baza: PostgreSQL + Flyway + Spring Data JPA (Hibernate `ddl-auto=validate`).** NIE MongoDB.
  Potwierdzenie: `CONVENTIONS.md` §Stack, `application.properties` (`spring.jpa.hibernate.ddl-auto=validate`), katalog migracji `backend/src/main/resources/db/migration/V1..V5`, Testcontainers z realnym Postgresem (zakaz H2).
- Backend: Java 21, Spring Boot, **model MVC** (nie WebFlux). Reactor (`Mono`/`Flux`) używany wyłącznie w module `post` do orkiestracji generowania i SSE; utrwalanie jest JPA (świadoma decyzja z E-RX, SCOPE §E-RX „Poza zakresem").
- Frontend: React + TypeScript (strict) + Vite, jeden moduł klienta API (`frontend/src/api/client.ts`).
- Jedna usługa na Railway: Spring Boot serwuje zbudowany frontend jako zasoby statyczne.

### 0.2. Istniejący model danych (5 migracji)

| Tabela | Kolumny | Uwagi |
|---|---|---|
| `application_info` | id, name | techniczna, z V1 |
| `joke` | id, **content**, created_at, updated_at, **version** (optimistic lock), **punchline_start** (nullable, code points) | `content` to kompletny oryginał; `punchline_start` = opcjonalny podział wstęp/puenta |
| `login_token` | id, token_hash (unique), created_at, expires_at, used_at, invalidated_at | magic-link, tylko hash |
| `punchline` | id, **joke_id** (FK CASCADE), content, **selected**, created_at, version | partial unique index `where selected` → najwyżej jedna wybrana na żart |

**Czego NIE MA w schemacie (kluczowe dla briefu):**
- **Brak jakiejkolwiek kolumny `user_id` / `owner_user_id`** w całym backendzie (grep: 0 trafień). Produkt jest fizycznie single-user: tożsamość = „zalogowana sesja albo nie".
- **Brak kolumny `status` żartu** (migracja z T-015 nie istnieje — task `todo`).
- **Brak tabeli tagów** (T-016 nie istnieje — `todo`).
- **Brak jakiejkolwiek persystencji generowania**: żadnego `generation`, `candidate`, `model`, `prompt_version`. Propozycje AI są efemeryczne.

### 0.3. Uwierzytelnianie — brief się myli co do „zachowaj istniejące logowanie hasłem"

- **Jedyna metoda logowania to magic-link** (`SecurityConfig` komentarz: „decyzja D-ML5: password authentication was removed"). Logowanie hasłem zostało USUNIĘTE. SCOPE.md §D2 jest w tym punkcie nieaktualny względem kodu.
- Jedno konto, jeden skonfigurowany adres e-mail (zmienna środowiskowa), bez rejestracji, bez ról.
- Sesja: standardowy Spring Security + `JSESSIONID` (HttpOnly, SameSite=Lax, Secure z env), CSRF przez cookie `XSRF-TOKEN` + nagłówek `X-XSRF-TOKEN`. `/api/**` wymaga sesji, 401 zamiast redirectu (SPA sama pokazuje login).
- Produkcyjne włączenie magic-linka (T-026) jest `blocked` (czeka na realnego dostawcę e-mail + decyzje właściciela). Czyli na produkcji logowanie realnie może jeszcze nie działać — osobny wątek, patrz Ryzyka.

### 0.4. Istniejące generowanie (moduł `post`)

- Przepływ: `AlternateEndingSseController` (`GET /api/jokes/{id}/alternate-endings/stream`, SSE) → `AlternateEndingsService` (reguły: limit liczby, limit długości w code points, timeout całkowity, mapowanie błędów, **brak fallbacku na innego dostawcę**) → `AlternateEndingsGenerator` (port).
- Implementacje portu: `MockAlternateEndingsGenerator` (testy/lokalnie) oraz `JokeOrchestrator` (realny pipeline Analyzer → Writer → Critic → Doctor, Anthropic, włączany `app.post.anthropic.enabled=true`).
- **Writer na Opus** (T-034), pipeline sterowany flagami `app.post.pipeline.{analyzer,critic,doctor}Enabled` (`PipelineProperties`). Filozofia T-036: Writer sam wybiera max 3 propozycje, próg `selfScore >= 7`, deduplikacja po `technique`.
- **Request do generowania**: `AlternateEndingsRequest(intro, originalEnding)` — budowany z `joke.content` i `punchline_start` (gdy jest podział) w `AlternateEndingSseController.buildRequest`.
- **Event do frontu**: `AlternateEndingProposalEvent(text)` — **wyłącznie tekst**. Żadnego id, modelu, pochodzenia, score.
- **Kontroler jawnie „niczego nie zapisuje"**: propozycje żyją tylko jako `string[]` w stanie React (`JokeDetails.tsx`). Zapis = ręczne `POST /api/jokes/{id}/punchlines` z samym tekstem → wiersz `punchline(content, selected)`. Pierwsza dodana puenta staje się `selected` automatycznie.

To jest dokładnie luka, którą adresuje E1 briefu: **dziś niewybrane propozycje AI giną bezpowrotnie po odświeżeniu**, a zapisane tracą pochodzenie (model/prompt/generacja).

### 0.5. Stan tasków (źródło prawdy: pliki na `main`)

- **E0** (T-001..T-007): done, poza **T-007 (wdrożenie Railway) `todo`**.
- **E1** (Bank żartów): done T-013, T-014, T-018, T-019, T-027, T-028. **Nadal `todo`: T-015 (statusy), T-016 (tagi), T-017 (filtry+paginacja).** Czyli E1 z SCOPE.md **nie jest domknięty**.
- **E-RX / E2 / E3** (generowanie, pipeline): T-008..T-012, T-029..T-034, T-036 done; **T-026 `blocked`** (produkcyjny magic-link).
- Uwaga porządkowa: T-036 deklaruje `depends_on: [T-035]`, a **pliku T-035 brak** w `tasks/`. Drobna niespójność backlogu.

> Wniosek: zanim w ogóle sensownie ruszy Arena (E1/E2/E3 briefu), warto wiedzieć, że „E1 produktowy" wg SCOPE.md ma jeszcze otwarte statusy/tagi/filtry. Arena briefu NIE zależy od tagów ani statusów, więc może iść równolegle — ale planując, nie mylmy „E1 briefu" (katalog kandydatów) z „Epikiem 1 SCOPE.md" (Bank żartów).

---

## 1. Odpowiedzi na „Otwarte decyzje przed planowaniem" (sekcja 13 briefu)

Legenda: **[KOD]** = da się rozstrzygnąć z repo; **[WŁAŚCICIEL]** = decyzja produktowa; **[KOD+WŁAŚCICIEL]** = kod wyznacza ramy, ale wybór należy do właściciela.

### Pytanie 1 — schemat jokes / alternatywnych puent / API generowania; czy kandydat = logiczna wersja istniejącego modelu? **[KOD]**

- Schemat: patrz §0.2. `joke` (oryginał + opcjonalny `punchline_start`), `punchline` (alternatywy, FK do żartu, jedna `selected`). API generowania: SSE strumień samego tekstu, nic nie zapisuje (§0.4).
- **Czy kandydat może być logiczną wersją istniejącego modelu zamiast nowej kolekcji?** Odpowiedź z kodu: **nie wprost na obecnych tabelach.** Powody:
  1. `JokeCandidate` briefu wymaga **niezmiennego snapshotu wstęp+puenta**. Dzisiejsza `punchline` trzyma tylko `content` (samą puentę) i jest powiązana z **mutowalnym** `joke.content`. `JokeService.updateContent` nadpisuje treść żartu i **kasuje `punchline_start`** — czyli „wstęp" powiązany z historyczną puentą NIE jest zamrożony. To łamie wymóg briefu „historyczne głosy przy tekście, który użytkownik widział".
  2. Niewybrane propozycje AI dziś w ogóle nie istnieją w bazie — nie ma czego „logicznie" oznaczać.
  3. `punchline` nie ma `origin/model/promptVersion/generationId/contentHash/language/setupGroupId`.
- **Rekomendacja (do zatwierdzenia przez właściciela):** wprowadzić **nową tabelę `joke_candidate`** jako niezmienny snapshot (setup + punchline + metadane), a `punchline`/`joke` pozostawić jako edytowalny Bank i powiązać przez `source_joke_id` / opcjonalne `candidate_id`. To zgodne z §3.2 briefu („zapis kandydata w Banku tworzy powiązanie, nie zmienia tożsamości rankingowej"). Kandydat ≠ wiersz `punchline`.

### Pytanie 2 — Arena jako osobna zakładka czy dostępna też z widoku generowania? **[WŁAŚCICIEL]**

Decyzja produktowa/UX. Kod tego nie przesądza. Kontekst z repo: frontend jest prosty (lista + szczegóły + ekran logowania), nawigacja w `App.tsx` jest ręczna (bez routera). Minimalnie: osobna zakładka „Arena" na równi z listą żartów; wejście z `JokeDetails` może być skrótem w kolejnej iteracji. Analogia D-przycisku z pamięci projektu (puenty w JokeDetails) sugeruje, że właściciel lubi wpinać funkcje w istniejące widoki — ale to jego decyzja.

### Pytanie 3 — MVP: oba tryby Areny czy najpierw pełne żarty? **[WŁAŚCICIEL]** (z silną rekomendacją z kodu)

Rekomendacja techniczna: **najpierw `ARENA_PUNCHLINES` (puenty do wspólnego wstępu), potem `ARENA_JOKES`.** Uzasadnienie z kodu:
- Realnych danych do porównań puent jest DZIŚ najwięcej „pod ręką": generowanie produkuje wiele propozycji do jednego wstępu (ten sam `setupGroupId`), a użytkownik i tak musi wybrać jedną z 3. Arena puent = naturalne rozszerzenie istniejącego przycisku „Zaproponuj 3 puenty".
- `ARENA_JOKES` wymaga wielu kompletnych, ocenialnych żartów w Banku — a Bank jednego użytkownika na starcie bywa pusty/mały (patrz pytanie 4).
- Brief (§4.1, §5.2) i tak każe trzymać oba rankingi (`PRIVATE_PUNCHLINES`, `PRIVATE_JOKES`) rozłącznie, więc infrastruktura jest wspólna, a tryb puent jest tańszy w danych wejściowych.
- To i tak decyzja właściciela (zakres MVP), ale z perspektywy repo tryb puent jest „najniżej wiszącym owocem".

### Pytanie 4 — skąd początkowe pary przy zbyt małej liczbie żartów? **[WŁAŚCICIEL]**

Decyzja produktowa. Opcje możliwe technicznie:
- (a) Arena puent działa od pierwszej generacji (2+ propozycje do jednego wstępu) — nie wymaga dużego Banku. **Najtańsze.**
- (b) Przy braku par: komunikat + CTA „wygeneruj puenty" / „dodaj żart" (brief §4.1 tego wymaga tak czy siak).
- (c) Seed z własnych istniejących żartów — ale dziś Bank może być pusty.
- Brief wprost zakazuje cudzych żartów i publicznego katalogu w MVP. Właściciel wybiera, czy MVP w ogóle dopuszcza Arenę żartów przy <N żartach.

### Pytanie 5 — retencja nieocenionych propozycji / archiwów / historii głosów? **[WŁAŚCICIEL]**

Decyzja produktowa (brief §10 jawnie: „nie ustalono okresu retencji"). Kod nie narzuca nic. Wymagania techniczne, które z tego wynikają (do uwzględnienia niezależnie od liczby dni):
- historia głosów (`joke_comparison`) musi być niezmienna i odtwarzalna (replay),
- usunięcie żartu/kandydata musi poprawnie zaktualizować projekcje i nie przywracać treści przy replayu.
Właściciel ustala okres; roadmapa (E4) dowozi mechanizm usuwania/anonimizacji niezależnie od wybranej liczby.

### Pytanie 6 — czy dopuszczamy cofnięcie głosu? **[WŁAŚCICIEL]**

Decyzja produktowa. Brief (§6) sam sugeruje: korekta jako **osobne zdarzenie**, nie mutacja. Rekomendacja techniczna, jeśli właściciel chce cofania: model event-sourcing (głos niezmienny, „undo" to nowe zdarzenie kompensujące + replay projekcji). W MVP można świadomie **nie** wprowadzać cofania (prościej, zgodne z „jeden zakończony głos na duelId"). To wybór właściciela; roadmapa zakłada brak cofania w E3 i wskazuje punkt rozszerzenia.

### Pytanie 7 — mechanizmy uwierzytelniania i transakcji; jak reprezentować jednego właściciela? **[KOD]**

- **Uwierzytelnianie:** magic-link + sesja Spring Security + CSRF (§0.3). Hasło usunięte (D-ML5). `/api/**` chronione. To wystarcza Arenie: każdy endpoint `/api/arena/**` automatycznie wymaga sesji.
- **Transakcje:** PostgreSQL + Spring Data JPA → pełne `@Transactional` (ACID), optimistic locking przez `@Version` już używany (`joke`, `punchline`). **Obawa briefu o „transakcje MongoDB przy odpowiedniej konfiguracji" jest bezprzedmiotowa** — mamy mocniejszy model transakcyjny za darmo. Atomowy zapis głosu + aktualizacja dwóch ratingów = jedna transakcja JPA; idempotencja przez unikalny `duel_id`.
- **Jak reprezentować jednego właściciela bez systemu wieloużytkownikowego:** skoro nie ma tabeli użytkowników ani `user_id`, rekomendacja z kodu: **stały identyfikator właściciela po stronie backendu** (np. stała `OWNER_USER_ID` = jedna wartość konfiguracyjna/konstanta), zapisywana w nowych tabelach Areny jako `owner_user_id` od pierwszego dnia. To spełnia brief (§2 „zachować ownerUserId w modelu danych") bez budowania rejestracji. Nie dokładać `user_id` do istniejących `joke`/`punchline` w MVP (niepotrzebna migracja danych); wiązać Arenę z właścicielem na poziomie nowych tabel.
  - **[WŁAŚCICIEL]** musi tylko potwierdzić: jedna stała wartość właściciela vs. wyprowadzanie z konta/adresu magic-linka. Rekomendacja: stała konfiguracyjna, bo konto jest dokładnie jedno.

### Pytanie 8 — reset profilu i niezależny reset rankingu; wpływ na historię? **[WŁAŚCICIEL]**

Decyzja produktowa i dotyczy Etapu 2 (profil to E7 briefu). Technicznie: skoro ranking jest **projekcją** z niezmiennej historii, „reset rankingu" = wyczyszczenie projekcji + opcjonalnie oznaczenie historii jako „nie licz do bieżącego rankingu" (bez kasowania zdarzeń, by replay był możliwy). Reset profilu (E7) niezależny od rankingu. Do rozstrzygnięcia przez właściciela; poza MVP E1–E4 (poza zaprojektowaniem historii tak, by reset był później możliwy).

### Pytanie 9 — jak mierzyć sukces pierwszego eksperymentu personalizacji i budżet tokenów? **[WŁAŚCICIEL]**

Poza E1–E4 (to E6/E7). Decyzja produktowa + budżetowa. Kontekst z repo/pamięci: dostawca i limity są już częściowo ustalone (D3: Console API key, limit workspace $10/mo, model `claude-haiku-5-5` dla ścieżek pomocniczych; Writer na Opus). Metryki sukcesu (A/B spersonalizowany vs standardowy Writer, win-rate na tych samych wstępach) opisuje brief §9 — ale progi i budżet to decyzja właściciela.

### Pytanie 10 — decyzje etapu ogólnopolskiego **[WŁAŚCICIEL, odłożone]**

Brief sam mówi: nie rozstrzygać na potrzeby MVP. Poza zakresem E1–E4. Zostawić jako wizję (E8–E11).

---

## 2. Słabe punkty briefu wobec realnej implementacji

### 2.1. Błędne/nieaktualne założenia faktograficzne

1. **MongoDB.** §2 i §6 zakładają MongoDB „do potwierdzenia" i piszą o „transakcjach MongoDB", indeksach kolekcji itd. **Realnie: PostgreSQL + Flyway + JPA.** Cała terminologia „kolekcje", „projekcja idempotentna zamiast transakcji" jest nietrafiona — mamy transakcje ACID i optimistic locking. Większość §6 „Wymagania spójności" jest łatwiejsza do spełnienia, niż brief zakłada.
2. **„Zachować istniejące uwierzytelnianie / logowanie hasłem" (§2, nawiązanie do SCOPE D2).** Hasło zostało **usunięte** (D-ML5); jedyne logowanie to magic-link, a jego produkcyjne włączenie (T-026) jest `blocked`. Brief mówi „wykorzystać istniejący mechanizm tożsamości" — mechanizm istnieje (sesja), ale **nie ma pojęcia userId ani tabeli użytkownika**, więc „zachować ownerUserId w modelu danych" trzeba dopiero wprowadzić (nie „zachować").
3. **„Wykorzystać istniejące kolekcje jokes/candidates".** Nie ma kolekcji kandydatów ani niewybranych propozycji — propozycje AI są efemeryczne (`string[]` w React). Brief w §3.4 opisuje cykl życia kandydata tak, jakby backend już zapisywał pokazane propozycje — **nie zapisuje**. To nie drobny szczegół, to rdzeń pracy E1.

### 2.2. Niezgodności z modelem danych / tożsamością ocenianej wersji

4. **Niezmienność ocenianej wersji vs. mutowalny `joke.content`.** Brief §3.2 wymaga, by oceniany był niezmienny snapshot wstęp+puenta. Dziś: `joke.content` jest edytowalny, a `updateContent` dodatkowo **kasuje `punchline_start`**. `punchline` trzyma samą puentę bez snapshotu wstępu. Czyli dzisiejszy model **nie gwarantuje** niezmienności tekstu, który użytkownik widział podczas głosu. Wymaga to osobnego snapshotu w `joke_candidate` (nie da się „nałożyć" rankingu na istniejące tabele bez złamania wymogu — patrz pytanie 1).
5. **`setupGroupId` / `language` nie istnieją.** Arena puent (ten sam wstęp) wymaga grupowania po wstępie i języku. Dziś nie ma ani pola języka, ani identyfikatora grupy wstępu. `language` trzeba wprowadzić (albo przyjąć stałą „pl" w MVP i jawnie to zapisać jako decyzję).
6. **`contentHash`/deduplikacja.** Brief chce deduplikacji kandydatów po znormalizowanej treści. Istnieje `TextNormalizer` (jest `TextNormalizerTest`), więc jest cegiełka — ale polityka duplikatów to nowa logika.

### 2.3. Sprzeczności wewnętrzne / luki specyfikacji

7. **`status: GENERATED | PROMOTED | ARCHIVED` kandydata vs. „negatywny głos nie zmienia statusu globalnie" (§3.3).** Brief miesza dwa znaczenia „statusu": cykl życia treści i wynik oceny. Trzeba jawnie rozdzielić (cykl życia kandydata ≠ sygnał oceny w `user_joke_rating`). Luka do doprecyzowania.
8. **Zakresy rankingu a jeden głos.** §5.2: „nie aktualizować automatycznie obu prywatnych rankingów jednym głosem" — OK, ale to oznacza, że tryb Areny determinuje `rankingScope`, a brief nigdzie nie mówi, co zrobić, gdy ten sam kandydat występuje w obu zakresach. Do doprecyzowania (prawdopodobnie: osobne wiersze `user_joke_rating` per scope — i to jest spójne z unikalnym kluczem `userId+rankingScope+candidateId`).
9. **Elo zależne od kolejności, a „równoległe głosowania".** Brief chce i determinizmu replayu, i odporności na współbieżność. Przy jednym użytkowniku współbieżność jest marginalna (jedna osoba, telefon), więc wymóg „równoległe głosowania nie gubią aktualizacji" jest realny tylko dla podwójnego kliknięcia/retry — rozwiązywalny przez unikalny `duel_id` + transakcję. Brief przecenia problem współbieżności dla single-user (choć sam mechanizm i tak warto zrobić poprawnie).
10. **Numeracja epików.** Brief ma E1–E11, a repo ma już własne „Epiki" (E0–E3 + E-RX + E-ML) w SCOPE.md. **Kolizja nazewnictwa**: „E1" briefu (katalog kandydatów) ≠ „Epik 1" SCOPE.md (Bank żartów). To realne ryzyko nieporozumień przy planowaniu. Trzeba nadać nową przestrzeń nazw (np. E-AR dla Areny), a nie reużywać „E1–E4".

### 2.4. Ryzyka architektoniczne / nadmiar ambicji w MVP

11. **Nadmiarowo rozbudowany model danych jak na single-user.** Brief proponuje 5 kolekcji + mnóstwo pól opcjonalnych (`workflowVersion`, `optionalExperimentId`, `ratingAlgorithmVersion`, `optionalReason`...). Dla jednego użytkownika i MVP to dużo. Rekomendacja: zrobić **rdzeń** (`joke_candidate`, `joke_comparison`, `user_joke_rating`) i dodawać pola telemetryczne przyrostowo. Większość pól można wprowadzić jako nullable od startu bez implementowania logiki.
12. **Event-sourcing + replay jako wymóg MVP (§6, §12 „Backend może odtworzyć ranking z historii").** To realne i wartościowe (Elo zależy od kolejności), ale podnosi poprzeczkę. Dla single-user warto: historia jest źródłem prawdy, projekcja odtwarzalna. Trzeba to jednak świadomie wycenić — to nie „darmowy" wymóg.
13. **Mieszanie trybów i priorytetów doboru par (§4.3 „Dalsze ulepszenia").** Brief sam oznacza je jako „dalsze" (E5). Dobrze — ale łatwo wciągnąć je do MVP. Trzymać MVP przy najprostszym doborze (losowa para z uprawnionego katalogu, ten sam język, różne candidateId, w trybie puent ten sam `setupGroupId`).
14. **Telemetria generowania (§9) a brak persystencji generowania dziś.** Żeby liczyć „koszt na zapisaną puentę", „win rate modeli/promptów na tych samych wstępach" itd., trzeba najpierw utrwalić `generationId/model/promptVersion` — czego dziś nie ma. To realna, niemała praca (E1/E4), a brief traktuje telemetrię jako niemal gotową.
15. **Zależność od niedomkniętego E0/E1 SCOPE.md.** T-007 (Railway) `todo`, T-026 (produkcyjny magic-link) `blocked`, a statusy/tagi/filtry (T-015/16/17) `todo`. Arena ich nie potrzebuje funkcjonalnie, ale **produkcyjne uruchomienie Areny zależy od działającego logowania i wdrożenia** — to trzeba nazwać wprost jako warunek brzegowy, nie część Areny.

---

## 3. Roadmapa implementacji (Etap 1 — Single-user MVP, E1–E4 briefu)

### 3.1. Założenia planistyczne

- **Nowa przestrzeń nazw epików:** `E-AR` (Arena), żeby nie kolidować z E0–E3/E-RX/E-ML repo. Mapowanie na brief: E-AR ≈ E1+E2+E3+E4 briefu.
- **Numeracja tasków:** kolejne wolne `T-037+` (ostatni istniejący to T-036; T-035 brakuje — do uporządkowania osobno, nie w tej roadmapie).
- Każdy task = jeden branch `task/T-XXX-...`, jeden PR, zielony `make test`, format z `tasks/README.md`. Taski dotykające modelu danych/architektury → `manual_review: true` (jak cała linia E1 w repo).
- Migracje: kolejne `V6__...`, `V7__...` (ostatnia to V5). Istniejących nie ruszać.
- Tożsamość właściciela: stała `owner_user_id` w nowych tabelach (patrz pytanie 7) — **wymaga potwierdzenia właściciela przed T-037**.

### 3.2. Co można zacząć OD RAZU (bez nowej decyzji właściciela)

Fundament, który jest czysto techniczny i zgodny z briefem bez rozstrzygania spornych kwestii produktowych:
- utrwalanie kandydatów (snapshot + metadane) — luka jest jednoznaczna,
- algorytm Elo jako czysta funkcja (testy jednostkowe) — brief podaje wzór i K,
- model historii pojedynków + idempotencja po `duel_id`.

### 3.3. Co WYMAGA decyzji właściciela PRZED startem danego taska

| Decyzja | Blokuje | Rekomendacja |
|---|---|---|
| D-AR-1: stała tożsamość właściciela (`owner_user_id`) — forma | T-037 (migracja) | stała konfiguracyjna |
| D-AR-2: zakres trybów MVP (puenty i/lub żarty) | T-041/T-042 (UI Areny) | najpierw puenty |
| D-AR-3: język — stała „pl" czy pole wielojęzyczne | T-037 (pole `language`) | stała „pl" zapisana jako decyzja |
| D-AR-4: cofanie głosu w MVP? | T-040 (model głosu) | brak cofania w MVP |
| D-AR-5: retencja/usuwanie (liczba dni) | T-046 (retencja) | ustalić przed E4, nie blokuje E1–E3 |
| D-AR-6: Arena jako zakładka vs. wejście z JokeDetails | T-041 (nawigacja) | osobna zakładka |
| D-AR-7: numeracja/porządek backlogu (kolizja E1, brak T-035) | porządek, nie kod | osobny task porządkowy |

### 3.4. Sekwencja tasków i kolejność PR-ów

Fazy odpowiadają epikom briefu. Strzałki = zależności (`depends_on`).

#### Faza E1 briefu — Trwały katalog kandydatów

- **T-037 — Model `joke_candidate` (migracja + encja + repo).** Nowa tabela: `id, owner_user_id, source_joke_id (null), setup_group_id, setup, punchline, language, origin (AI_GENERATED|USER_CREATED|IMPORTED), visibility (PRIVATE), status, generation_id (null), model (null), prompt_version (null), content_hash (null), created_at`. Indeksy: `owner_user_id+visibility+language`, `setup_group_id+language`, unikalny na `content_hash` w obrębie właściciela/zakresu (polityka duplikatów). *Zależy od D-AR-1, D-AR-3.* `manual_review: true`. **PR #1.**
- **T-038 — Persystencja propozycji przy generowaniu.** Backend po walidacji strumienia zapisuje pokazane propozycje jako kandydatów (`origin=AI_GENERATED`, `setup_group_id` z wstępu+języka), nadaje `candidateId`, **rozszerza event SSE o `candidateId`** (wstecznie kompatybilnie: dodatkowe pole w `AlternateEndingProposalEvent`). Idempotencja zapisu (retry nie dubluje). *Zależy od T-037.* **PR #2.** To domyka kryterium MVP „wszystkie pokazane propozycje mają trwałe ID i snapshot".
- **T-039 — Powiązanie „zapis do Banku" z kandydatem (bez drugiej tożsamości).** `POST /punchlines` (lub nowy przepływ) wiąże zapisywaną puentę z istniejącym `candidateId` zamiast tworzyć nową tożsamość rankingową; kandydat dla ręcznie dodanych puent/żartów (`origin=USER_CREATED`). *Zależy od T-037, T-038.* **PR #3.** Domyka kryterium „zapis jednej puenty nie tworzy drugiej tożsamości rankingowej".

#### Faza E3 briefu — Elo i historia (robione przed UI Areny, bo UI go potrzebuje)

- **T-040 — Model historii `joke_comparison` + `user_joke_rating` (migracje + encje).** `joke_comparison`: `duel_id (unique), owner_user_id, candidate_a_id, candidate_b_id, arena_mode, ranking_scope, language, setup_group_id (null), result, optional_reason (null), created_at, sequence, rating_algorithm_version`. `user_joke_rating`: unikalny `owner_user_id+ranking_scope+candidate_id`, `elo, wins, losses, draws, comparison_count, negative_count, updated_at, algorithm_version`. *Zależy od T-037, D-AR-4.* **PR #4.**
- **T-041 — Algorytm Elo jako czysta funkcja + testy jednostkowe.** Wzór z §5.1 (start 1500, K=32 konfigurowalny, S dla A_WINS/B_WINS/EQUALLY_FUNNY; BOTH_UNFUNNY → bez Elo, +negativeCount; SKIPPED → nic). Bez Springa, bez bazy. *Zależy od: nic (można równolegle z T-037..T-040).* **PR #5** (może iść wcześnie).
- **T-042 — Zapis głosu atomowo + idempotencja + projekcja.** `POST /api/arena/duels/{duelId}/vote`: jedna transakcja JPA — zapis `joke_comparison` (unikalny `duel_id`) + aktualizacja dwóch `user_joke_rating`. Retry/podwójny klik nie nalicza dwa razy. Autoryzacja obiektowa (oba kandydaty należą do właściciela). *Zależy od T-040, T-041.* **PR #6.**
- **T-043 — Replay projekcji z historii.** Odtworzenie `user_joke_rating` z `joke_comparison` wg `sequence` → identyczny wynik dla tego samego algorytmu/kolejności. Test integracyjny replayu. *Zależy od T-042.* **PR #7.** Domyka kryterium „backend odtwarza ranking z historii".

#### Faza E2 briefu — Arena (dobór par + UI)

- **T-044 — Dobór par (backend, bez LLM).** `POST /api/arena/duels` z `mode` + opcjonalnym `setupGroupId`. MVP: losowa para z uprawnionego katalogu, ten sam `language`, różne `candidateId`, różny tekst; w trybie puent obowiązkowy ten sam `setupGroupId`. Obsługa braku par (odpowiedź „brak par"). Losowanie pozycji A/B. *Zależy od T-037, T-040; D-AR-2.* **PR #8.**
- **T-045 — Ranking: odczyt.** `GET /api/arena/rankings/me` z `rankingScope`, paginacją, flagą „wstępny" (<5 pojedynków). Opcjonalnie `GET /api/arena/comparisons/me`. *Zależy od T-042.* **PR #9.**
- **T-046 — UI Areny (frontend).** Widok pojedynku: wstęp raz (tryb puent), A/B anonimowe (bez modelu/score/pochodzenia przed głosem), 5 wyników głosowania, wynik po głosie → następna para, obsługa braku par (CTA do generowania/Banku). Zakładka „Arena". Przez jeden moduł klienta API. *Zależy od T-044, T-042; D-AR-6, D-AR-2.* `manual_review: true` (UX). **PR #10.**
- **T-047 — Widok prywatnego rankingu (frontend).** Lista z ratingami, oznaczenie ratingów wstępnych, zaokrąglanie dopiero na UI. *Zależy od T-045.* **PR #11.**

#### Faza E4 briefu — Jakość danych i diagnostyka (część rozsiana po E1–E3)

- **T-048 — Telemetria generowania.** Utrwalić `generation_id, model, prompt_version, pipeline config, tokeny/koszt (gdy dostępne), czas, liczba kandydatów, błędy`; powiązać z `candidateId` i głosami; nie kopiować prywatnych tekstów do ogólnych logów. *Zależy od T-038.* **PR #12.** (Część pól można wprowadzić już w T-037/T-038 jako nullable.)
- **T-049 — Retencja i usuwanie danych.** Mechanizm usuwania/anonimizacji zdarzeń + aktualizacja projekcji; replay nie przywraca usuniętej treści. *Zależy od T-040, T-043; D-AR-5.* **PR #13.**
- **T-050 — Testy regresji i ochrona dostępu Areny.** Testy: autoryzacja obiektowa (dostęp tylko właściciela), idempotencja głosu, replay, podstawowa ścieżka UI (Vitest/RTL). Część tych testów powstaje już w T-042/T-043 — tu domknięcie pokrycia kryteriów §12. *Zależy od T-042, T-046.* **PR #14.**

### 3.5. Graf zależności (skrót)

```
D-AR-1,3 ─▶ T-037 ─▶ T-038 ─▶ T-039
                 └─▶ T-040 ─▶ T-042 ─▶ T-043
            T-041 ─────────────┘        │
D-AR-2 ─▶ T-044 (potrzebuje T-037,T-040)│
            T-042 ─▶ T-045 ─▶ T-047      │
            T-044 + T-042 ─▶ T-046       │
            T-038 ─▶ T-048               │
            T-040,T-043 ─▶ T-049 ◀── D-AR-5
            T-042,T-046 ─▶ T-050
```

Kolejność PR (sugerowana): #1 T-037 → #2 T-038 → #3 T-039 → #4 T-040 → #5 T-041 (równolegle) → #6 T-042 → #7 T-043 → #8 T-044 → #9 T-045 → #10 T-046 → #11 T-047 → #12 T-048 → #13 T-049 → #14 T-050.

### 3.6. Warunki brzegowe produkcyjne (poza Areną, ale blokują „działające MVP")

- **T-007 (Railway)** `todo` i **T-026 (produkcyjny magic-link)** `blocked` — bez nich Arena nie zadziała na produkcji, mimo że kod Areny będzie gotowy. Nazwać to wprost w planie; nie wliczyć do zakresu Areny.
- „Epik 1 SCOPE.md" (statusy T-015, tagi T-016, filtry T-017) jest nadal otwarty — niezależny od Areny, ale warto, by właściciel zdecydował, czy domknąć go przed Areną, czy równolegle.

---

## 4. Podsumowanie rekomendacji (dla właściciela)

1. Zweryfikować brief: **Postgres, nie Mongo; magic-link, nie hasło; brak userId; propozycje AI dziś nieutrwalane.**
2. Kandydat = **nowa tabela `joke_candidate`** (niezmienny snapshot), nie nakładka na `punchline`.
3. Rozpocząć od utrwalania kandydatów (T-037/T-038) i czystego Elo (T-041) — nie wymagają spornych decyzji.
4. Przed T-037 podjąć decyzje D-AR-1 (tożsamość właściciela), D-AR-3 (język), D-AR-2 (zakres trybów), D-AR-4 (cofanie głosu).
5. Zmienić numerację epików briefu na `E-AR`, by nie kolidowała z E0–E3 repo; uporządkować brak T-035.
6. Potraktować telemetrię i replay jako realną (niemałą) pracę, nie „gratis".
7. Pamiętać o warunkach brzegowych produkcji (Railway T-007, magic-link T-026) niezależnych od Areny.