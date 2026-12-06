# Propozycja rozszerzenia SCOPE.md — opcjonalny podział żartu na wstęp i puentę

Data: 2026-12-06  
Branch: `docs/joke-original-punchline-split`  
Base: `1efa9c0` (T-011: stream propozycji puent w JokeDetails)

Propozycja minimalnej zmiany SCOPE.md wynikającej z decyzji właściciela z 2026-12-06:
task T-027 — opcjonalny ręczny podział żartu na wstęp i oryginalną puentę.

Dokument do zatwierdzenia przez właściciela. Nie implementuje niczego i nie zmienia
istniejących kryteriów akceptacji. Właściciel zatwierdza i wprowadza zmianę
w SCOPE.md w osobnym PR lub bezpośrednio, zgodnie z regułą §8 SCOPE.md.

---

## Kontekst

Epik E1 przechowuje pełny oryginalny żart w `joke.content`. Epik E2 planuje szablon
karuzeli „wprowadzenie → puenta". Epik E-RX używa `AlternateEndingsRequest(intro, originalEnding)`
do generowania propozycji puent — oba pola mają być semantycznie różne.

Żadne z tych miejsc nie opisuje, skąd pochodzi podział na wstęp i puentę ani kto go
wyznacza. Niniejsza propozycja wypełnia tę lukę w zakresie E1.

---

## Proponowane zmiany SCOPE.md

### Epik 1 — Zakres (dodanie jednego punktu)

Obecny zakres (cytowany):
> - szybkie dodawanie żartu z telefonu (minimum: sama treść)
> - tagi, np. absurd, gry słowne, limeryk (dowolne, tworzone przez użytkownika)
> - statusy: pomysł, do poprawy, gotowy, opublikowany
> - zapis alternatywnych puent do jednego żartu, z oznaczeniem wybranej
> - lista z filtrowaniem po tagu i statusie, edycja i usuwanie

Proponowany dodatkowy punkt (na końcu listy):
> - opcjonalne ręczne oznaczenie granicy między wstępem a oryginalną puentą przez
>   zaznaczenie końcowego fragmentu w widoku szczegółów żartu (JokeDetails);
>   bez automatycznego cięcia i bez AI; szybkie dodawanie pozostaje ważne bez podziału

### Epik 1 — Kryteria akceptacji (dodanie jednego kryterium)

Istniejące kryteria pozostają bez zmian. Proponowane nowe kryterium:
> - gdy podział jest ustawiony, widok szczegółów żartu pokazuje podgląd wstępu z
>   wybraną alternatywną puentą; `joke.content` nie jest modyfikowany; brak podziału
>   nie blokuje żadnej dotychczasowej funkcji

---

## Co NIE jest zmieniane

- Żadne istniejące kryterium akceptacji E1, E2, E-RX ani E-ML nie jest modyfikowane.
- Kolejność epików (E0 → E1 → E2 → E3; E-RX po E2) pozostaje bez zmian.
- SCOPE.md §5 (poza zakresem), §8 (zasady dla agentów) — bez zmian.
- Realizację zmiany opisuje `tasks/T-027-podzial-zartu-na-wstep-i-puente.md`.

---

## Uzasadnienie

Bez tego wpisu w SCOPE.md agent implementujący T-027 mógłby uznać, że zadanie
wykracza poza zakres (§8 SCOPE.md), i zgłosić je jako wyjątek. Właściciel już
zlecił zadanie, więc zmiana jest mechaniczna — formalnie autoryzuje to, co zostało
już postanowione.

Podział na wstęp i puentę jest naturalną przesłanką dla:
- szablonu karuzeli E2 („wprowadzenie → puenta"),
- sensownego wypełnienia `AlternateEndingsRequest.originalEnding` (E-RX),
- podglądu z alternatywną puentą w JokeDetails (T-027).
