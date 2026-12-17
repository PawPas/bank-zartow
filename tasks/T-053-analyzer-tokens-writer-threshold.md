---
status: done
---

# T-053: Podniesienie limitu tokenów Analyzera + zniesienie progu selfScore Writera

## Kontekst
Diagnoza na żywo (ręczny harness uruchamiający Analyzer/Writer/Critic/Doctor z realnym
`ANTHROPIC_API_KEY` dla konkretnego żartu "Jak nazywa się dziadek który nie ma orzecha?")
ujawniła dwa niezależne problemy:

1. **Analyzer ucinał odpowiedź** (`stop_reason=max_tokens`, limit 1500) na zwykłym wstępie —
   cała analiza ginęła po cichu (pipeline kontynuował bez niej). Ten sam rodzaj incydentu, który
   wcześniej podniósł limity Critica (10000) i Doctora (14000), nigdy nie dotarł do Analyzera.
2. **Writer wygenerował 3 propozycje (selfScore 8/7/6), ale deterministyczny filtr Javy
   (`selfScore >= 7`) odrzucił 3. propozycję zanim Critic w ogóle ją zobaczył.** To właśnie był
   powód zgłoszenia "czemu zwraca tylko dwie puenty" — nie odrzucenie przez Critica (Haiku), lecz
   sztywny próg jakości w kodzie, zbędny od T-036 (Writer sam już wybiera swoje najlepsze
   pomysły, nie trzeba go filtrować drugi raz).

## Zmiany
- `JokeAnalyzerRole.MAX_TOKENS`: 1500 → 4000.
- `WriterRole.parseResponse`: usunięty próg jakości `selfScore >= 7`; zachowana wyłącznie
  walidacja zakresu zadeklarowanej skali (`1 <= selfScore <= 10`) jako ochrona przed
  zepsutą/brakującą odpowiedzią modelu, bez filtrowania po jakości.

## Kryteria akceptacji
- [x] Analyzer nie ucina się na typowych wstępach (wyższy limit)
- [x] Writer nie odrzuca własnych, samodzielnie wybranych propozycji przez wtórny próg jakości
- [x] testy zaktualizowane do nowego zachowania (`WriterRoleTest`, `JokeAnalyzerRoleTest`)
- [x] `make test` zielony
