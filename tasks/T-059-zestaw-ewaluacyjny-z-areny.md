---
id: T-059
epic: E-EV
title: Zestaw ewaluacyjny z głosów Areny
status: done
depends_on: [T-058]
manual_review: false
---

## Cel
Głosy właściciela mają służyć jako wzorzec do oceny sędziów AI i konfiguracji pipeline'u.

## Zakres
- Serwis odczytu rozstrzygniętych porównań z `joke_comparison` wraz ze snapshotami wstępu i puent obu kandydatów.
- Filtr po trybie Areny i zakresie rankingu.

## Poza zakresem
- Eksport poza aplikację.
- Jakiekolwiek modyfikacje historii głosów.

## Kryteria akceptacji
- [ ] zwracane są tylko porównania z wynikiem `A_WINS` albo `B_WINS`
- [ ] pomijane są remisy, pominięcia oraz porównania z kandydatem usuniętym lub zanonimizowanym przez retencję
- [ ] zwracane są tylko dane zalogowanego właściciela

## Testy
IT na Testcontainers: mieszanka wyników, kandydat po retencji, dwa tryby Areny.

## Blokada
