# Valorant Tactical Hub — Monorepo Automation Makefile (AWS edition)
GRADLE_VERSION := 9.9.1

.PHONY: setup-gradle init up-db down-db test build check-cloud-env build-docker run-roster run-analytics run-rank dev-frontend dev-mock dev-api deploy-cloud cloud-ips deploy-frontend teardown-cloud clean-all

SERVICES ?= roster-service match-analytics-service rank-calculator-service
CLUSTER ?= vth-cluster
export CLUSTER

# --- Підготовка проєкту та залежностей ---
setup-gradle:
	gradle wrapper --gradle-version $(GRADLE_VERSION) --distribution-type bin
	chmod +x gradlew

init:
	./gradlew classes testClasses
	npm --prefix frontend install
	npm --prefix open-api install

# --- Локальна розробка (Завдання після Лекції 2) ---
up-db:
	docker compose up -d

down-db:
	docker compose down

test:
	./gradlew test
	npm --prefix frontend run test

build:
	./gradlew clean build
	npm --prefix frontend run test

run-roster:
	VTH_ENVIRONMENT=dev ./gradlew :roster-service:run

run-analytics:
	VTH_ENVIRONMENT=dev ./gradlew :match-analytics-service:run

run-rank:
	VTH_ENVIRONMENT=dev ./gradlew :rank-calculator-service:run

dev-frontend:
	npm --prefix frontend run dev

dev-mock:
	npm --prefix frontend run dev:mock

dev-api:
	npm --prefix open-api run dev

# --- Хмара: AWS (ECR + ECS Fargate + S3) + Neon ---
# Потрібен кореневий .env.cloud з рядками AWS_ACCOUNT_ID та AWS_REGION (eu-north-1).
LOAD_ENV = test -f .env.cloud || (echo "ERROR: .env.cloud not found." && exit 1); \
	set -a && eval "$$(tr -d '\r' < .env.cloud)" && set +a

check-cloud-env:
	@$(LOAD_ENV) && \
	test -n "$$AWS_ACCOUNT_ID" || (echo "ERROR: AWS_ACCOUNT_ID is not set in .env.cloud" && exit 1) && \
	test -n "$$AWS_REGION" || (echo "ERROR: AWS_REGION is not set in .env.cloud" && exit 1)

# Збирає образи через Jib і пушить їх в ECR (репозиторії мають вже існувати)
build-docker: check-cloud-env
	@$(LOAD_ENV) && \
	aws ecr get-login-password --region $$AWS_REGION | docker login --username AWS --password-stdin $$AWS_ACCOUNT_ID.dkr.ecr.$$AWS_REGION.amazonaws.com && \
	./gradlew jib

# Запускає (або знову вмикає) сервіси в ECS
deploy-cloud: check-cloud-env
	@$(LOAD_ENV) && \
	for svc in $(SERVICES); do \
		aws ecs update-service --cluster $(CLUSTER) --service $$svc --desired-count 1 --region $$AWS_REGION > /dev/null; \
	done && \
	echo "=== Services started. Public IPs change on every start: run 'make cloud-ips' ===" && \
	echo "=== If match-analytics-service got a new IP, update ANALYTICS_SERVICE_URL in roster-service ==="

# Показує публічні IP сервісів
cloud-ips: check-cloud-env
	@$(LOAD_ENV) && \
	for svc in $(SERVICES); do \
		echo "$$svc: $$(./scripts/aws-ip.sh $$svc)"; \
	done

# Збирає фронтенд з адресами сервісів з AWS і публікує в S3
deploy-frontend: check-cloud-env
	@$(LOAD_ENV) && \
	BUCKET=vth-frontend-$$AWS_ACCOUNT_ID && \
	ROSTER_IP=$$(./scripts/aws-ip.sh roster-service) && \
	ANALYTICS_IP=$$(./scripts/aws-ip.sh match-analytics-service) && \
	echo "=== Building frontend: roster=$$ROSTER_IP analytics=$$ANALYTICS_IP ===" && \
	VITE_ROSTER_SERVICE_URL=http://$$ROSTER_IP:8080 VITE_ANALYTICS_SERVICE_URL=http://$$ANALYTICS_IP:8080 VITE_MODE_NAME=AWS npm --prefix frontend run build:cloud && \
	(aws s3 mb s3://$$BUCKET --region $$AWS_REGION 2>/dev/null || true) && \
	aws s3api put-public-access-block --bucket $$BUCKET --public-access-block-configuration BlockPublicAcls=false,IgnorePublicAcls=false,BlockPublicPolicy=false,RestrictPublicBuckets=false && \
	aws s3 website s3://$$BUCKET --index-document index.html --error-document index.html && \
	aws s3api put-bucket-policy --bucket $$BUCKET --policy '{"Version":"2012-10-17","Statement":[{"Effect":"Allow","Principal":"*","Action":"s3:GetObject","Resource":"arn:aws:s3:::'$$BUCKET'/*"}]}' && \
	aws s3 sync frontend/dist s3://$$BUCKET --delete --region $$AWS_REGION && \
	echo "=== Frontend: http://$$BUCKET.s3-website.$$AWS_REGION.amazonaws.com ==="

# --- Cleanup (teardown) ---
# Зупиняє Fargate-завдання (витрати припиняються) і видаляє сайт з S3.
teardown-cloud: check-cloud-env
	@$(LOAD_ENV) && \
	echo "=== Stopping ECS services in $$AWS_REGION ===" && \
	for svc in $(SERVICES); do \
		aws ecs update-service --cluster $(CLUSTER) --service $$svc --desired-count 0 --region $$AWS_REGION > /dev/null 2>&1 || true; \
	done && \
	echo "=== Removing frontend bucket ===" && \
	(aws s3 rb s3://vth-frontend-$$AWS_ACCOUNT_ID --force --region $$AWS_REGION 2>/dev/null || true) && \
	echo "=== Services stopped (desired-count 0). Images kept in ECR. ==="

clean-all: teardown-cloud
	@echo "=== AWS cleanup complete. ==="