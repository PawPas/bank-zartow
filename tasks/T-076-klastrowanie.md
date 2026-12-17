---
id: T-076
epic: E-FL
title: Klastrowanie puent jako czysta funkcja
status: todo
depends_on: []
manual_review: false
---

## Cel
Finałowe puenty mają być różnymi pomysłami, a nie wariantami jednego.

## Zakres
- Klastrowanie hierarchiczne z progiem odległości cosinusowej: wektory i próg na wejściu, przypisanie do klastrów na wyjściu.
- Próg w konfiguracji.

## Poza zakresem
- Wywołania dostawcy.
- Zewnętrzna biblioteka, jeśli wystarczy własna implementacja.

## Kryteria akceptacji
- [ ] te same dane dają zawsze ten sam podział
- [ ] identyczne wektory trafiają do jednego klastra, a ortogonalne do różnych
- [ ] pusta lista i pojedynczy wektor nie powodują błędu

## Testy
Testy jednostkowe na ręcznie dobranych wektorach, bez Springa.

## Blokada
