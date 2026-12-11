# Entry points for the platform, identical on Linux, macOS and Windows.
#
# On Windows either use `make` from Git Bash / WSL, or run the command each
# target wraps directly: the targets are one-liners on purpose, and the README
# quick start lists the PowerShell equivalents.
#
# Overridable variables:
#   DB_URL, DB_USERNAME, DB_PASSWORD  connection used by the import target
#   DATA  prepared CSV directory (default data/processed)
#   OUT   model artifact written by the train target

MVNW ?= ./mvnw
DATA ?= data/processed
OUT  ?= $(DATA)/ache-baseline-model.json
PSQL ?= psql

.DEFAULT_GOAL := help
.PHONY: help up down test test-backend test-frontend train fetch-chembl import lint

help: ## Show the available targets
	@grep -hE '^[a-z-]+:.*?## ' $(MAKEFILE_LIST) \
		| awk 'BEGIN{FS=":.*?## "}{printf "  %-14s %s\n", $$1, $$2}'

up: ## Build and start the whole stack, waiting until every service is healthy
	docker compose up --build --wait

down: ## Stop the stack and keep the database volume
	docker compose down

test: test-backend test-frontend ## Run every test suite

test-backend: ## Backend tests; the Postgres migration test needs Docker and is skipped without it
	$(MVNW) -B verify

test-frontend: ## Frontend build and unit tests
	cd frontend && npm ci && npm run build && npm test -- --watch=false

train: ## Train the AChE baseline into $(OUT); no Docker needed
	$(MVNW) -q compile exec:java -Dache.data="$(DATA)" -Dache.out="$(OUT)"

fetch-chembl: ## Refresh $(DATA)/chembl-ache.csv from the ChEMBL API (needs network)
	$(MVNW) -q compile exec:java@fetch-chembl -Dache.data="$(DATA)"

import: ## Load prepared IMPPAT CSVs into the database (set DB_* first)
	$(PSQL) "$${DB_URL_PSQL:-postgresql://$${DB_USERNAME:-postgres}@localhost:5432/medicine_platform}" \
		-v ON_ERROR_STOP=1 -f scripts/import-imppat.sql

lint: ## Check formatting and encoding hygiene
	cd frontend && npx --yes prettier@3.8.1 --check "src/**/*.{ts,html,scss,json}"
	sh scripts/check-encoding.sh
