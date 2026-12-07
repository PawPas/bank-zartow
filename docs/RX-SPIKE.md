# RX Spike: Reactive AI Punchline Proposals — Go/No-Go

Wersja 2.0 (2026-12-07) — uzupełnia badanie ścieżki subskrypcji/OAuth z PR#13;
dokumentuje nową ścieżkę zwykłego klucza API Console. Każde ustalenie opatrzone
odwołaniem do oficjalnego źródła i datą sprawdzenia.

---

## 1. Zachowanie ustalenia no-go: ścieżka subskrypcja/OAuth

**Data badania:** 2026-11-02 (PR#13, T-008, branch `task/T-008-reactive-ai-spike`)

Ścieżka subskrypcyjna (OAuth / Claude Code / Agent SDK login) — dopuszczalność
zautomatyzowanego, hostowanego użycia produktowego **NIE potwierdzona
(fail-closed)**. Consumer Terms §3.7 i przegląd Agent SDK kierują takie użycie
na klucz API na warunkach komercyjnych. Trzy warianty subskrypcyjne (własny
klient OAuth, Agent SDK product login, hosting samego binarnego Claude Code)
analizuje PR#13; żaden nie ma potwierdzonej dopuszczalności bez zgody
Anthropic. Niniejszy dokument **nie usuwa** tego ustalenia.

Źródło: PR#13, `docs/RX-SPIKE.md` na branchu `task/T-008-reactive-ai-spike`
(open, 2026-11-02). To ustalenie nie podlega zmianie tą wersją dokumentu.

---

## 2. Ustalenia techniczne: SSE przez WebClient / Flux

**Data sprawdzenia:** 2026-12-07  
**Źródło:** https://platform.claude.com/docs/en/api/messages-streaming

Endpoint `POST https://api.anthropic.com/v1/messages` z parametrem
`"stream": true` zwraca strumień Server-Sent Events. Status: **stable** na
Claude API (potwierdzony w metadanych dokumentacji).

Wymagane nagłówki żądania:

```
x-api-key: <klucz z Console>
anthropic-version: 2023-06-01
content-type: application/json
```

Kolejność zdarzeń SSE (cytowana ze źródła):

1. `message_start` — obiekt Message z pustą treścią
2. `content_block_start` / `content_block_delta` / `content_block_stop` — bloki
   treści; delty tekstu mają typ `text_delta` z polem `text`
3. `message_delta` — zmiany na poziomie wiadomości (stop_reason, usage)
4. `message_stop` — koniec strumienia
5. `ping` — dowolna liczba (keepalive)
6. `event: error` — błąd mid-stream z ciałem JSON, np.:
   `data: {"type":"error","error":{"type":"overloaded_error","message":"..."}}`

Format błędu mid-stream (cytat ze źródła, ≤25 słów):
> "The API might occasionally send errors in the event stream."

**Kompatybilność z WebClient / Flux:** `POST /v1/messages` to zwykły HTTP SSE,
konsumowany przez Spring `WebClient` jako `Flux<ServerSentEvent<String>>`.
Ten sam wzorzec co istniejący endpoint T-010 po stronie serwera. Nie jest
wymagane Java SDK Anthropic.

**Anulowanie:** zamknięcie połączenia WebClient zatrzymuje odbiór i emisję Flux
po stronie klienta. Zatrzymanie obliczeń po stronie dostawcy po rozłączeniu
**nie jest udokumentowane** — stan nieznany, przeniesiony z PR#13.
Skutek: jednoużytkownikowe narzędzie osobiste, wpływ rozliczeniowy pomijalny.
Bramka dla T-012: adapter obsługuje błąd strumienia przy rozłączeniu, brak retry.

**Ustalenie techniczne: POTWIERDZONE** — SSE przez WebClient/Flux wykonalne
dla ścieżki klucza API.

---

## 3. Ustalenia prawne: ścieżka klucza API Console

**Data sprawdzenia:** 2026-12-07  
**Źródła:** PR#13 (Consumer Terms §3.7, 2026-11-02); AUP Anthropic
(https://www.anthropic.com/legal/aup, 2026-12-07)

PR#13 ustalił, że klucz API na warunkach komercyjnych (Commercial Terms) to
ścieżka wskazana przez Consumer Terms §3.7 dla zautomatyzowanego, hostowanego
użycia produktowego. Cytat z PR#13:
> "Terms-compliant alternative (API key under Commercial Terms) exists but is an
> explicit owner decision (D3)."

AUP Anthropic (sprawdzony 2026-12-07) nie zawiera zakazu zautomatyzowanego ani
hostowanego użycia z kluczem API; ogranicza spam i działania złośliwe.

Klucz API Console (nie OAuth, nie login subskrypcyjny) podlega Commercial Terms
regulującym dostęp przez Console. Jednoużytkownikowe narzędzie osobiste
hostowane na Railway — brak potwierdzonego konfliktu z AUP ani Commercial Terms.

**Ustalenie prawne: POTWIERDZONE** — ścieżka klucza API Console jest ścieżką
zgodną z warunkami, jak ustalił PR#13.

---

## 4. Ocena rozliczeniowa: kredyty planu Max + limit $10 w obszarze roboczym

**Data sprawdzenia:** 2026-12-07  
**Źródła:**  
- https://platform.claude.com/docs/en/about-claude/api-credits-for-subscribers  
- https://support.claude.com/en/articles/17154008-monthly-api-credits-for-max-ultra-and-team-plans  
- https://platform.claude.com/docs/en/api/rate-limits

### Kredyty planu Max

Cytaty ze źródła (platform.claude.com/docs, 2026-12-07):
> "Max | $100 USD" (tabela kwot miesięcznych, sprawdzone 2026-12-07)

> "Credits arrive each billing cycle, shortly after your plan payment is processed."

> "Unused credits expire at the end of each billing cycle … with no rollover."

Zakres: Claude API, Playground, Claude Managed Agents, Claude Agent SDK.
Poza zakresem: Claude Code, dodatkowe użycie aplikacji Claude.

Aktywacja: właściciel łączy organizację Console z planem Max pod
`claude.ai > Settings > Billing > API credits`. Warunek: plan aktywny
od co najmniej 7 dni (nowi subskrybenci).

Auto-reload: oparty wyłącznie na zakupionym saldzie (nie kredytach
subskrypcyjnych). Decyzja właściciela D3: auto-reload **WYŁĄCZONY**.

### Limit obszaru roboczego $10/miesiąc

Cytat ze źródła (rate-limits, 2026-12-07):
> "When usage reaches a spend limit you set, requests return HTTP 400 with error
> type `invalid_request_error`."

Limit obszaru roboczego ustawiany pod `platform.claude.com/spending/spend-limits`.
Przy przekroczeniu: HTTP 400 `invalid_request_error`, brak nagłówka `retry-after`,
dostęp przywracany 1. dnia kolejnego miesiąca kalendarzowego lub po podwyższeniu
limitu. Kod błędu różni się od wyczerpania kredytów (odrębny komunikat o niskim
saldzie) — oba zatrzymują żądania, żadne nie wyzwala auto-reloadu.

Miesięczny cap organizacji dla tier Start: $500. Limit obszaru roboczego $10
stanowi właściwy guard niezależnie od poziomu kredytów.

### Szacunek kosztów

**Zalecany model:** `claude-haiku-5-5` (ID przypięty, sprawdzony 2026-12-07)

Cennik (cytowany ze źródła, 2026-12-07):
> "Claude Haiku 5.5 (for prompts up to 100,000 tokens) | $0.10 / MTok | … | $0.50 / MTok"

Szacunek na żądanie (3 puenty, prompt po polsku ~400 tokenów wejściowych,
wyjście ~150 tokenów; nowy tokenizer Haiku 5.5 produkuje ~30% więcej tokenów
niż modele przed 4.7 — uwzględnione w szacunku):

| Składnik        | Ilość  | Stawka         | Koszt       |
|-----------------|--------|----------------|-------------|
| Tokeny wejściowe | ~400   | $0.10/MTok     | ~$0.000040  |
| Tokeny wyjściowe | ~150   | $0.50/MTok     | ~$0.000075  |
| **Łącznie**      |        |                | **~$0.000115** |

Przy limicie $10: ~87 000 żądań. Jednoużytkownikowe narzędzie (~10–50
żądań/tydzień): **szacowany koszt miesięczny $0.001–$0.025**. Limit $10 jest
bardzo konserwatywny — odpowiedni jako guard.

Fallback modelu (jeśli `claude-haiku-5-5` niedostępny w organizacji):
`claude-haiku-4-5-20251001` ($1.00/$5.00 per MTok — 10× droższy, ale ta sama
implementacja SSE). Decyzja właściciela: żaden automatyczny fallback nie jest
dozwolony; błąd kończy strumień.

### Niejednoznaczności rozliczeniowe (odnotowane; nie blokują go)

1. Kredyty subskrypcyjne wygasają z końcem cyklu rozliczeniowego; cap
   organizacji resetuje 1. dnia miesiąca kalendarzowego — rozbieżność możliwa.
   Limit obszaru roboczego $10 jest właściwym guardem niezależnie od cyklu.
2. Wyczerpanie kredytów (brak innego salda): inny kod błędu niż limit obszaru
   roboczego; oba zatrzymują żądania, żadne nie wyzwala auto-reloadu.
3. Zatrzymanie obliczeń dostawcy po rozłączeniu klienta: nieznane — przeniesione
   z PR#13. Wpływ pomijalny dla jednoużytkownikowego narzędzia osobistego.

**Ustalenie rozliczeniowe: POTWIERDZONE dla ścieżki z guardem** — limit obszaru
roboczego $10, auto-reload wyłączony, brak fallbacku.

---

## 5. Limity szybkości

**Data sprawdzenia:** 2026-12-07  
**Źródło:** https://platform.claude.com/docs/en/api/rate-limits

Organizacje powiązane z kwalifikującym się planem (Max) wchodzą co najmniej na
tier Start. Limity dla `claude-haiku-5-5` na tier Start:

| Wymiar   | Limit          |
|----------|----------------|
| RPM      | 4 000          |
| ITPM     | 2 000 000      |
| OTPM     | 400 000        |

Znacznie przekracza potrzeby jednoużytkownikowego narzędzia.

---

## 6. Zalecenie

**Decyzja właściciela D3 (2026-12-07):** Anthropic Messages API, klucz API
Console finansowany kredytami planu Max, limit obszaru roboczego $10/miesiąc,
bez auto-reloadu, bez fallbacku.

**Zalecenie: GO** dla ścieżki klucza API Console, pod warunkiem wykonania
przez właściciela listy kontrolnej aktywacji (sekcja 7).

Żaden automatyczny fallback na inną ścieżkę ani innego dostawcę nie jest
dozwolony — błąd propagowany zgodnie z regułami zakresu E-RX.

---

## 7. Warunki przed startem T-012

T-012 (`depends_on: [T-008, T-009]`) pozostaje zablokowany do czasu:

**Bramka repozytorium:**
- [ ] Ten dokument zaakceptowany przez niezależnego reviewera (Codex lub właściciel)
- [ ] T-008 merged do `main` (ten PR lub PR#13 zaktualizowany do nowej ścieżki)

**Aktywacja przez właściciela (poza repozytorium):**
- [ ] Plan Max aktywny i w dobrej kondycji; minęło 7 dni od aktywacji (jeśli nowa subskrypcja)
- [ ] Organizacja Console powiązana z planem Max: `claude.ai > Settings > Billing > API credits`
- [ ] Limit obszaru roboczego ustawiony na **$10/miesiąc** w Console
  (`platform.claude.com/spending/spend-limits`)
- [ ] Auto-reload potwierdzony jako **WYŁĄCZONY**
- [ ] Klucz API utworzony w Console i dodany jako sekret Railway `ANTHROPIC_API_KEY`
- [ ] Model `claude-haiku-5-5` potwierdzony jako dostępny w powiązanej organizacji

**Notatka implementacyjna dla T-012 (gotowa po spełnieniu bramek):**

Adapter: implementacja portu `AlternateEndingsGenerator` przez `WebClient`,
`POST https://api.anthropic.com/v1/messages`, nagłówki `x-api-key`
i `anthropic-version: 2023-06-01`, ciało `{"model":"claude-haiku-5-5",
"stream":true,"max_tokens":<limit>,"messages":[...]}`.
Parsowanie zdarzeń `content_block_delta` z typem `text_delta`.
Mapowanie `event: error` i błędów HTTP na błędy domenowe — brak retry, brak
fallbacku. Timeout i anulowanie zgodne z regułami T-009.
Testy: zaślepka HTTP (bez realnego dostawcy), brak sekretów w repo.
`.env.example`: dodać `ANTHROPIC_API_KEY=`.
