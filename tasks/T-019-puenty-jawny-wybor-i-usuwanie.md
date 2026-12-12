---
id: T-019
epic: E1
title: Puenty alternatywne — usuwanie (zasada uproszczona 2026-12-12: czyści wybór, bez wymogu zastępczej)
status: done
depends_on: [T-018]
manual_review: true
---

## Cel
Dodać usuwanie pojedynczej puenty alternatywnej. Usunięcie wybranej (gdy istnieją inne) po prostu czyści wybór — brak zastępczej nie blokuje operacji (zasada uproszczona decyzją właściciela 2026-12-12; patrz `SCOPE.md` §4 E1).

## Zakres
- `DELETE /api/jokes/{id}/punchlines/{pid}` z wersją (`If-Match`) → usuwa alternatywę, 409 przy niezgodności wersji, 404 gdy puenta nie istnieje lub należy do innego żartu
- gdy usuwana jest WYBRANA i istnieją inne alternatywy — usunięcie się powodzi, żart zostaje bez wybranej puenty; użytkownik może potem ręcznie wybrać inną (`select`)
- usunięcie ostatniej alternatywy pozostawia zero alternatyw (żart bez wybranej, oryginał nienaruszony)
- frontend: ikonka/przycisk usuwania przy każdej alternatywie, potwierdzenie przed usunięciem; teksty po polsku

## Poza zakresem
- dodawanie i pierwszy wybór alternatywy (T-018)
- propozycje AI (E2 / E-RX)
- mechanizm jawnej zastępczej/atomowej podmiany (odrzucony jako nadmiarowy dla pilota jednoosobowego)

## Kryteria akceptacji
- [x] usunięcie niewybranej alternatywy nie zmienia wybranej
- [x] usunięcie wybranej, gdy istnieją inne, powodzi się i zostawia brak wybranej (bez auto-wyboru innej, np. najstarszej)
- [x] usunięcie ostatniej alternatywy pozostawia zero alternatyw, a oryginalna treść żartu jest nienaruszona
- [x] usunięcie puenty należącej do innego żartu (zły `jokeId` w URL) → 404, bez zmian stanu
- [x] niezgodność wersji (`If-Match`) → 409, bez zmian stanu

## Testy
- IT (`*IT`): usunięcie niewybranej bez zmiany wybranej; usunięcie wybranej zostawia brak wybranej; usunięcie ostatniej → zero alternatyw; 404 dla puenty z innego żartu; 409 przy konflikcie wersji
- frontend (Vitest + RTL): usuwanie z potwierdzeniem, anulowanie potwierdzenia, obsługa 409/404, śledzenie zbumpowanej wersji między kolejnymi operacjami

## Blokada
