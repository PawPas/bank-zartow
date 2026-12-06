# Plan implementacji puent AI — aktualizacja 2026-12-05

Data: 2026-12-05  
Branch: `docs/punchline-joke-details-scope`  
Base: `1059399` (T-026: D-ML5 passwordless, E-ML zamknięty)

Aktualizacja planu z 2026-12-02 (`docs/punchline-dependency-refresh`, #24). Zmiany w tym PR:
- stan po D-ML5 (T-026 merged, E-ML zamknięty, hasło usunięte)
- decyzja właściciela 2026-12-05: przycisk „Zaproponuj 3 puenty" w szczegółach żartu (JokeDetails), nie w edytorze E2
- T-011 odblokowany — zakres przeniesiony do JokeDetails, `depends_on: [T-010, T-018]`
- propozycja minimalnej korekty SCOPE.md §E-RX (patrz §10)

Dokument do odczytu dla właściciela — nie implementuje niczego, nie tworzy nowych tasków
ani kryteriów akceptacji.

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
| T-010 | todo | T-009 ✓, T-014 ✓ | PR #25 otwarty — task w toku |
| T-011 | **todo** (poprzednio blocked) | T-010, T-018 | bloker E2 usunięty — patrz §5 |
| T-012 | blocked | T-008, T-009 ✓ | gate właściciela — patrz §6 |

### Epik E-ML (Magic link) — zamknięty

Wszystkie taski T-020..T-026 mają `status: done` na `main`. D-ML5 (T-026) usunął
logowanie hasłem — aplikacja działa wyłącznie przez magic link.

---

## 2. Stan T-010 (korekta z PR #24, bez zmian w tym PR)

```
depends_on: [T-009, T-014]
status: todo
Blokada: (pusta)
```

PR #25 otwarty (`task/T-010-...`). T-010 nie blokuje prac E1 — T-015, T-016, T-018
mogą toczyć się równolegle.

---

## 3. Minimalny gotowy pionowy wycinek E-RX

Bez zmian: T-010 pozostaje pierwszym gotowym wycinkiem E-RX (T-009 done, T-014 done).
Realizuje `GET /api/jokes/{id}/alternate-endings/stream` — SSE, mock, cancel, ProblemDetail.
Nie zależy od realnego dostawcy, UI ani zapisu puent.

---

## 4. Workflow: przycisk → 3 propozycje → strumień → ręczny zapis

Decyzja właściciela 2026-12-05: przycisk i UI strumienia w SZCZEGÓŁACH ŻARTU (JokeDetails), nie w edytorze E2.

```
[Użytkownik w widoku szczegółów żartu (JokeDetails, E1)]
         │
         │  klika "Zaproponuj 3 puenty"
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

## 5. Zmiany w T-011 — bloker usunięty

### Stan poprzedni (przed tym PR)

```
status: blocked
depends_on: [T-010]
Blokada: brak tasków edytora E2 (komponent edycji planszy)
```

### Stan obecny (po tym PR)

```
status: todo
depends_on: [T-010, T-018]
Blokada: (pusta)
```

### Uzasadnienie

Właściciel zatwierdził 2026-12-05: przycisk i UI strumienia trafiają do widoku szczegółów żartu
(JokeDetails, komponent E1, dostarczony przez T-014). JokeDetails istnieje i ma `status: done`,
więc bloker „brak edytora E2" wygasł.

T-018 dodane do `depends_on` ponieważ T-011 zapisuje propozycje przez
`POST /api/jokes/{id}/punchlines` (dostarczony przez T-018) i integruje się z listą alternatyw
w JokeDetails, którą T-018 buduje.

T-019 (delete/reselect) **nie** jest wymagane przez T-011 — zakres T-011 obejmuje wyłącznie
dodawanie propozycji przez „Zapisz jako alternatywę", nie usuwanie ani podmianę wybranej.

---

## 6. Dostawca AI (D3) — gate właściciela (bez zmian)

T-012 pozostaje `blocked`. Warunki do odblokowania:
1. T-008 `done` na `main` (merge PR #13 — spike z rekomendacją go/no-go).
2. Jawna zgoda właściciela: wybór ścieżki dostępu (D3), limit kosztu, Commercial Terms (jeśli dotyczy).

No-go dla ścieżki subskrypcji (z T-008) nie wyklucza T-012 — ścieżka API key pod Commercial Terms
pozostaje otwarta. Agent nie wybiera dostawcy, nie szacuje kosztów, nie składa zamówień.

---

## 7. Kolejność wykonania

### Teraz gotowe (wszystkie depends_on done na main)

Mogą ruszać równolegle:

| Task | Dostarcza |
|------|-----------|
| T-015 | statusy żartu (PATCH /api/jokes/{id}/status) |
| T-016 | tagi żartu (POST/DELETE /api/jokes/{id}/tags) |
| T-018 | puenty alternatywne — dodawanie i pierwsza wybrana |

T-010 (w toku, PR #25) — toczy się równolegle z T-015/T-016/T-018.

### Następna linia E1

```
T-019 (po T-018 done) → T-017 (po T-015 i T-016 done)
```

### T-011 (czeka na T-010 + T-018 done)

```
T-010 done (merge PR #25) + T-018 done → T-011 todo (bez dodatkowych blokad)
```

### T-012 (gate właściciela)

```
T-008 done (merge PR #13) + jawna zgoda D3 → T-012 todo
```

---

## 8. Decyzje niezbędne od właściciela

| # | Decyzja | Stan |
|---|---------|------|
| D-RX1 | Merge PR #13 (T-008 spike review) | otwarty |
| D-RX2 | Zatwierdzenie D3: ścieżka dostępu, limit kosztu, Commercial Terms | oczekuje |
| D-RX3 | ~~Definicja tasków E2 (edytor planszy)~~ | **zamknięta** — decyzja JokeDetails 2026-12-05 |
| D-RX4 | ~~Zatwierdzenie depends_on T-011~~ | **zamknięta** — set [T-010, T-018] w tym PR |
| D-RX5 | Zatwierdzenie propozycji korekty SCOPE.md §E-RX (patrz §10) | **zamknięta** — właściciel zatwierdził 2026-12-06; zapis mechaniczny wykonany przez koordynatora (diff lokalny na branchu T-011) |

---

## 9. Zmiany plików w tym PR

| Plik | Zmiana |
|------|--------|
| `docs/PUNCHLINE-IMPLEMENTATION-PLAN.md` | aktualizacja (ten dokument) |
| `tasks/T-011-edytor-strumien-propozycji-puent.md` | `status` → `todo`; `depends_on` → `[T-010, T-018]`; zakres: JokeDetails zamiast edytora E2; Blokada wyczyszczona |

Bez zmian w tym PR: SCOPE.md (reguła §8 — propozycja korekty w §10 poniżej), T-010 (w toku PR #25),
T-012 (bloker aktywny), T-018 (zakres bez zmian), T-019 (zakres bez zmian).

---

## 10. Propozycja korekty SCOPE.md §E-RX

Reguła §8 SCOPE.md: „Ten plik i kryteria akceptacji zmienia wyłącznie właściciel."  
Poniżej minimalny zakres zmiany wynikającej z decyzji właściciela z 2026-12-05.
Właściciel zatwierdza i wprowadza ją w osobnym PR lub bezpośrednio.

### Zakres E-RX (linia 108 SCOPE.md)

Obecny tekst:
> endpoint SSE strumieniujący kolejne propozycje; UI edytora pokazuje je stopniowo i pozwala ręcznie zapisać wybrane jako alternatywne puenty

Proponowany tekst:
> endpoint SSE strumieniujący kolejne propozycje; UI widoku szczegółów żartu (JokeDetails) pokazuje je stopniowo i pozwala ręcznie zapisać wybrane jako alternatywne puenty

### Kryteria akceptacji E-RX (linia 119 SCOPE.md)

Obecny tekst:
> propozycje docierają do edytora stopniowo przez SSE, a nie dopiero po zakończeniu generowania

Proponowany tekst:
> propozycje docierają do widoku szczegółów żartu (JokeDetails) stopniowo przez SSE, a nie dopiero po zakończeniu generowania

Uzasadnienie: decyzja właściciela 2026-12-05 — przycisk i UI strumienia w JokeDetails, nie w edytorze E2.
