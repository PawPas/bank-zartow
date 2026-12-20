---
id: T-098
epic: E-RT
title: "Badge'e na liście wszystkich puent"
status: todo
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
- [ ] W DOM tekst, kategoria i status są osobnymi elementami; nie ma
      zlepków typu „wypadek.ABSURDZaakceptowana”.
- [ ] „Zaakceptowana” i „Odrzucona” różnią się kolorem i etykietą, nie
      samym kolorem.
- [ ] Test komponentu sprawdza puentę odrzuconą z powodem.
