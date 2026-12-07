# RX Spike: Reactive AI Punchline Proposals — Go/No-Go

Wersja 2.1 (2026-12-07) — uzupełnia badanie ścieżki subskrypcji/OAuth z PR#13;
dokumentuje nową ścieżkę zwykłego klucza API Console. Każde ustalenie opatrzone
odwołaniem do oficjalnego źródła i datą sprawdzenia.

---

## 1. Zachowanie ustalenia no-go: ścieżka subskrypcja/OAuth

**Data badania:** 2026-11-02 (PR#13, T-008, branch `task/T-008-reactive-ai-spike`)

PR#13 analizował trzy warianty ścieżki subskrypcyjnej i ustalił dla każdego:

- **(A) Własny klient OAuth na subskrypcji Pro/Max** — niedozwolony; Consumer
  Terms §3.7 zakazuje automatycznego dostępu bez klucza API lub jawnej zgody.
- **(B) Logowanie produktowe przez Agent SDK** — wymaga uprzedniej zgody Anthropic;
  przegląd Agent SDK kieruje takie użycie do klucza API na warunkach komercyjnych.
- **(C) Hosting niemodyfikowanego binarnego Claude Code z własną subskrypcją
  użytkownika** — warunkowy carve-out, którego stosowanie w nienadzorowanym
  hostowanym narzędziu na Railway jest niepotwierdzone.

Dla żadnego z tych wariantów dopuszczalność nienadzorowanego, hostowanego użycia
produktowego nie jest potwierdzona (fail-closed). Niniejszy dokument **nie
usuwa** tego ustalenia i nie zmienia jego podstawy.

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

Format błędu mid-stream (cytat ze źródła):
> "The API might occasionally send errors in the event stream."

**Kompatybilność z WebClient / Flux:** `POST /v1/messages` to zwykły HTTP SSE,
konsumowany przez Spring `WebClient` jako `Flux<ServerSentEvent<String>>`.
Ten sam wzorzec co istniejący endpoint T-010 po stronie serwera. Nie jest
wymagane Java SDK Anthropic.

**Anulowanie:** zamknięcie połączenia WebClient zatrzymuje odbiór i emisję Flux
po stronie klienta. Zatrzymanie obliczeń i rozliczenia po stronie dostawcy po
rozłączeniu **nie jest udokumentowane i nie zostało potwierdzone** — należy
traktować jako założenie, nie fakt. Bramka dla T-012: adapter obsługuje błąd
strumienia przy rozłączeniu, brak retry.

**Ustalenie techniczne: POTWIERDZONE** — SSE przez WebClient/Flux wykonalne
dla ścieżki klucza API.

---

## 3. Ustalenia prawne: ścieżka klucza API Console

**Data sprawdzenia:** 2026-12-07  
**Źródła:**
- Consumer Terms §3.7: https://www.anthropic.com/legal/consumer-terms
- Commercial Terms A.1: https://www.anthropic.com/legal/commercial-terms

**Consumer Terms §3.7 — bezpośredni cytat:**
> "Except when you are accessing our Services via an Anthropic API Key or where
> we otherwise explicitly permit it, to access the Services through automated or
> non-human means, whether through a bot, script, or otherwise."

Zakaz automatycznego dostępu dotyczy wyłącznie dostępu **bez klucza API**.
Dostęp przez klucz API jest jawnie wyłączony z zakazu — automacja z kluczem
API jest dopuszczalna.

Consumer Terms stanowią ponadto: "Our Commercial Terms of Service govern your
use of any Anthropic API key" — użycie klucza API Console podlega Commercial
Terms, nie Consumer Terms.

**Commercial Terms A.1 (parafrazowane ze źródła, 2026-12-07):**  
Anthropic udziela Klientowi prawa do korzystania z Usług, w tym do zasilania
produktów i usług udostępnianych przez Klienta własnym użytkownikom końcowym.
Jednoużytkownikowe narzędzie osobiste hostowane na Railway mieści się
w tym zakresie.

**Ustalenie prawne: POTWIERDZONE** — klucz API Console objęty Commercial Terms;
automacja przez klucz API jawnie dopuszczalna na podstawie Consumer Terms §3.7.

---

## 4. Ocena rozliczeniowa: kredyty planu Max + limit $10 w obszarze roboczym

**Data sprawdzenia:** 2026-12-07  
**Źródła:**
- https://platform.claude.com/docs/en/about-claude/api-credits-for-subscribers
- https://support.claude.com/en/articles/17154008-monthly-api-credits-for-max-ultra-and-team-plans
- https://platform.claude.com/docs/en/api/rate-limits
- https://platform.claude.com/docs/en/manage-claude/workspaces

### Kredyty planu Max

Cytaty ze źródła (platform.claude.com/docs, 2026-12-07):
> "Max | $100 USD" (tabela kwot miesięcznych)

> "Credits arrive each billing cycle, shortly after your plan payment is processed."

> "Unused credits expire at the end of each billing cycle … with no rollover."

Zakres: Claude API, Playground, Claude Managed Agents, Claude Agent SDK.
Poza zakresem: Claude Code, dodatkowe użycie aplikacji Claude.

Aktywacja: właściciel łączy organizację Console z planem Max pod
`claude.ai > Settings > Billing > API credits`. Warunek: plan aktywny
od co najmniej 7 dni (nowi subskrybenci).

Auto-reload: oparty wyłącznie na zakupionym saldzie (nie kredytach
subskrypcyjnych). Decyzja właściciela D3: auto-reload **WYŁĄCZONY**.

### Limit obszaru roboczego $10/miesiąc i scoping klucza

Cytat ze źródła (rate-limits, 2026-12-07):
> "When usage reaches a spend limit you set, requests return HTTP 400 with error
> type `invalid_request_error`."

Cytat ze źródła (workspaces, 2026-12-07):
> "Developer API keys are scoped to one workspace or to the organization.
> A key scoped to a workspace can only access resources within that workspace."

**Wymaganie dla guardu:** aplikacja musi używać klucza API **przypisanego do
workspace'u objętego limitem $10** (workspace-scoped key, nie org-scoped key).
Klucz przypisany do workspace automatycznie kieruje wszystkie żądania do tego
workspace'u i jego limitu. Klucz org-scoped wymagałby wskazania workspace'u
nagłówkiem `anthropic-workspace-id` w każdym żądaniu — tego nagłówka adapter
T-012 nie będzie implementował, więc org-scoped key nie zapewnia opisanego
guardu.

Limit obszaru roboczego ustawiany pod `platform.claude.com/spending/spend-limits`.
Przy przekroczeniu: HTTP 400 `invalid_request_error`, brak nagłówka `retry-after`,
dostęp przywracany 1. dnia kolejnego miesiąca kalendarzowego lub po podwyższeniu
limitu. Kod błędu różni się od wyczerpania kredytów (odrębny komunikat o niskim
saldzie) — oba zatrzymują żądania, żadne nie wyzwala auto-reloadu.

Miesięczny cap organizacji dla tier Start: $500. Limit $10 na workspace jest
właściwym guardem niezależnie od cyklu kredytowego.

**Uwaga o gwarancji limitu:** HTTP 400 przy przekroczeniu limitu workspace
blokuje nowe żądania, ale nie dokumentuje twardej gwarancji rozliczenia dokładnie
do $10 dla żądań będących w trakcie przetwarzania w momencie osiągnięcia limitu.
Limit $10 należy traktować jako guard blokujący nowe żądania, nie jako twardy
cap całkowitego kosztu.

### Szacunek kosztów

**Zalecany model:** `claude-haiku-5-5`  
**Źródła:** https://platform.claude.com/docs/en/models/haiku-5-5/overview,
https://platform.claude.com/docs/en/about-claude/pricing,
https://platform.claude.com/docs/en/about-claude/models/model-ids-and-versions

Cennik (cytowany ze źródła, 2026-12-07):
> "Claude Haiku 5.5 (for prompts up to 100,000 tokens) | $0.10 / MTok | … | $0.50 / MTok"

ID modelu jest przypięte według aktualnych zasad wersjonowania (dateless pinned
snapshot od generacji 4.6). Retirement: nie wcześniej niż 2027-10-07.

Szacunek na żądanie (3 puenty, prompt po polsku ~400 tokenów wejściowych,
wyjście ~150 tokenów; nowy tokenizer Haiku 5.5 produkuje ~30% więcej tokenów
niż modele przed 4.7 — uwzględnione w szacunku). Szacunek nie uwzględnia
tokenów systemowych instrukcji promptu (kilkadziesiąt tokenów) — koszt rzeczywisty
może być nieco wyższy; $10 limit pozostaje wielokrotnie wystarczający.

| Składnik         | Ilość | Stawka     | Koszt          |
|------------------|-------|------------|----------------|
| Tokeny wejściowe | ~400  | $0.10/MTok | ~$0.000040     |
| Tokeny wyjściowe | ~150  | $0.50/MTok | ~$0.000075     |
| **Łącznie**      |       |            | **~$0.000115** |

Przy limicie $10: ~87 000 żądań. Jednoużytkownikowe narzędzie (~10–50
żądań/tydzień = ~40–200 żądań/miesiąc): **szacowany koszt miesięczny
$0.005–$0.025**. Limit $10 jest konserwatywny — odpowiedni jako guard.

Fallback modelu (jeśli `claude-haiku-5-5` niedostępny w organizacji):
`claude-haiku-4-5-20251001` ($1.00/$5.00 per MTok — 10× droższy, ta sama
implementacja SSE). Decyzja właściciela D3: żaden automatyczny fallback nie jest
dozwolony; błąd kończy strumień.

### Niejednoznaczności rozliczeniowe (odnotowane; nie blokują go)

1. Kredyty subskrypcyjne wygasają z końcem cyklu rozliczeniowego; cap
   organizacji resetuje 1. dnia miesiąca kalendarzowego — rozbieżność możliwa.
   Limit workspace $10 stanowi właściwy guard niezależnie od cyklu.
2. Wyczerpanie kredytów (brak innego salda): inny kod błędu niż limit workspace;
   oba zatrzymują żądania, żadne nie wyzwala auto-reloadu.
3. Zatrzymanie obliczeń i rozliczenia dostawcy po rozłączeniu klienta: **nie
   jest udokumentowane**. Przyjmuje się jako założenie, że wpływ jest pomijalny
   dla jednoużytkownikowego narzędzia — do weryfikacji w T-012.

---

## 5. Limity szybkości

**Data sprawdzenia:** 2026-12-07  
**Źródło:** https://platform.claude.com/docs/en/api/rate-limits

Organizacje powiązane z kwalifikującym się planem (Max) wchodzą co najmniej na
tier Start. Limity dla `claude-haiku-5-5` na tier Start (wartości maksymalne,
nie gwarantowana przepustowość):

| Wymiar | Limit     |
|--------|-----------|
| RPM    | 4 000     |
| ITPM   | 2 000 000 |
| OTPM   | 400 000   |

Znacznie przekracza potrzeby jednoużytkownikowego narzędzia.

---

## 6. Zalecenie

**Decyzja właściciela D3 (2026-12-07):** Anthropic Messages API, klucz API
Console finansowany kredytami planu Max, limit obszaru roboczego $10/miesiąc,
bez auto-reloadu, bez fallbacku. Model: `claude-haiku-5-5`.

**Zalecenie: GO** dla ścieżki klucza API Console, pod warunkiem wykonania
przez właściciela listy aktywacji produkcyjnej (sekcja 7, część 2).

Żaden automatyczny fallback na inną ścieżkę ani innego dostawcę nie jest
dozwolony — błąd propagowany zgodnie z regułami zakresu E-RX.

---

## 7. Warunki przed startem T-012

### Część 1: Gotowość implementacyjna (konieczna przed rozpoczęciem T-012)

T-012 może startować (implementacja adaptera + testy na zaślepce HTTP) po
spełnieniu wszystkich warunków poniżej. Implementacja nie wymaga realnego
dostawcy ani klucza API.

- [ ] Ten PR merged do `main` (T-008 status: done trafia na main)
- [ ] T-009 merged do `main` (już done: PR#14)
- [ ] D3 udzielona przez właściciela (już udzielona: 2026-12-07)

### Część 2: Aktywacja produkcyjna (konieczna przed deployment z realnym dostawcą)

Wymagana przed pierwszym uruchomieniem adaptera z realnym dostawcą; nie blokuje
implementacji na zaślepce:

- [ ] Plan Max aktywny i w dobrej kondycji; minęło 7 dni od aktywacji
  (dotyczy nowych subskrybentów)
- [ ] Organizacja Console powiązana z planem Max:
  `claude.ai > Settings > Billing > API credits`
- [ ] Workspace z limitem $10/miesiąc skonfigurowany w Console
  (`platform.claude.com/spending/spend-limits`)
- [ ] **Klucz API stworzony jako workspace-scoped key w workspace objętym
  limitem $10** — nie org-scoped key (guard działa tylko przez workspace-scoped key)
- [ ] Auto-reload potwierdzony jako **WYŁĄCZONY** w Console
- [ ] Model `claude-haiku-5-5` potwierdzony jako dostępny w powiązanej organizacji
- [ ] Klucz API dodany jako sekret Railway `ANTHROPIC_API_KEY`

### Notatka implementacyjna dla T-012 (gotowa po spełnieniu części 1)

Adapter: implementacja portu `AlternateEndingsGenerator` przez `WebClient`,
`POST https://api.anthropic.com/v1/messages`, nagłówki `x-api-key`
i `anthropic-version: 2023-06-01`, ciało `{"model":"claude-haiku-5-5",
"stream":true,"max_tokens":<limit>,"messages":[...]}`.
Parsowanie zdarzeń `content_block_delta` z typem `text_delta`.
Mapowanie `event: error` i błędów HTTP na błędy domenowe — brak retry, brak
fallbacku. Timeout i anulowanie zgodne z regułami T-009.
Testy: zaślepka HTTP (bez realnego dostawcy), brak sekretów w repo.
`.env.example`: dodać `ANTHROPIC_API_KEY=`.
