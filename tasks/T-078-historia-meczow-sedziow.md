---
id: T-078
epic: E-TR
title: Historia meczów sędziów AI
status: todo
depends_on: [T-071]
manual_review: true
---

## Cel
Mecze sędziów AI muszą być odtwarzalne i nie mogą mieszać się z głosami właściciela.

## Zakres
- Migracja: tabela `judge_match` (generation_id, kandydaci A i B z `generation_candidate`, dostawca i model sędziego, wersja promptu, wynik, created_at).
- Serwis dopisywania i odczytu meczów generacji.
- Retencja obejmuje tabelę.

## Poza zakresem
- Jakiekolwiek powiązanie z `joke_comparison` i rankingiem Elo.
- Aktualizacja lub usuwanie pojedynczych meczów.

## Kryteria akceptacji
- [ ] tabela jest tylko dopisywana; kod nie zawiera ścieżki aktualizacji meczu
- [ ] mecz ma generację, obu kandydatów, sędziego i wynik (A, B albo nierozstrzygnięty)
- [ ] głosy właściciela i ranking Elo pozostają nietknięte przez mecze AI

## Testy
IT zapisu i odczytu, IT retencji, test migracji.

## Blokada
