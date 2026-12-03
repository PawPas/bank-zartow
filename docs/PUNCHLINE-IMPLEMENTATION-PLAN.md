# Plan implementacji puent AI — odświeżenie zależności

Data: 2026-12-02  
Branch: `docs/punchline-dependency-refresh`  
Base: `1cdba73`

Dokument tylko do odczytu dla właściciela — nie implementuje niczego, nie tworzy nowych tasków
ani kryteriów akceptacji. Zapisuje stan obecny, identyfikuje gotowy pionowy wycinek i wskazuje
decyzje niezbędne do odblokowania pozostałych tasków E-RX.

---

## 1. Stan obecny — mapa statusów

### Epik E1 (Bank żartów)

| Task | Status | depends_on | Gotowy do startu? |
|------|--------|------------|-------------------|
| T-013 | **done** | T-006 | — |
| T-014 | **done** | T-013 | — |
| T-015 | todo | T-014 ✓ | **tak** |
| T-016 | todo | T-014 ✓ | **tak** |
| T-017 | todo | T-015, T-016 | nie (czeka T-015 i T-016) |
| T-018 | todo | T-014 ✓ | **tak** |
| T-019 | todo | T-018 | nie (czeka T-018) |

### Epik E-RX (Reaktywne puenty)

| Task | Status | depends_on | Uwaga |
|------|--------|------------|-------|
| T-008 | todo | — | PR #13 otwarty — task w toku |
| T-009 | **done** | — | — |
| T-010 | blocked | T-009 ✓ | blocker wygasł (patrz §3) |
| T-011 | blocked | T-010 | nadal zablokowany (patrz §5) |
| T-012 | blocked | T-008, T-009 ✓ | gate właściciela (patrz §7) |

Równolegle z E-RX trwa epik E-ML (T-026 w osobnym worktree) — nie koliduje.

---

## 2. Stan obecny vs proponowany — T-010

### Stan obecny (przed tym PR)

```
depends_on: [T-009]
status: blocked
Blokada: "brak ukończonego taska dostarczającego modelu żartu z E1"
```

### Stan proponowany (korekta metadanych w tym PR)

```
depends_on: [T-009, T-014]
status: todo
Blokada: (pusta — warunek spełniony)
```

### Uzasadnienie

`docs/EPIC-1.md` §12 prescribes explicitly po merge obu planów (`main` now has E-RX tasks
T-008..T-012 and E1 model tasks T-013..T-019):

> „Po osobnym zmergowaniu obu planów do `main` właściciel powinien zaktualizować T-010 tak, aby
> jego zależności obejmowały **T-009** (rdzeń reaktywny) oraz **T-014** (szczegóły/odczyt modelu
> żartu — pakiet `joke`, encja i repozytorium, do których endpoint się odwołuje)."

Oba warunki są teraz spełnione na `main`:
- T-009 `done` ✓
- T-014 `done` (dostarcza pakiet `joke`, encję, repozytorium i `GET /api/jokes/{id}`) ✓

Zakres T-010 (`GET /api/jokes/{id}/alternate-endings/stream`) nie zmienia się. Korekta dotyczy
wyłącznie `depends_on` i statusu — zgodnie z literalną instrukcją z EPIC-1.md §12.

---

## 3. Minimalny gotowy pionowy wycinek

Po korekcie metadanych T-010 jest najmniejszym gotowym wyczynkiem E-RX, który można zacząć:

**T-010 — Endpoint SSE strumieniujący propozycje puent**

Co dostarcza: `GET /api/jokes/{id}/alternate-endings/stream` zwracający `text/event-stream`,
most między `Flux` z T-009 a odpowiedzią MVC, propagacja cancel do rdzenia, zdarzenie błędu
przy timeout/błędzie źródła, `ProblemDetail` dla nieistniejącego żartu.

Potrzebuje do startu: T-009 (done), T-014 (done).

Co NIE jest potrzebne do T-010: realny dostawca AI (działa na mocku z T-009), UI edytora
(to T-011), zapis puent (to T-018/T-019). T-010 niczego nie zapisuje.

