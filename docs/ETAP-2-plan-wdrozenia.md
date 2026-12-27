# Etap 2. Warsztat autora: plan wdrożenia

Status: **faza 1 zatwierdzona 2026-12-27** (D-W-1, D-W-2, D-W-3: tak). Fazy 2–4 do zatwierdzenia, otwarte D-W-4 i D-W-5.
Stan odniesienia: `main` @ `89ffee4` (2026-12-26). Ostatni task: T-122, ostatnia migracja: V22.

Plan zastępuje kolejność B1 → B6 z dokumentu etapu 2. Zakres pozostaje ten sam. Zgodnie z `tasks/README.md` draft trzymamy poza `tasks/` (np. w `docs/`), a pliki T-XXX powstają po zatwierdzeniu. Numery tasków i migracji są propozycją: przed utworzeniem plików sprawdź aktualny `main` i otwarte PR.

## 1. Decyzje właściciela

| ID | Pytanie | Rekomendacja | Blokuje |
|---|---|---|---|
| D-W-1 | Czy wybór puenty może zmieniać treść żartu, skoro SCOPE mówi, że alternatywy nigdy nie nadpisują oryginału? | **Zatwierdzone.** Tak, pod warunkiem zapisania poprzedniej wersji. Zaktualizować SCOPE (propozycja w sekcji 5) | T-123 |
| D-W-2 | Czy migracja może zamienić jawny tekst w `generation_job.input_version_hash` na skrót SHA-256? | **Zatwierdzone.** Tak. CONVENTIONS wymaga zgody na nadpisanie danych | T-126 |
| D-W-3 | Czy usunąć dane AI pozostałe po żartach skasowanych wcześniej? | **Zatwierdzone.** Tak, tą samą regułą co przy nowych usunięciach. Operacja jest nieodwracalna, więc najpierw kopia bazy | T-127 |
| D-W-4 | Jak wskazać zwycięzcę spośród 3 i więcej puent? | Każda z każdą, 2–4 puenty, najwyżej 6 par. Wygrana 1 pkt, remis 0,5, „obie słabe” 0. Remis na szczycie oznacza brak rozstrzygnięcia i wybór należy do autora | T-132 |
| D-W-5 | Czy „Skróć” (B3) i punch-up (T-084) mają wspólną logikę? | Tak, jeden prompt i jeden kontrakt wariantu, używane w obu miejscach | T-137 |

## 2. Kolejność

| Faza | Taski | Efekt | Punkt kontrolny |
|---|---|---|---|
| 1. Ochrona danych | T-123 – T-127 | Nic nie ginie przy wyborze puenty, a usunięcie żartu usuwa też jego teksty w danych AI | Przywrócenie zakończenia sprzed wyboru na telefonie |
| 2. Wersje i pochodzenie | T-128 – T-131 | Pełna historia i edytowalne kopie propozycji | Redakcja propozycji z widocznym źródłem |
| 3. Porównanie | T-132 – T-134 | Ślepy wybór puenty i dane do oceny rankera | Porównanie trzech puent i zatwierdzenie zwycięzcy |
| 4. Sesje i sterowanie | T-135 – T-140 | Lista sesji, parametry, warianty | Pełny scenariusz odbioru etapu |

Po każdej fazie można się zatrzymać, a aplikacja pozostaje spójna. Faza 1 nie zależy od reszty. Jeśli trzeba ciąć zakres, najpierw odpadają T-135 i T-139.

T-123 → T-124 → T-125 muszą iść po kolei. T-126 można robić równolegle z nimi, a T-127 po T-123, ale numer migracji ustala się przy rebase.

## 3. Faza 1: taski gotowe do przeniesienia

### T-123: Zapis wersji żartu przed wyborem puenty

```yaml
id: T-123
epic: E1
title: Zapis wersji żartu przed wyborem puenty
status: todo
depends_on: [T-122]
manual_review: true
```

