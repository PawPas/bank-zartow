---
id: T-146
epic: "Epik 3: Kolejka i wyniki"
title: "Wyniki z Instagrama i ranking (C6)"
status: todo
depends_on: [T-145]
manual_review: true
---

## Cel
Ręczne wprowadzanie wyników pomiaru (zasięg, udostępnienia, zapisy) dla opublikowanych postów,
z rozróżnieniem braku danych od zera, oraz ranking żartów/tagów wg udostępnień na 1000
odbiorców — zgodnie ze SCOPE Epiku 3 (kryterium rankingu było pominięte w pierwotnym roboczym
planie C1–C6 i zostało dodane tutaj na podstawie SCOPE).

## Zakres
- Rozszerzenie `published_snapshot` (T-145) o: `measured_at` (nullable — data pomiaru, ręcznie
  wpisywana), `reach` (zasięg, nullable), `shares` (udostępnienia, nullable), `saves` (zapisy,
  nullable).
- **KRYTYCZNE:** kolumny `reach`/`shares`/`saves` MUSZĄ być `nullable`, BEZ `DEFAULT 0`. Brak
  pomiaru = `NULL` (nie wprowadzono), zero = `0` (wprowadzono i wynik to faktycznie zero) — to są
  DWA RÓŻNE stany, nie wolno ich zlewać.
- Walidacja: odrzucić wartości ujemne (walidacja na poziomie API i/lub `CHECK` w migracji —
  zdecyduj, które wystarczy, ale co najmniej jedno musi istnieć).
- Endpoint `PUT /api/publications/{id}/metrics` — umożliwia wpisanie ORAZ KOREKTĘ (nadpisanie)
  wcześniej wpisanych wyników (edycja, nie tylko jednorazowy zapis).
- Wyróżnienie w liście/widoku: publikacje opublikowane >48h temu BEZ wpisanych wyników
  (`measured_at IS NULL` i `published_at + 48h < now()`). **To obliczenie w locie przy
  odczycie — NIE dodawaj nowego schedulera/joba** (projekt ma dziś `RetentionJob` w module
  `arena`, o zupełnie innym celu; nie podłączaj się pod niego ani nie buduj nowego joba dla tej
  funkcji, to niepotrzebna infrastruktura dla czysto odczytowego filtra).
- Ranking: endpoint zwracający publikacje posortowane wg `shares / reach * 1000` (pomijając
  wpisy z `reach IS NULL` lub `reach = 0` — dzielenie przez zero/brak danych nie wchodzi do
  rankingu), dostępny per żart (pojedyncza publikacja) i per tag (agregacja po tagach żartu
  powiązanego z publikacją — reużyj `Tag`/`JokeTag` z T-016).

## Poza zakresem
- Automatyczne pobieranie danych z API Instagrama — zawsze ręczne wprowadzanie (SCOPE wprost).
- Historia zmian wpisanych wyników (korekta nadpisuje, nie wersjonuje — to nie jest `joke_version`).

## Kryteria akceptacji
- [ ] brak pomiaru (`NULL`) jest odróżnialny od zera (`0`) w API i UI (sprawdzone testem: wpis
      bez wyniku zwraca `null`, nie `0`)
- [ ] wartości ujemne odrzucane (400 lub naruszenie CHECK, w obu przypadkach czytelny błąd)
- [ ] wpisany wynik można skorygować (PUT nadpisuje poprzednią wartość)
- [ ] publikacje >48h bez pomiaru są wyróżnione/filtrowalne — obliczenie w locie, BEZ nowego
      schedulera (sprawdzić w kodzie: brak `@Scheduled` dodanego w tym tasku)
- [ ] ranking per żart: sortowanie wg `shares/reach*1000`, publikacje bez zasięgu POMIJANE
- [ ] ranking per tag: agregacja poprawna, tagi bez żadnej zmierzonej publikacji nie psują
      sortowania (pomijane lub na końcu, do decyzji implementatora, opisać w PR)

## Testy
IT: rozróżnienie NULL/0, odrzucenie wartości ujemnych, korekta istniejącego wyniku, filtr >48h
bez pomiaru (z zegarem testowym/Clock, wzorem `RetentionServiceIT`), ranking per żart i per tag
z publikacjami o różnym/braku zasięgu (sprawdzić że `reach=0`/`reach=NULL` są pomijane, nie
powodują błędu dzielenia przez zero). Vitest+RTL: formularz wpisywania/korekty wyników, wyróżnienie
wpisów czekających na pomiar.