---

## 4. Workflow: przycisk → 3 propozycje → strumień → ręczny zapis

Poniżej opisany jest końcowy przepływ (E-RX w pełni zaimplementowany). Odpowiada
zakresowi z `SCOPE.md` §4 (E-RX) i tasków T-010/T-011. Żaden element nie nadpisuje oryginału.

```
[Użytkownik w edytorze E2]
         │
         │  klika "Zaproponuj 3 inne puenty"
         ▼
[T-011 UI] ──SSE GET /api/jokes/{id}/alternate-endings/stream──▶ [T-010 endpoint]
                                                                        │
                                                              [T-009 reaktywny rdzeń]
                                                              (mock lub realny adapter)
                                                                        │
         ◀──── zdarzenie SSE: propozycja 1 ───────────────────────────┘
         ◀──── zdarzenie SSE: propozycja 2
         ◀──── zdarzenie SSE: propozycja 3
         ◀──── zdarzenie SSE: koniec / błąd / timeout
         │
         │  Użytkownik: [Zapisz jako alternatywę] dla wybranej propozycji
         │               └──▶ POST /api/jokes/{id}/punchlines (T-018)
         │
         │  Użytkownik może też: [Anuluj] → EventSource.close() → cancel w rdzeniu
         │
[joke.content i wybrana puenta pozostają nienaruszone przez cały czas]
```

Reguły niezmienne (z SCOPE.md, E-RX i E1):
- Zapis propozycji tylko po jawnej akcji użytkownika — nic automatycznego.
- `joke.content` (oryginalny żart) nie jest nadpisywany nigdy.
- Wybrana puenta (`selected = true`) nie jest zmieniana przez strumień.
- Wyczerpanie limitu, timeout i błąd kończą strumień zdarzeniem błędu — brak cichego zakończenia.
- Rozłączenie klienta anuluje subskrypcję w rdzeniu (T-009).
- Realny adapter (T-012) działa identycznie jak mock z perspektywy T-010/T-011.

---

## 5. Blokery T-011 — co zostało

T-011 (`depends_on: [T-010]`) ma dwa niezależne blokery, z których żaden nie jest rozwiązany
w tym PR:

### Bloker A: brak tasków edytora E2

T-011 wpina się do przycisku „zaproponuj 3 inne puenty" w edytorze E2 (komponent edycji
planszy). Żaden task E2 nie istnieje — właściciel musi zdefiniować E2 i przydzielić identyfikatory
przed zdefiniowaniem T-011's zależności od edytora. Bez gotowego edytora T-011 nie ma miejsca
zaczepienia w UI.

**Wymagana decyzja właściciela:** zdefiniowanie tasków E2 (poza zakresem tego PR).

### Bloker B: T-018 i T-019 muszą być done

Zakres T-011 obejmuje „ręczne zapisanie propozycji jako alternatywnej puenty", co wymaga
`POST /api/jokes/{id}/punchlines` i `POST /api/jokes/{id}/punchlines/{pid}/select`
dostarczonych przez T-018 i T-019. Oba są `todo` i dostępne do startu (T-014 done), ale
muszą mieć `status: done` na `main` zanim T-011 może być w pełni zaimplementowany.

**Propozycja metadanych dla właściciela:** dodanie T-018 i T-019 do `depends_on` T-011
(`depends_on: [T-010, T-018, T-019]`). Uzasadnienie: T-018/T-019 to istniejące taski
dostarczające API wymagane przez zakres T-011. Obecne `depends_on: [T-010]` nie egzekwuje
tej zależności. Zmiana jest propozycją — właściciel zatwierdza przed implementacją T-011.

---

## 6. Dostawca AI (D3) — gate właściciela

Poniższy punkt opisuje stan decyzji. Nie zawiera rekomendacji wyboru dostawcy.

### Stan T-008 (spike)