**Cel.** Od T-122 `PunchlineService.selectPunchline` zastępuje zakończenie w `Joke.content`. Zakończenie, którego nie ma na liście alternatyw, przepada. Przed podmianą ma powstać jego trwała kopia.

**Zakres**
- Migracja `V23__create_joke_version.sql`: tabela `joke_version` z polami `id`, `joke_id` (FK do `joke`, `on delete cascade`), `content`, `punchline_start` (nullable), `reason`, `created_at`. Indeks `(joke_id, created_at desc, id desc)`.
- Encja, repozytorium i `JokeVersionService.snapshot(joke, reason)` w pakiecie `joke`. Wiersz zawiera stan żartu sprzed zmiany, bieżący stan pozostaje w `joke`.
- Wywołanie w `selectPunchline` po sprawdzeniu wersji, a przed zmianą treści, w tej samej transakcji, z powodem `BEFORE_SELECT`.
- Bez kopii, gdy nowa treść i granica podziału są identyczne z obecnymi.
- Frontend: przed „Ustaw jako wybraną” i „Ustaw jako główną puentę” zapisać oczekujący szkic (`flushPendingSave`) i użyć wersji po zapisie. Błąd lub konflikt zapisu blokuje wybór.

**Poza zakresem.** Odczyt i przywracanie (T-124), UI (T-125), wersje z autosave (T-128).

**Kryteria akceptacji**
- [ ] wybór puenty B w żarcie z zakończeniem A zapisuje dokładnie jedną wersję z pełną treścią A i jej `punchline_start`
- [ ] promowanie propozycji AI (dodanie i wybór) również zapisuje jedną wersję
- [ ] ponowny wybór tej samej puenty nie tworzy wersji, jeśli treść się nie zmienia
- [ ] konflikt `409` nie zostawia ani wersji, ani zmiany treści
- [ ] niezapisany szkic jest zapisywany przed wyborem i nie przepada
- [ ] usunięcie żartu usuwa jego wersje
- [ ] migracja przechodzi na bazie z istniejącymi żartami i nie zmienia ich treści

**Testy.** IT: żart z podziałem i bez, emoji i polskie znaki, konflikt, wycofanie transakcji, kaskada, migracja z V22. Vitest: wybór przy niezapisanym szkicu oraz przy błędzie zapisu.

### T-124: API historii i przywracania wersji

```yaml
id: T-124
epic: E1
title: API historii i przywracania wersji żartu
status: todo
depends_on: [T-123]
manual_review: true
```

**Cel.** Udostępnić zapisane wersje i umożliwić bezpieczny powrót do każdej z nich.

**Zakres**
- `GET /api/jokes/{id}/versions`: lista od najnowszej, z paginacją: id, data, powód, treść, `punchlineStart`.
- `POST /api/jokes/{id}/versions/{versionId}/restore` z polem `version` (blokada optymistyczna). Zwraca `JokeDetail`.
- Przywrócenie w jednej transakcji: zapisuje obecny stan z powodem `BEFORE_RESTORE`, wstawia treść i granicę ze wskazanej wersji, podbija wersję żartu.
- Uzgodnienie wyboru: wybrana zostaje puenta o treści równej przywróconemu zakończeniu. Jeśli takiej nie ma, żadna nie jest wybrana. Najpierw flush odznaczenia, potem zaznaczenie (unikalny indeks).

**Poza zakresem.** Porównywanie wersji (diff), przywracanie tagów, statusu i listy alternatyw.

**Kryteria akceptacji**
- [ ] po przywróceniu treść i granica podziału są identyczne ze wskazaną wersją
- [ ] stan sprzed przywrócenia jest w historii i też można go przywrócić
- [ ] nieaktualna `version` daje `409` bez zmian w bazie
- [ ] wersja innego żartu daje `404`
- [ ] po przywróceniu wybrana puenta zgadza się z zakończeniem albo żadna nie jest wybrana
- [ ] przywrócenie treści identycznej z obecną niczego nie zapisuje

