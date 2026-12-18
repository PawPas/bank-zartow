---
id: T-091
epic: E-FB
title: Raport sędziów i dobór panelu z danych
status: todo
depends_on: [T-060, T-081]
manual_review: true
---

## Cel
Panel sędziów ma składać się z modeli, które najczęściej zgadzają się z właścicielem.

## Zakres
- `make eval` obejmuje każdego sędziego z konfiguracji (rola z T-077) oraz panel jako całość.
- Raport z zaleceniem składu panelu w `docs/`.

## Poza zakresem
- Automatyczna zmiana konfiguracji panelu.
- Uruchamianie w CI.

## Kryteria akceptacji
- [ ] raport podaje zgodność i koszt osobno dla każdego sędziego i dla panelu
- [ ] raport podaje liczbę par, na których się opiera
- [ ] zmiana składu panelu następuje wyłącznie przez zmianę konfiguracji zatwierdzoną przez właściciela

## Testy
Testy jednostkowe agregacji raportu na zamockowanych sędziach.

## Blokada