PR #13 otwarty (`task/T-008-reactive-ai-spike`). Spike zakończył się rekomendacją **no-go
dla ścieżki subskrypcji** (permissibility not confirmed, fail-closed). Oznacza to: nie
kategoryczny zakaz AI, lecz brak potwierdzenia tej konkretnej ścieżki dostępu. Spike PR musi
zostać zreviewowany i zmergowany przez właściciela, zanim T-008 osiągnie `status: done` na
`main`.

### Co no-go na subskrypcję oznacza dla T-012

T-012 (`blocked`) czeka na T-008 (`go`) oraz osobne zatwierdzenie warunków przez właściciela.
No-go na subskrypcję **nie blokuje T-012 na zawsze** — właściciel może wskazać inną ścieżkę
dostępu w ramach D3 (np. API key pod Commercial Terms). Decyzja ta nie jest częścią tego PR.

### Warunki do odblokowania T-012 (z T-012 Blokada)

1. Rekomendacja `go` w `docs/RX-SPIKE.md` (T-008 done na main).
2. Jawne zatwierdzenie przez właściciela: wybór ścieżki dostępu (D3), miesięczny limit kosztu,
   Commercial Terms (jeśli dotyczy), potwierdzenie zachowania semantyki cancel/billing-stop
   po stronie dostawcy.

**Bez obu powyższych T-012 pozostaje `blocked`.** Agent nie wybiera dostawcy, nie szacuje
kosztów, nie składa zamówień.

---

## 7. Kolejność wykonania

### Teraz gotowe (wszystkie depends_on done na main)

Mogą ruszać równolegle, niezależnie od E-RX:

| Task | Dostarcza |
|------|-----------|
| T-015 | statusy żartu (PATCH /api/jokes/{id}/status) |
| T-016 | tagi żartu (POST/DELETE /api/jokes/{id}/tags) |
| T-018 | puenty alternatywne — dodawanie i pierwsza wybrana |

Uwaga: T-015 i T-016 mogą być realizowane równolegle; T-017 czeka na oba.
T-018 może być realizowany równolegle z T-015/T-016.

### E-RX: minimalny wycynek (po tym PR)

```
T-010 (todo po korekcie) → implementacja endpoint SSE
```

T-010 nie blokuje prac E1 — może toczyć się równolegle z T-015/T-016/T-018.

### Następna linia E1

```
T-019 (po T-018 done) → T-017 (po T-015 i T-016 done)
```

### T-011 (długi horyzont)

```
T-010 done + T-018 done + T-019 done + E2 editor tasks defined
```

E2 editor tasks to decyzja właściciela poza tym PR.

### T-012 (gate właściciela)

```
T-008 done (merge PR #13) + jawna zgoda D3 → T-012 todo
```

---

## 8. Decyzje niezbędne od właściciela

| # | Decyzja | Blokuje |
|---|---------|---------|
| D-RX1 | Merge PR #13 (T-008 spike review) | T-012 (gate 1 z 2) |
| D-RX2 | Zatwierdzenie D3: ścieżka dostępu, limit kosztu, Commercial Terms | T-012 (gate 2 z 2) |
| D-RX3 | Definicja tasków E2 (edytor planszy) z przydzielonymi ID | T-011 |
| D-RX4 | Zatwierdzenie propozycji `depends_on: [T-010, T-018, T-019]` dla T-011 | T-011 poprawna kolejka |

Decyzje D-RX3 i D-RX4 nie blokują T-010 ani T-015/T-016/T-018 — te mogą ruszać teraz.

---

## 9. Zmiany plików w tym PR

| Plik | Zmiana |
|------|--------|
| `docs/PUNCHLINE-IMPLEMENTATION-PLAN.md` | nowy (ten dokument) |
| `tasks/T-010-endpoint-sse-propozycji-puent.md` | `depends_on` → `[T-009, T-014]`; `status` → `todo`; Blokada wyczyszczona |

Bez zmian: SCOPE.md, kryteria akceptacji wszystkich tasków, T-011 (bloker aktywny),
T-012 (bloker aktywny), T-008 (w toku PR #13).
