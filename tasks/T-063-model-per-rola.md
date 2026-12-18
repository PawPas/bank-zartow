---
id: T-063
epic: E-MP
title: Dostawca i model per rola w konfiguracji
status: done
depends_on: [T-062]
manual_review: false
---

## Cel
Każdą rolę trzeba móc przypiąć do innego dostawcy i modelu bez zmiany kodu.

## Zakres
- `app.post.roles.<rola>.{provider,model,timeout}` zastępuje `model` i `writerModel` z `AnthropicProperties`.
- Fabryka portów wybiera adapter po nazwie dostawcy.
- Aktualizacja `.env.example` i `docs/DEPLOY.md`.

## Poza zakresem
- Nowe adaptery dostawców.
- Automatyczny fallback między dostawcami.

## Kryteria akceptacji
- [ ] konfiguracja domyślna odtwarza dzisiejsze modele i timeouty wszystkich ról
- [ ] nieznany dostawca albo brak modelu dla włączonej roli zatrzymuje start aplikacji
- [ ] tryb mock (bez klucza) działa jak dotąd

## Testy
Testy wiązania konfiguracji, test startu z błędną konfiguracją, `PostConfigurationTest` zaktualizowany.

## Blokada
