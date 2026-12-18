.PHONY: run test-fast test smoke eval

# Local run: build the production image and start it together with PostgreSQL via
# Docker Compose. Only Docker is required on the host; the frontend and backend
# are built inside the image. Datasource credentials and ports come from the
# local .env (see .env.example).
run:
	docker compose up --build

# Unit tests only (*Test, frontend unit tests). No Docker required.
test-fast:
	cd backend && ./mvnw -B test
	cd frontend && npm ci && npm run test

# Full suite: frontend unit tests and production build first (so the backend can
# bundle it as static resources), then backend unit plus integration tests (*IT),
# then the production-image smoke test (builds the image, runs the container
# against an ephemeral PostgreSQL, checks the healthcheck and image contents).
test:
	cd frontend && npm ci && npm run test && npm run build
	cd backend && ./mvnw -B verify
	./scripts/smoke.sh

# Build the Docker image and smoke-test the production container end to end.
smoke:
	./scripts/smoke.sh

# Judge-agreement evaluation: runs CriticRole on the owner's resolved arena comparisons
# and reports how often the critic agrees with the owner's vote.
# NOT part of make test / make test-fast / CI.
# Requires: ANTHROPIC_API_KEY, SPRING_DATASOURCE_URL (and credentials), OWNER, MODE, SCOPE.
# Usage: make eval OWNER=user@example.com MODE=ARENA_PUNCHLINES SCOPE=global
eval:
	@if [ -z "$$ANTHROPIC_API_KEY" ]; then \
		echo "ERROR: ANTHROPIC_API_KEY nie jest ustawiony. Wyeksportuj go przed uruchomieniem 'make eval'."; \
		exit 1; \
	fi
	cd backend && EVAL_OWNER="$(OWNER)" EVAL_MODE="$(MODE)" EVAL_SCOPE="$(SCOPE)" \
		./mvnw -q -B spring-boot:run -Dspring-boot.run.profiles=eval
