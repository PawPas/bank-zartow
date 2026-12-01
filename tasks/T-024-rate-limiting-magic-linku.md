---
id: T-024
epic: E-ML
title: Rate limiting magic linku bez trwałego lockoutu właściciela
status: done
depends_on: [T-021, T-022]
manual_review: true
---

## Cel
Ograniczyć spam mailowy i zgadywanie tokenów tak, żeby atakujący nie mógł zalać
skrzynki właściciela, unieważnić mu wydanych tokenów ani zablokować logowania
hasłem. Limit potwierdzeń per IP jest świadomym tradeoffem dostępności przy
wspólnym IP (opisanym w zakresie) — task nie obiecuje nieblokowalności każdej
ścieżki logowania.

## Zakres
- liczniki w pamięci procesu (jedna instancja produkcyjna), okna czasowe
  z konfiguracji, defaulty w kodzie (propozycje do decyzji D-ML4: żądania 5/15 min
  per IP i 3/15 min per adres; potwierdzenia 10/15 min per IP — wszystkie liczby
  odwracalne jedną zmianą konfiguracji)
- czas okien wyłącznie z wstrzykiwanego `Clock` (bean z T-020) — testy przesuwają
  zegar, bez sleepów
- limit per IP (żądania i potwierdzenia): jawny `429` z `ProblemDetail`
- limit per adres (po normalizacji, dla KAŻDEGO podanego adresu): cichy — odpowiedź
  pozostaje `202`, mail nie wychodzi (żaden sygnał nie zdradza, który adres jest
  dozwolony)
- przekroczenie limitów nie unieważnia wydanych tokenów, nie zmniejsza puli
  aktywnych tokenów i nie wpływa na logowanie hasłem
- limity wygasają z upływem okna (brak trwałej blokady)
- zgłoszenie zdolności `limiter` do bramki `MagicLinkGate` z T-020 — od tego taska
  bramka może uzyskać w produkcji komplet zdolności (drugą, `wysylka`, zgłosi
  dopiero realny adapter z T-025)
- jawny tradeoff wspólnego IP (do udokumentowania w tasku, spójnie
  z `docs/EPIC-MAGIC-LINK.md` §9): po wyczerpaniu limitu confirm per IP także
  właściciel dzielący IP z napastnikiem dostaje 429 do końca okna, a ponawiany
  atak może ten stan podtrzymywać przez kolejne okna; token pozostaje wtedy
  niezużyty i ważny (w granicach TTL), a logowanie hasłem działa niezależnie

## Poza zakresem
- trwałe magazyny liczników, blokady kont, captcha
- zmiana polityki puli tokenów (T-020, decyzja D-ML6)

## Kryteria akceptacji
- [x] po przekroczeniu limitu per IP kolejne żądania dostają 429
- [x] po przekroczeniu limitu per adres odpowiedź to nadal 202, ale mail nie jest
      wysyłany i token nie jest wydawany
- [x] zachowanie limitu per adres jest identyczne dla adresu dozwolonego i obcego
- [x] wyczerpanie limitów żądań (per IP i per adres) nie unieważnia wcześniej
      wydanego tokenu — potwierdzenie tym tokenem przechodzi
- [x] po wyczerpaniu limitu confirm per IP kolejne potwierdzenia dostają 429,
      a token pozostaje niezużyty i ważny; po upływie okna potwierdzenie tym samym
      tokenem przechodzi (w granicach TTL)
- [x] logowanie hasłem działa niezależnie od wyczerpania limitów magic linku
- [x] po upływie okna (przesunięcie `Clock`) żądania znów przechodzą
- [x] z zgłoszoną zdolnością `limiter` i jawną testową zdolnością `wysylka` bramka
      `MagicLinkGate` się otwiera; bez `limiter` pozostaje zamknięta

## Testy
- IT (Testcontainers): wszystkie kryteria, z osobnymi scenariuszami dla limitu
  żądań (issuance) i limitu potwierdzeń (confirm), w tym asercja „token niezużyty
  przy 429"; okna sterowane wstrzykiwanym `Clock`, bez sleepów
- test jednostkowy: logika licznika i okna

## Blokada

### Poprzednia (zniesiona 2026-11-28)
Właściciel zaakceptował `docs/MAGIC-LINK-SCOPE-PROPOSAL.md` (decyzja D-ML1).

### Aktualna (od 2026-12-01) — P1: kontrakt proxy dla rzeczywistego IP klienta

**Kontekst.** Obie ścieżki per-IP (`MagicLinkRequestController`, `MagicLinkConfirmController`)
używają `HttpServletRequest.getRemoteAddr()`. W wdrożeniu Railway za load balancerem zwraca
to adres LB, nie klienta — limit per-IP degeneruje do globalnego. Zostało to udokumentowane
w Javadoc `MagicLinkRateLimiter`, ale jest to ograniczenie, nie rozwiązanie KA „limit per IP".

**Co zbadano (2026-12-01).**
- Zweryfikowane: oficjalna strona `docs.railway.com/networking/public-networking/specs-and-limits`
  wymienia nagłówek `X-Real-IP` jako „for identifying client's remote IP".
- Oświadczenie pracownika Railway na station.railway.com: Railway nadpisuje (nie dołącza do)
  `X-Forwarded-For` i `X-Real-IP` na każdym żądaniu; `X-Real-IP` jest „single source of truth
  for the connecting IP" przez publiczny edge.
