---
id: T-064
epic: E-MP
title: "Spike go/no-go: OpenAI i Google Gemini"
status: todo
depends_on: []
manual_review: true
---

## Cel
SCOPE (E-RX) wymaga spike'u techniczno-prawnego przed podłączeniem każdego realnego dostawcy.

## Zakres
- Dokument `docs/PROVIDERS-SPIKE.md` wzorem `docs/RX-SPIKE.md`.
- Dla każdego dostawcy: warunki użycia danych, sposób rozliczania, ceny do cennika z T-057, limity, dostępność i ceny embeddingów, format API i wymagane nagłówki.

## Poza zakresem
- Kod produkcyjny.
- Zakładanie kont i kluczy (robi właściciel).

## Kryteria akceptacji
- [ ] dokument zawiera osobną rekomendację `go` albo `no-go` dla OpenAI i dla Gemini
- [ ] każde stwierdzenie o warunkach i cenach ma odnośnik do źródła i datę odczytu
- [ ] dokument wskazuje, który dostawca dostarczy embeddingi dla T-075

## Testy
Brak testów automatycznych; weryfikacja przez przegląd właściciela.

## Blokada
