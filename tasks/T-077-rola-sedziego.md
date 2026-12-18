---
id: T-077
epic: E-TR
title: Rola sędziego porównującego dwie puenty
status: todo
depends_on: [T-062]
manual_review: false
---

## Cel
Modele lepiej wskazują śmieszniejszą z dwóch puent, niż oceniają jedną w skali bezwzględnej.

## Zakres
- `JudgeRole`: wstęp i dwie puenty na wejściu, `A` albo `B` na wyjściu.
- Prompt sędziego w pliku z wersją.
- Losowanie kolejności prezentacji i odwrócenie wyniku przy zwrocie.

## Poza zakresem
- Zapis meczów (T-078).
- Orkiestracja turnieju (T-081).

## Kryteria akceptacji
- [ ] wynik wskazuje kandydata niezależnie od wylosowanej kolejności prezentacji
- [ ] prompt nie zawiera autora, techniki, modelu ani ocen Critica
- [ ] odpowiedź spoza formatu albo błąd wywołania daje mecz nierozstrzygnięty, nie wyjątek

## Testy
`JudgeRoleTest`: obie kolejności, odpowiedź spoza formatu, błąd portu.

## Blokada