**Testy.** IT dla każdego kryterium oraz sekwencja A → B → przywróć A → przywróć B.

### T-125: Historia wersji w widoku żartu

```yaml
id: T-125
epic: E1
title: Historia wersji w widoku żartu
status: todo
depends_on: [T-124]
manual_review: true
```

**Cel.** Autor cofa zmianę puenty na telefonie bez szukania starego tekstu.

**Zakres**
- Po wyborze puenty komunikat „Zmieniono puentę” z akcją „Cofnij”, która przywraca wersję zapisaną przed wyborem.
- Zwinięta sekcja „Historia wersji”, ładowana po otwarciu: data, powód po polsku, treść, przycisk „Przywróć”.
- Osobny komponent `JokeVersionHistory`, nie kolejny blok w `JokeDetails.tsx` (plik ma 1753 linie).
- Przed przywróceniem zapis szkicu, po nim odświeżenie edytora i wersji.

**Kryteria akceptacji**
- [ ] „Cofnij” przywraca poprzednie zakończenie jednym dotknięciem
- [ ] historia pokazuje stany: ładowanie, pusta, błąd z ponowieniem
- [ ] konflikt `409` pokazuje istniejący komunikat i nie gubi szkicu
- [ ] brak poziomego przewijania na 360 px

**Testy.** Vitest i RTL dla stanów i akcji. Playwright na 360 px: wybór puenty, cofnięcie, przywrócenie z listy.

### T-126: Skrót zamiast jawnego tekstu w zleceniu generacji

```yaml
id: T-126
epic: E-AR
title: Skrót zamiast jawnego tekstu w zleceniu generacji
status: todo
depends_on: [T-052, T-068]
manual_review: true
```

**Cel.** `generation_job.input_version_hash` przechowuje znormalizowany wstęp i puentę jako jawny tekst, bez terminu usunięcia. To ta sama klasa wycieku, którą T-052 naprawił w `joke_candidate`.

**Zakres**
- Przy tworzeniu zlecenia zapisywać SHA-256 (hex, UTF-8) dotychczasowej wartości.
- Migracja przelicza istniejące wiersze tym samym wzorem. Zgoda: D-W-2.
- `joke_candidate.content_hash` bez zmian: służy do deduplikacji i czyści go retencja.

**Kryteria akceptacji**
- [ ] żaden wiersz `generation_job` nie zawiera tekstu żartu, także po migracji starych danych
- [ ] dwa równoległe starty dla tej samej treści nadal dają jedno zlecenie
- [ ] skrót z Javy i z migracji jest identyczny dla tekstu z polskimi znakami i emoji

**Testy.** Test jednostkowy skrótu, IT migracji, istniejące `GenerationJobIT` i `AlternateEndingVersionCheckIT`.

### T-127: Pełne usuwanie danych żartu

```yaml
id: T-127
epic: E-AR
title: Usunięcie żartu obejmuje sesje AI i kandydatów Areny
status: todo
depends_on: [T-049, T-052, T-121, T-123]
manual_review: true
```

**Cel.** Usunięcie żartu zostawia teksty w `generation_candidate` i `joke_candidate`. Kandydaci `PROMOTED` nie podlegają retencji, więc zostają na stałe.

**Zakres**
- `JokeService.delete` publikuje `JokeDeletedEvent`. Moduły `arena` i `post` obsługują go synchronicznie w tej samej transakcji. Dzięki temu `joke` nie zależy od `post`.
- `post`: usunięcie `generation_candidate` i `generation_job` tego żartu. Telemetria bez treści zostaje.
- `arena`: kandydaci z `source_joke_id` tego żartu, również `PROMOTED`. Bez historii porównań są usuwani, z historią anonimizowani istniejącą metodą `anonymize`, razem z redakcją `setup_group_id` w porównaniach.
- Blokowanie kandydatów w kolejności ID, jak w retencji i głosowaniu.
- Generacja w toku: po usunięciu żartu wynik nie może ponownie zapisać tekstu.
- Jednorazowe sprzątanie danych po dawno usuniętych żartach. Zgoda: D-W-3.

