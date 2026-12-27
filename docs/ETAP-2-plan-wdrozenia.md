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

Pełne definicje (cel, zakres, kryteria akceptacji, testy) żyją WYŁĄCZNIE w plikach `tasks/`.
Ta sekcja to tylko spis treści — nie duplikujemy tu treści tasków, żeby nie powstawały dwa
rozjeżdżające się źródła. Przy zmianie kryteriów akceptacji edytuj plik taska, nie ten dokument.

| Task | Epik | Cel (jedno zdanie) | Zależy od |
|---|---|---|---|
| [T-123](../tasks/T-123-zapis-wersji-przed-wyborem-puenty.md) — Zapis wersji żartu przed wyborem puenty | E1 | Od T-122 wybór puenty nadpisuje `Joke.content`; przed podmianą zapisać trwałą kopię poprzedniego stanu. | T-122 |
| [T-124](../tasks/T-124-api-historii-i-przywracania-wersji.md) — API historii i przywracania wersji żartu | E1 | Udostępnić zapisane wersje (T-123) i umożliwić bezpieczny powrót do każdej z nich. | T-123 |
| [T-125](../tasks/T-125-historia-wersji-ui.md) — Historia wersji w widoku żartu | E1 | Autor cofa zmianę puenty na telefonie bez szukania starego tekstu, przez UI nad API z T-124. | T-124 |
| [T-126](../tasks/T-126-skrot-tekstu-w-zleceniu-generacji.md) — Skrót zamiast jawnego tekstu w zleceniu generacji | E-AR | `generation_job.input_version_hash` przechowuje jawny tekst żartu bez terminu usunięcia — ta sama klasa wycieku co T-052 naprawił gdzie indziej. | T-052, T-068 |
| [T-127](../tasks/T-127-pelne-usuwanie-danych-zartu.md) — Usunięcie żartu obejmuje sesje AI i kandydatów Areny | E-AR | Usunięcie żartu dziś zostawia jego tekst w `generation_candidate`/`joke_candidate` — ma usuwać/anonimizować wszędzie. | T-049, T-052, T-121, T-123 |

**Kolejność wymuszona zależnościami:** T-123 → T-124 → T-125 (ta sama gałąź, każdy kolejny
buduje na API poprzedniego). T-126 i T-127 są niezależne od tej trójki i między sobą (poza
T-127 zależnym też od T-123, bo jego kryterium akceptacji sprawdza również tabelę
`joke_version`).

**Ostrzeżenie o nieodwracalnych migracjach (T-126, T-127):** obie migracje NADPISUJĄ lub
USUWAJĄ istniejące dane i uruchamiają się automatycznie na deployu (Flyway). Kopia bazy
**przed merge** odpowiedniego PR — zgodnie z D-W-2/D-W-3 w plikach tasków.

**Luka do czasu ukończenia T-123–T-125:** `PunchlineService.selectPunchline` (T-122, już na
produkcji) nadpisuje `Joke.content` bez zapisu poprzedniej wersji. SCOPE 0.9 (D-W-1) opisuje
stan DOCELOWY — do czasu wdrożenia T-123 każdy wybór/zmiana puenty nieodwracalnie kasuje
poprzednie zakończenie. Priorytetyzować T-123 jako pierwszy task fazy 1.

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
