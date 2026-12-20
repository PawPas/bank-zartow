---
id: T-095
epic: E-RT
title: "UI: ocena puent AI z odsłonięciem oceny Critica"
status: done
depends_on: [T-094]
manual_review: false
---

## Cel
Właściciel ocenia puenty na liście propozycji AI. Po zapisaniu oceny
widzi obok niej punkty Critica dla tej samej wersji puenty. Ocenianie
jest niezależne od zapisu alternatywy i wyboru finałowej puenty.

## Zakres
- W `frontend/src/api/client.ts` przekazać przez `SseCallbacks.onProposal`
  obiekt `{text: string, candidateId: number | null, resultId: string | null}`.
  Obsłużyć też starsze zdarzenia bez identyfikatorów. Zaktualizować wywołania
  i testy klienta. Zachować zdarzenia etapów, zakończenia i błędu.
- W tym samym module dodać `rateCandidate(jokeId, candidateId, resultId, score)`.
  POST według T-094, z obsługą sesji i CSRF spójną z zapisem alternatywy.
  Sukces zwraca `{candidateId, resultId, userScore, aiScore}`.
- W `JokeDetails.tsx` wyświetlać tekst na pełnej szerokości. Pod nim
  umieścić pięć dostępnych z klawiatury przycisków z etykietami np.
  „Oceń na 4 z 5”. Na ekranie 360 px akcja „Zapisz jako alternatywę”
  mieści się w osobnym wierszu. Ocena nie wymaga wcześniejszego zapisu.
- Dla każdej propozycji z oboma ID dostępna jest niezależna ocena 1–5.
  Przed udanym zapisem brak informacji o punktach AI w DOM i etykietach.
  Podczas wysyłania zablokować przyciski tylko tej puenty i zapobiec
  podwójnemu POST. Pozostałe propozycje pozostają interaktywne.
- Po potwierdzeniu przez serwer zablokować wybór dla tej pozycji do końca
  bieżącego widoku. Bez przeładowania pokazać np. „Twoja ocena 4/5”
  oraz „Critic 8,5/10”. Dla `aiScore === null` pokazać „Brak oceny AI”.
  Dla zera pokazać „Critic 0/10”. Nie porównywać bezpośrednio obu skal.
- Brak `candidateId` lub `resultId` oznacza „Ocena niedostępna”.
  Nie wysyłać POST. Pozostawić tekst i możliwość zapisania alternatywy.
  Po błędzie sieci lub 422 pokazać komunikat po polsku i pozwolić ponowić
  bez odsłaniania punktów. Po 404 oznaczyć ocenę jako niedostępną.
  Przy 401 użyć istniejącej obsługi wygaśnięcia sesji.
- Stan w komponencie przypisać do `resultId` i bieżącej generacji.
  Powtórzone zdarzenie z tym samym ID nie dodaje wiersza i nie resetuje
  oceny. Pozycje bez ID muszą mieć odrębne lokalne klucze.
  Nie używać tekstu ani samego `candidateId` do przypisania odpowiedzi.
  Ignorować spóźnioną odpowiedź po edycji, zmianie żartu, rozpoczęciu
  nowej generacji lub odmontowaniu komponentu. Nie zapisywać ocen lokalnie.

## Poza zakresem
- Ekran raportu, edycja oceny w bieżącym widoku i odtwarzanie historii
  po odświeżeniu strony.
- Zmiana `selectPunchline`, kolejności propozycji, zasad zapisu do Banku
  i rankingu w Arenie.

## Kryteria akceptacji
- [ ] Klient przekazuje oba ID z SSE. Dla braku któregokolwiek z nich
      nie wysyła oceny i zachowuje możliwość zapisu tekstu do Banku.
- [ ] Po zatwierdzeniu oceny na serwerze odsłania się tylko wynik tej
      puenty. UI rozróżnia brak wyniku, wynik zero i brak możliwości oceny.
- [ ] Podwójne kliknięcie powoduje jeden POST. Błąd nie odsłania wyniku,
      a ponowienie po błędzie sieci działa bez przeładowania.
- [ ] Replay nie duplikuje ocen. Odpowiedź dotycząca starej generacji
      nie zmienia nowej listy, nawet gdy wrócił ten sam `candidateId`.
- [ ] Kontrolki są dostępne z klawiatury. Przy 360 px tekst puenty
      wykorzystuje szerokość wiersza, a ocena i zapis działają niezależnie.

## Testy
- Vitest i Testing Library. Parser SSE z kompletem ID, brakującymi polami
  i wartościami null. POST z właściwą ścieżką, danymi i CSRF.
- Dwie niezależne puenty, ujawnienie po sukcesie, zero, null, dwa wiersze
  bez ID, podwójne kliknięcie, ponowienie po błędzie oraz 401, 404 i 422.
- Replay tej samej propozycji, dwie generacje z tym samym kandydatem,
  spóźniona odpowiedź po zmianie żartu, obsługa klawiatury i regresja
  zapisu do Banku. Sprawdzić układ w przeglądarce przy szerokości 360 px.

## Blokada
