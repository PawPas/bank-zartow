---
status: done
---

# T-054: Brak spacji w podglądzie wybranej puenty alternatywnej

## Kontekst
Zgłoszenie użytkownika ze zrzutem ekranu: "Podgląd z wybraną puentą" sklejał wstęp z puentą
alternatywną bez separatora ("...I co?Nic, otworzył jej mąż.") — widoczny brak spacji.

## Przyczyna
`<p>{introDraft}{selectedAlt.content}</p>` — czysta konkatenacja bez separatora. To celowo
mirroruje backendowy kontrakt `content = intro + ending` (użytkownik sam wpisuje potrzebną
spację w polach edytora dla ZAPISANEJ puenty), ale propozycja AI/Arena (`selectedAlt.content`)
nigdy nie jest pisana przez użytkownika i nie ma konwencji wiodącej spacji — stąd sklejenie.

## Fix
`joinIntroAndPunchline(intro, punchline)` w `JokeDetails.tsx` — wstawia dokładnie jedną spację,
jeśli żadna strona nie ma już białego znaku na styku; nie dubluje spacji, gdy wstęp już się nią
kończy. Dotyczy wyłącznie podglądu (`selectedAlt.content`) — zapisana puenta nadal używa
niezmienionego kontraktu `intro + ending`.

## Kryteria akceptacji
- [x] podgląd wstawia spację, gdy żadna strona jej nie ma
- [x] podgląd nie dubluje spacji, gdy wstęp już kończy się białym znakiem
- [x] testy regresji w `JokeDetails.test.tsx`
- [x] `make test` zielony
