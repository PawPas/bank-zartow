---
id: T-098
epic: E-RT
title: "Badge'e na liście wszystkich puent"
status: done
depends_on: []
manual_review: false
---

## Problem
Tekst puenty, kategoria i status są zlepione w jeden ciąg
(„wypadek.ABSURDZaakceptowana”).

## Zmiana
Każdy wiersz pokazuje tekst puenty, a pod nim dwa osobne badge'e:
kategorię i status. Powód odrzucenia jest osobnym tekstem przy statusie.

## Kryteria akceptacji
- [x] W DOM tekst, kategoria i status są osobnymi elementami; nie ma
      zlepków typu „wypadek.ABSURDZaakceptowana”.
- [x] „Zaakceptowana” i „Odrzucona” różnią się kolorem i etykietą, nie
      samym kolorem.
- [x] Test komponentu sprawdza puentę odrzuconą z powodem.
