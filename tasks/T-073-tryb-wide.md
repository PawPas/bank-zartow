---
id: T-073
epic: E-WR
title: Tryb pipeline'u wide
status: todo
depends_on: [T-072, T-061]
manual_review: false
---

## Cel
Szeroka generacja ma być włączana konfiguracją, a dotychczasowy pipeline ma pozostać kontrolą.

## Zakres
- `app.post.pipeline.mode=classic|wide`.
- W `wide`: Analyzer, pokój scenarzystów, Critic, Doctor, wynik; limit `maxCount` zachowany.
- Ocenianie Critica partiami (batching) wydzielone już tutaj, przed włączeniem `wide` (nie dopiero
  w T-080): pula do 48 tekstów z T-072 jest oceniana w paczkach, bo `CriticRole` ma znany problem
  z limitem odpowiedzi (incydent `max_tokens`) już przy kilkunastu recenzjach.
- Poprawki Doctora ograniczone do krótkiej listy finalistów, nie całej puli.
- Wynik przycinany do `maxCount` PRZED emisją, bo `AlternateEndingsService` kończy nadmiar błędem.
- Etykieta konfiguracji z T-061 ustawiana według trybu.

## Poza zakresem
- Turniej sędziów (E-TR).
- Zmiana domyślnego trybu.

## Kryteria akceptacji
- [ ] bez konfiguracji działa `classic` i zachowuje się jak dziś
- [ ] w `wide` wynik powstaje z puli pokoju scenarzystów
- [ ] Critic ocenia pulę partiami, a Doctor poprawia tylko krótką listę finalistów
- [ ] wynik jest przycięty do `maxCount` przed emisją; 48 decyzji ACCEPT kończy się sukcesem i wysyła najwyżej `maxCount` propozycji
- [ ] nieznana wartość trybu zatrzymuje start aplikacji

## Testy
`JokeOrchestratorTest` dla obu trybów; test oceniania partiami i przycięcia (48 decyzji ACCEPT → sukces, najwyżej `maxCount` propozycji); istniejące testy `classic` bez zmian asercji.

## Blokada