- Niezweryfikowane: brak formalnego SLA ani umownej gwarancji stabilności tej semantyki;
  dokumentacja zaznacza „networking details can change". Żądania przez private networking
  (`.railway.internal`) omijają edge — nie dotyczy bank-zartow (publiczna usługa).
- Sprzeczne informacje w community: jeden raport sugeruje append (nie replace) XFF — nierozstrzygnięte.

**Czego brakuje / decyzja właściciela.**
Aby zaimplementować rzeczywisty limit per-IP (a nie globalny), potrzebny jest jeden z:
1. **Potwierdzenie od właściciela**, że oświadczenie pracownika Railway wystarczy za kontrakt
   i że `X-Real-IP` można ufać jako źródłu IP klienta dla celów rate limitowania — wówczas
   agent implementuje odczyt `X-Real-IP` przez Spring `ForwardedHeaderFilter` lub ręczny
   odczyt nagłówka wyłącznie od zaufanego peer.
2. **Formalny kontrakt od Railway** (pismo/SLA) gwarantujący, że publiczny edge zawsze
   nadpisuje `X-Real-IP` prawdziwym IP klienta i że klienci nie mogą go sfałszować.
3. **Akceptacja ograniczenia**: właściciel świadomie akceptuje, że limit per-IP na Railway
   jest limitem globalnym (jeden pool dla wszystkich klientów), dokumentacja pozostaje jak
   jest, task zmienia status na `done`. W tym scenariuszu KA „limit per IP" jest realizowane
   w środowisku testowym (loopback 127.0.0.1) i udokumentowane jako deployment-constraint
   na Railway — nie jest to „fałszywy limiter", lecz świadomy kompromis.

**Propozycja agenta.** Opcja 3 jest spójna z istniejącym Javadoc i akceptowalnym tradeoffem
opisanym w `docs/EPIC-MAGIC-LINK.md` §9. Opcja 1 jest możliwa do implementacji po decyzji.
Opcja 2 jest poza zakresem agenta (kontakt z Railway).

**Co poprawiono w PR pomimo blokady P1 (runda 2, P2).**
Wszystkie uwagi P2 z rundy 1 zostały naprawione niezależnie: atomowa decyzja w `compute`,
granica pojemności wewnątrz `compute`, testy concurrency (exact-permits i flood-at-capacity),
usunięty `clearAll()` między exhaustion-issuance a confirm, dodano brakujące IT dla
address-limit + confirm-IP + password po każdym rodzaju wyczerpania, dowód niezależności
liczników adresów, test normalizacji wariantów, test granicy okna (`windowBoundaryIsInclusive`).

**Runda 3 (2026-12-01) — zniesienie blokady P1 i zamknięcie P2.**

**P1: decyzja właściciela (zatwierdzona słowem „Robimy", 2026-12-01).**
Właściciel zatwierdził Opcję 1: implementacja trybu `X_REAL_IP` z następującymi ustaleniami:
- Lokalny default (`SOCKET`) ignoruje nagłówki proxy.
- Jawny tryb Railway (`X_REAL_IP`) używa WYŁĄCZNIE `X-Real-IP`; `X-Forwarded-For` i `Forwarded`
  są celowo ignorowane i nigdy nie używane jako fallback (spoofable).
- Brak/malformed `X-Real-IP` w trybie Railway → jawna 429 (fail-closed), nie fallback.
- Granica zaufania: Railway's public HTTP edge. Żądania z private networking (`.railway.internal`)
  omijają edge — nie dotyczy bank-zartow (publiczna usługa, brak własnego private TCP ingress).
- Źródła: oficjalna dokumentacja `docs.railway.com/networking/public-networking/specs-and-limits`
  (nagłówek `X-Real-IP` jako "for identifying client's remote IP") + odpowiedź pracownika Railway
  (EMPLOYEE, nie BOT) na station.railway.com: "single source of truth for the connecting IP"
  przez publiczny edge.
- To akceptacja implementacji i granicy zaufania, NIE dowód istniejącej konfiguracji Railway
  i NIE zgoda na deploy/zmianę zmiennych środowiskowych.
- Pre-deployment live preflight (weryfikacja trusted env/ingress przed włączeniem `X_REAL_IP`)
  musi zostać zrealizowana jako osobne zadanie T-026.

**P2 domknięte w rundzie 3:**
- Globalna atomowa rezerwacja pojemności (`AtomicInteger slots` z CAS wewnątrz `compute`).
- Test granicy `MAX-1`: 2 wątki w wyścigu, dokładnie 1 wpuszczony, rozmiar końcowy = MAX.
- Test odporności wyczerpanego klucza: flood nowych kluczy nie usuwa exhausted key-0.
- Próg limitu adresu obcego: test `foreignAddressCounterIsIncrementedIndependentlyAndReachesThreshold`
  — HTTP independence + bezpośrednia weryfikacja licznika przez `tryAcquireIssueByAddress`.
- Odnowienie okna adresu: `addressWindowRenewalAllowsMailAfterExpiry` bez clearAll/pool masking.
- HTTP IT bramki bez LIMITER: `MagicLinkGateDeliveryOnlyIT` — oba endpointy 404, brak mail/token,
  istniejący token nienaruszony.
- Railway X_REAL_IP IT: `MagicLinkRailwayIpIT` — niezależne liczniki per X-Real-IP, fail-closed
  bez nagłówka, XFF ignorowany, Forwarded ignorowany, malformed X-Real-IP → 429.
- `@ConditionalOnProperty` na `magicLinkLimiterCapability` bean.
