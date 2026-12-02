---
id: T-025
epic: E-ML
title: Adapter realnego dostawcy e-mail
status: done
depends_on: [T-021, T-024]
manual_review: true
---

## Cel
Podłączyć wybranego przez właściciela dostawcę pod port `MagicLinkMailer`, nie
zmieniając żadnego zachowania widocznego dla użytkownika i nie osłabiając zasady,
że produkcyjne włączenie funkcji jest możliwe dopiero po rate limitingu.

## Zakres
- implementacja portu dla dostawcy wskazanego w decyzji D-ML3 (API dostawcy
  weryfikowane z jego aktualną dokumentacją dopiero w tym tasku); realny adapter
  jako jedyny zgłasza w konfiguracji produkcyjnej zdolność `wysylka` do bramki
  `MagicLinkGate` z T-020 — dopiero jego obecność (razem ze zdolnością `limiter`
  z T-024) może otworzyć bramkę w produkcji
- zachowanie wobec puli tokenów spójne z polityką z T-021 (D-ML6): pewna porażka
  wysyłki → unieważnienie wydanego tokenu, wynik niepewny → token zostaje do TTL;
  identycznie w mocku i adapterze realnym
- konfiguracja (klucz, nadawca) wyłącznie ze zmiennych środowiskowych;
  `.env.example` zaktualizowany o nazwy bez wartości; wybór implementacji wysyłki
  sterowany konfiguracją, ścieżka testowa zostaje na mocku (`CONVENTIONS.md`:
  zewnętrzne usługi w testach zamockowane); mock nadal nie istnieje w konfiguracji
  produkcyjnej (test gwardowy z T-021 pozostaje w mocy)
- co najwyżej jedna ponowna próba wysyłki wewnątrz adaptera; każda porażka: log bez
  tokenu/URL/adresata, odpowiedź HTTP bez zmian (I5, I6)
- `docs/DEPLOY.md`: kroki właściciela (konto, klucz, nadawca/domena, zmienne na
  Railway)

## Poza zakresem
- wybór dostawcy, zakładanie kont i domen, jakiekolwiek koszty (decyzje D-ML2, D-ML3)
- kolejkowanie, gwarancje dostarczenia, webhooki zwrotek

## Kryteria akceptacji
- [x] sekrety dostawcy wyłącznie w zmiennych środowiskowych; repo bez wartości
      sekretów
- [x] testy nie wołają realnego dostawcy (mock/zaślepka HTTP)
- [x] porażka dostawcy: identyczna odpowiedź 202, log bez tokenu, URL i adresata
- [x] brak konfiguracji dostawcy → brak zdolności `wysylka`, bramka zamknięta,
      oba endpointy wyłączone (404), aplikacja działa bez crasha
- [x] test gwardowy konfiguracji produkcyjnej (brak mocka) nadal przechodzi

Niezweryfikowane (poza zakresem tego taska):
- realna dostawa maila wymaga T-026 i działającego wdrożenia z kluczem od właściciela

## Testy
- test adaptera na zaślepce HTTP: sukces, porażka, pojedynczy retry, brak sekretu
  i tokenu w logach
- IT konfiguracji: wybór implementacji portu wg zmiennych środowiskowych; brak
  konfiguracji → endpointy nieaktywne

## Decyzje podjęte w tym tasku

**D-ML3 (Dostawca e-mail):** Resend, plan Free, limit kosztów 0 zł/miesiąc.
3 000 e-maili/miesiąc, 100/dzień. Adapter: `ResendMagicLinkMailer`; config:
`ResendMailerConfig`. Wyczerpanie darmowego limitu obsługiwane jako porażka wysyłki
bez automatycznego przejścia na plan płatny.

**D-ML2 (nadawca, częściowe rozstrzygnięcie):** Nadawca testowy potwierdzony
z aktualnej dokumentacji Resend: `onboarding@resend.dev`. Domena `resend.dev`
może wysyłać wyłącznie na adres e-mail konta Resend właściciela — próba wysłania
na inny adres zwróci 403 (definite failure). Własna zweryfikowana domena jest
wymagana do wysyłki na dowolny adres. Zmienna `APP_AUTH_EMAIL` (odbiorca) pozostaje
do ustawienia przez właściciela przed T-026.

## Blokada
Obie poprzednie blokady zostały zniesione:
1. Bramka zakresu (D-ML1): rozstrzygnięta — `SCOPE.md` v0.5 (2026-11-28) dodał
   epik E-ML z decyzją właściciela.
2. Decyzje D-ML2/D-ML3: rozstrzygnięte — Resend Free, nadawca testowy
   `onboarding@resend.dev`, szczegóły powyżej i w `docs/DEPLOY.md`.

Bramka T-026 (produkcyjne włączenie) pozostaje w mocy — wymaga działającego
wdrożenia i jawnej decyzji właściciela.