**Ograniczenie do opisania w PR.** Kandydaci są deduplikowani między żartami. Usunięcie żartu źródłowego może usunąć z Areny kandydata, którego treść ma też duplikat żartu. Treść duplikatu w Banku pozostaje nienaruszona.

**Kryteria akceptacji**
- [ ] po usunięciu żartu jego unikalnego tekstu nie ma w `joke`, `punchline`, `joke_version`, `generation_candidate`, `generation_job`, `joke_candidate` ani `joke_comparison`
- [ ] rating i replay Areny dają taki sam wynik jak przed usunięciem
- [ ] błąd sprzątania wycofuje całe usunięcie
- [ ] generacja zakończona po usunięciu nie zostawia tekstu
- [ ] usunięcie nie narusza innych żartów w Banku

**Testy.** IT z unikalnym znacznikiem w treści i przeszukaniem wymienionych tabel, IT replayu, wycofania, generacji w toku i równoległego głosu.

## 4. Fazy 2–4: zakres tasków

Pełne pliki rozpisać na początku fazy, po odbiorze poprzedniej.

### Faza 2: wersje i pochodzenie

| Task | Po | Zakres i warunek ukończenia |
|---|---|---|
| T-128 Wersje z edycji i generacji | T-124 | Autosave w ramach jednej sesji edycji tworzy jedną wersję: stan sprzed pierwszej zmiany. Nowa sesja po 10 min bez zapisu. Start generacji zapisuje wersję wejściową, a `generation_job` dostaje jej ID (nullable dla starych). Przycisk „Zapisz wersję”. Dziesięć autosave’ów pod rząd daje jedną wersję. |
| T-129 Podział `JokeDetails.tsx` | T-125 | Wydzielić propozycje AI, alternatywy i sterowanie generacją. Bez zmian zachowania, istniejące testy przechodzą bez zmiany asercji. |
| T-130 Pochodzenie puenty (dane i API) | T-123 | `punchline` dostaje `origin` (`UNKNOWN`, `USER`, `AI`, `AI_EDITED`) i `source_candidate_id` bez FK. Stare wiersze mają `UNKNOWN`. Zapis propozycji przekazuje jej ID, a serwer sam porównuje treść i ustala pochodzenie. Etykieta przetrwa wygaśnięcie źródła. |
| T-131 Redakcja kopii (UI) | T-129, T-130 | „Edytuj i zapisz” przy propozycji. Oryginał pozostaje bez zmian, lista pokazuje etykietę pochodzenia. |

### Faza 3: porównanie

| Task | Po | Zakres i warunek ukończenia |
|---|---|---|
| T-132 Sesja porównania (dane i API) | T-128, T-130 | Osobne tabele sesji, uczestników i głosów. Zapisujemy ID, bez treści. Używamy wyników głosu z Areny (`ComparisonResult`), ale nie `VoteTransactor`, bo zmienia Elo. Wszystkie puenty dostają bieżący wstęp żartu, więc zmiana przecinka nie blokuje porównania. Reguła zwycięzcy z D-W-4. |
| T-133 Porównanie z edytora (UI) | T-129, T-132 | Zaznaczenie 2–4 puent, losowe strony, ukryte pochodzenie i oceny AI do końca sesji. Remis i „obie słabe”. Dopiero „Ustaw jako główną” zmienia żart, przez zapis wersji z T-123. Przerwaną sesję można wznowić. |
| T-134 Migawka rankera i raport zgodności | T-132 | Przed pierwszym głosem zapis pozycji rankera, ID wariantów oraz wersji modelu i promptu. Końcowy wybór autora osobno. Raport: jak często zwycięzca rankera był wyborem autora. Sesje nierozstrzygnięte i z niepełnym rankingiem liczone osobno. |

