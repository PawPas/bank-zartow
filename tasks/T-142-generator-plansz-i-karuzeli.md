---
id: T-142
epic: "Epik 2: Przygotowanie posta"
title: "Generator plansz i karuzeli (C2)"
status: done
depends_on: [T-141]
manual_review: true
---

## Cel
Wspólny układ podglądu (na żywo w przeglądarce) i eksportu PNG 1080×1350px dla pojedynczej
planszy i karuzeli "wprowadzenie → puenta", zgodnie z kryteriami wizualnymi SCOPE Epiku 2.

## Zakres
- Komponent renderujący (np. Canvas API lub SVG->Canvas) używany IDENTYCZNIE do podglądu na
  żywo i do eksportu PNG — jeden kod renderu, nie dwa rozjeżdżające się (ryzyko niespójności
  podgląd/eksport, którego trzeba uniknąć).
- Układ wg SCOPE: jasne tło, ciemny tekst w jednym kroju, wyrównanie do lewej, podpis profilu na
  dole. Karuzela: numer slajdu, strzałka na pierwszym slajdzie, puenta większym pismem na
  ostatnim.
- Polskie znaki (ogonki, kreski) — czcionka musi je obsługiwać, test z pełnym zestawem
  (ą,ć,ę,ł,ń,ó,ś,ź,ż + wielkie odpowiedniki).
- Ręczne łamanie wierszy — autor może wstawić własne podziały linii w `slideText` (T-141),
  renderer je respektuje (nie automatyczny word-wrap jedynym mechanizmem, chyba że autor nie
  wstawił własnych łamań — wtedy fallback na word-wrap).
- Dopasowanie rozmiaru czcionki: jeśli tekst (po uwzględnieniu ręcznych łamań) nie mieści się na
  planszy przy domyślnym rozmiarze, ZMNIEJSZAĆ pismo stopniowo do zdefiniowanego minimum. Jeśli
  nadal się nie mieści przy minimum — ZABLOKOWAĆ eksport/zapis i WSKAZAĆ który fragment tekstu
  przekracza limit (np. podświetlenie na podglądzie + komunikat "skróć wprowadzenie o N
  znaków" lub podobny, konkretny wskaźnik, nie ogólnikowy błąd).
- **KRYTYCZNE (luka zidentyfikowana w recenzji planu):** pomiar szerokości/wysokości tekstu NA
  CANVASIE musi czekać na `document.fonts.ready` (załadowanie kroju pisma) PRZED pomiarem —
  inaczej pomiar na foncie systemowym fallback da błędny wynik, a decyzja o zmniejszeniu/
  zablokowaniu eksportu będzie oparta na złych danych. To dotyczy TEGO kroku (pomiar+podgląd),
  nie tylko eksportu (T-143) — tam font ready też jest wymagany, ale TUTAJ jest pierwsze miejsce
  gdzie to się liczy.

## Poza zakresem
- Sam eksport plików PNG na dysk/numerowanie plików (T-143/C3) — tu tylko generowanie
  DataURL/Blob w pamięci do podglądu, eksport plików to kolejny task.
- Narzędzia AI (T-144/C4).
- Konfigurowalne motywy/szablony poza dwoma stałymi (SINGLE_SLIDE/CAROUSEL) — SCOPE definiuje
  wygląd wprost, nie buduj silnika motywów.

## Kryteria akceptacji
- [ ] podgląd i (przyszły) eksport używają TEGO SAMEGO kodu renderu — zero duplikacji logiki
      layoutu między podglądem a eksportem
- [ ] pomiar tekstu czeka na `document.fonts.ready` przed jakąkolwiek decyzją o rozmiarze
      czcionki
- [ ] polskie znaki renderują się poprawnie (test z pełnym zestawem diakrytyków)
- [ ] ręczne łamanie wierszy w tekście jest respektowane
- [ ] tekst zbyt długi jest najpierw zmniejszany (do zdefiniowanego minimum rozmiaru czcionki),
      a dopiero gdy to nie wystarcza — eksport jest zablokowany z konkretnym wskazaniem
      fragmentu/liczby znaków do skrócenia
- [ ] karuzela: numeracja slajdów, strzałka TYLKO na pierwszym slajdzie, większa puenta na
      ostatnim slajdzie
- [ ] pojedyncza plansza (SINGLE_SLIDE) i karuzela (CAROUSEL) oba działają z tego samego
      komponentu renderującego

## Testy
Vitest+RTL: pomiar/dopasowanie rozmiaru czcionki (z mockiem `document.fonts.ready`), blokada
eksportu przy zbyt długim tekście nawet przy minimalnym foncie, ręczne łamanie wierszy
respektowane, render polskich znaków (snapshot tekstu, nie wizualny). Playwright (manualny,
POZA `make test` — zgodnie z konwencją ustaloną w T-125): zrzut ekranu podglądu na 360px bez
poziomego przewijania, osobno dla SINGLE_SLIDE i CAROUSEL.
