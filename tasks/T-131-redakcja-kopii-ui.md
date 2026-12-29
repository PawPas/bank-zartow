---
id: T-131
epic: "Etap 2: Warsztat autora (Faza 2)"
title: "Redakcja kopii propozycji (UI)"
status: done
depends_on: [T-129, T-130]
manual_review: true
---

## Cel
Dziś przy propozycji AI (sekcja "Propozycje AI", T-121) autor może tylko zaakceptować treść
1:1 albo odrzucić. Ten task dodaje "Edytuj i zapisz" — autor poprawia tekst propozycji PRZED
zaakceptowaniem, bez ryzyka utraty oryginalnej propozycji AI (edycja działa na KOPII, nie na
źródłowym wierszu `generation_candidate`/`joke_candidate`).

## Zakres
1. W `AiProposalsSection.tsx` (wydzielonej w T-129) — przycisk "Edytuj i zapisz" przy każdej
   propozycji. Klik otwiera pole edycji z treścią propozycji wstępnie wypełnioną.
2. Zapis wywołuje ISTNIEJĄCY mechanizm dodawania puenty (z T-130: klient przekazuje
   `source_candidate_id` propozycji ORAZ zmienioną treść) — serwer (T-130) wykryje różnicę treści
   i zapisze jako `origin='AI_EDITED'`.
3. Oryginalna propozycja w sekcji "Propozycje AI" POZOSTAJE NIETKNIĘTA (nie znika, nie zmienia
   się) — autor może z niej skorzystać ponownie albo zaakceptować bez zmian osobno.
4. Lista alternatyw/puent (gdziekolwiek wyświetlane) pokazuje ETYKIETĘ POCHODZENIA (z T-130):
   np. małą plakietkę "Ręcznie" / "AI" / "AI (edytowane)" / nic dla `UNKNOWN` (stare dane).

## Poza zakresem
- Backend pochodzenia (T-130, zależność).
- Sesje porównania (Faza 3).

## Kryteria akceptacji
- [ ] "Edytuj i zapisz" otwiera pole z treścią propozycji, zapis tworzy NOWĄ puentę z
      `origin='AI_EDITED'` (zgodnie z logiką serwera z T-130)
- [ ] oryginalna propozycja AI w sekcji "Propozycje AI" NIE jest zmieniana/usuwana przez redakcję
- [ ] lista puent pokazuje etykietę pochodzenia (USER/AI/AI_EDITED/brak dla UNKNOWN) — teksty
      po polsku
- [ ] zero regresji T-121/T-122/T-125/T-129

## Testy
Vitest+RTL: otwarcie edycji z wstępnie wypełnioną treścią, zapis po edycji wywołuje API z
poprawnym `source_candidate_id` i zmienioną treścią, oryginalna propozycja nietknięta po edycji
(stan listy "Propozycje AI" bez zmian), etykieta pochodzenia renderuje się poprawnie dla
wszystkich czterech wartości `origin`.