Obowiązkowe testy fazy:
- [ ] sesja nie zmienia `user_joke_rating` ani wyniku replayu
- [ ] włączenie propozycji do porównania nie wydłuża życia jej tekstu ponad 7 dni od powstania
- [ ] po wygaśnięciu treści sesja pokazuje wynik bez tekstu, a niedokończona nie pozwala głosować
- [ ] wynik cykliczny (A > B, B > C, C > A) kończy się brakiem rozstrzygnięcia

### Faza 4: sesje i sterowanie

| Task | Po | Zakres i warunek ukończenia |
|---|---|---|
| T-135 Lista sesji AI | T-128, T-129, T-130 | API i UI: data, stan, liczba propozycji i zapisanych puent. Liczbę propozycji utrwalić w metadanych, bo wiersze znikają po 7 dniach. Otwarcie sesji nie wywołuje modelu (test na atrapie). Po wygaśnięciu komunikat zamiast pustej listy. |
| T-136 Parametry generowania (API) | T-128 | Opcjonalne: mechanizm, długość, wskazówka z limitem znaków. Brak parametrów daje dzisiejsze zachowanie. Mechanizm i długość zapisywane trwale, tekst wskazówki najwyżej 7 dni. Wskazówka nie trafia do logów. Klucz jednego aktywnego zlecenia uwzględnia parametry. |
| T-137 Warianty (API) | T-130, T-136 | „Więcej takich”, „Skróć”, „Zmień mechanizm”. Zapis ID przykładu i rodzaju wariantu, nigdy jego tekstu. Wygasły przykład daje czytelny błąd przed wywołaniem modelu. Limit kosztów z T-057 i anulowanie obowiązują. |
| T-138 Parametry i warianty (UI) | T-129, T-136, T-137 | Panel „Opcje” domyślnie zwinięty. Start bez zmian nadal jednym kliknięciem. |
| T-139 Przyczyna odrzucenia | T-129 | Lista stałych kodów przy odrzuceniu propozycji, wybór opcjonalny. Ocena i odrzucenie bez przyczyny pozostają poprawne. |
| T-140 Odbiór etapu | wszystkie | Playwright na 360 px: generacja, redakcja, porównanie trzech, zatwierdzenie, cofnięcie. IT z zegarem przesuniętym o 8 dni: zapisana puenta jest dostępna, a wygasłej nie ma w żadnej tabeli. |

## 5. Zmiana w SCOPE (D-W-1)

Propozycja zdania w Epiku 1 zamiast „Treść żartu to kompletny oryginał. Puenty alternatywne są opcjonalne i nigdy nie nadpisują oryginału.”:

> Treść żartu to jego bieżąca wersja. Świadomy wybór puenty zastępuje zakończenie w treści, a poprzednia wersja jest wcześniej zapisywana w historii i można ją przywrócić. Propozycje AI nigdy nie zmieniają treści bez decyzji użytkownika.

W tym samym epiku poprawić kryterium „`joke.content` nie jest modyfikowany”, a w E-RX zapisy o nienaruszalności oryginalnej i wybranej puenty.

## 6. Zasady wdrożenia

- Jeden task to jeden branch i jeden PR. Zielony `make test` przed merge.
- Migracje tylko dodają tabele i kolumny. Wyjątki to T-126 i sprzątanie w T-127, oba po zgodzie właściciela i kopii bazy.
- Nowe pola API są opcjonalne, żeby otwarta karta ze starszym frontendem działała podczas wdrożenia.
- W razie regresji wycofujemy kod, a nowe tabele i dane zostają.
- Atrapy AI we wszystkich testach. Czas z wstrzykniętego `Clock`: kod dotykany w taskach, który używa `Instant.now()`, przechodzi na `Clock`.
