---
id: T-143
epic: "Epik 2: Przygotowanie posta"
title: "Eksport i udostępnianie (C3)"
status: done
depends_on: [T-142]
manual_review: true
---

## Cel
Z gotowego podglądu (T-142) wyeksportować ponumerowane pliki PNG w kolejności slajdów, z
pobieraniem i (jeśli telefon obsługuje) systemowym udostępnianiem. Właściciel zatwierdza
przykładowe eksporty na telefonie.

## Zakres
- Przed eksportem: `document.fonts.ready` (ten sam wymóg co w T-142, tu także obowiązkowy —
  eksport nie może wystartować na nie-załadowanym foncie nawet jeśli podgląd już go miał
  załadowany wcześniej w tej samej sesji — SPRAWDZAĆ zawsze, nie zakładać trwałości stanu).
- Eksport do PNG 1080×1350px — pojedyncza plansza: jeden plik; karuzela: N plików ponumerowanych
  w kolejności slajdów (np. `nazwa-01.png`, `nazwa-02.png`, ...).
- Pobieranie plików (standardowy mechanizm przeglądarki/telefonu).
- Systemowe udostępnianie przez Web Share API (`navigator.share`/`navigator.canShare`) — TYLKO
  jeśli przeglądarka/telefon je obsługuje (feature-detect, fallback na samo pobieranie gdy
  niedostępne).
- **Zakaz logowania treści (D-TP-4, zasada T-012 F4):** nazwy eksportowanych plików NIE mogą
  zawierać treści żartu (np. fragmentu puenty) — użyć id publikacji/szkicu lub znacznika czasu.
  Żadne logi backendu/frontendu nie zapisują treści plansz — render i eksport są operacją
  WYŁĄCZNIE po stronie przeglądarki, backend nie uczestniczy w generowaniu PNG.

## Poza zakresem
- Planowanie/kolejka publikacji (T-145/C5).
- Automatyczna publikacja na Instagramie (API Instagrama) — poza zakresem całego epiku, zawsze
  ręczne.

## Kryteria akceptacji
- [ ] pliki PNG mają dokładnie 1080×1350px
- [ ] karuzela eksportuje pliki w POPRAWNEJ kolejności slajdów, z numeracją w nazwie
- [ ] eksport czeka na `document.fonts.ready` niezależnie od stanu podglądu
- [ ] pobieranie działa; systemowe udostępnianie używane TYLKO gdy wspierane (feature-detect)
- [ ] nazwy plików nie zawierają treści żartu
- [ ] właściciel zatwierdził wygląd na podstawie przykładowych eksportów wysłanych na telefon
      (checkpoint manualny, do odnotowania w PR przed merge)

## Testy
Vitest+RTL: generowanie poprawnej liczby/kolejności nazw plików dla karuzeli, fallback gdy
`navigator.share` niedostępne (mock), brak treści żartu w nazwach plików (test asercji na
wzorcu nazwy). Playwright (manualny, poza `make test`): pełny przepływ eksportu na symulowanym
viewport mobilnym. Manualny checkpoint: eksport przykładowych plansz wysłany na telefon
właściciela do akceptacji wizualnej PRZED merge do main.
