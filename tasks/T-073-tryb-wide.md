---
id: T-073
epic: E-WR
title: Tryb pipeline'u wide
status: todo
depends_on: [T-072]
manual_review: false
---

## Cel
Szeroka generacja ma być włączana konfiguracją, a dotychczasowy pipeline ma pozostać kontrolą.

## Zakres
- `app.post.pipeline.mode=classic|wide`.
- W `wide`: Analyzer, pokój scenarzystów, Critic, Doctor, wynik; limit `maxCount` zachowany.
- Etykieta konfiguracji z T-061 ustawiana według trybu.

## Poza zakresem
- Turniej sędziów (E-TR).
- Zmiana domyślnego trybu.

## Kryteria akceptacji
- [ ] bez konfiguracji działa `classic` i zachowuje się jak dziś
- [ ] w `wide` wynik powstaje z puli pokoju scenarzystów
- [ ] nieznana wartość trybu zatrzymuje start aplikacji

## Testy
`JokeOrchestratorTest` dla obu trybów; istniejące testy `classic` bez zmian asercji.

## Blokada
