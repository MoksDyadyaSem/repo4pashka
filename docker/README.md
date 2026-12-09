# Сборка Java-сервисов по этапам

Все команды выполняются из корня проекта. Контекст сборки — последняя точка в команде. Он нужен для родительского `pom.xml` и файлов выбранного сервиса. Java и Maven на компьютере не нужны, сборка идёт внутри Docker.

| Этап | Файл | Что меняется |
| --- | --- | --- |
| 1 | `1-default.dockerfile` | Одна стадия: Maven, JDK, исходники и кеш зависимостей остаются в образе. Любая правка контекста сбрасывает слой сборки |
| 2 | `2-multistage.dockerfile` | Сборка отдельно, в итоговом образе только JRE и JAR. Сборка ещё копирует весь контекст |
| 3 | `3-miltistage-cached.dockerfile` | POM-файлы копируются раньше исходников. Зависимости загружаются отдельным слоем; копируется код только выбранного сервиса |

Варианты независимы: предыдущие собирать необязательно. Это последовательность изменений для Java; пустой `scratch` из Go-примера не содержит JVM.

## Собрать один сервис всеми способами

```bash
docker build -f docker/1-default.dockerfile --build-arg SERVICE=library-service -t library-service:v1 .
docker build -f docker/2-multistage.dockerfile --build-arg SERVICE=library-service -t library-service:v2 .
docker build -f docker/3-miltistage-cached.dockerfile --build-arg SERVICE=library-service -t library-service:v3 .
```

Для другого сервиса поменяйте `SERVICE` и имя образа на `gateway-service` или `recommendation-service`.

## Собрать все три сервиса выбранным способом

```bash
for service in gateway-service library-service recommendation-service; do
  docker build -f docker/3-miltistage-cached.dockerfile \
    --build-arg SERVICE="$service" -t "$service:v3" .
done
```

На этапе 3 изменение исходников одного сервиса не меняет входные файлы сборки других. Изменение родительского POM-файла или POM-файла выбранного сервиса сбрасывает слой зависимостей. Общего Java-модуля сейчас нет.

`dependency:go-offline` прогревает Maven-кеш. Финальный `package` не работает в offline-режиме: если плагину потребуются дополнительные артефакты, Maven сможет их загрузить.

## Посмотреть слои и кеш

```bash
docker image ls library-service
docker history library-service:v1
docker history library-service:v3
docker build --no-cache --progress=plain -f docker/3-miltistage-cached.dockerfile -t library-service:v3 .
docker build --progress=plain -f docker/3-miltistage-cached.dockerfile -t library-service:v3 .
```

Параметр `SERVICE` по умолчанию равен `library-service`. `--no-cache` отключает кеш шагов сборки; базовые образы могут уже находиться локально.

Корневая `.dockerignore` исключает локальные JAR, логи, настройки IDE, Markdown и `.env`. Для эксперимента с README временно уберите `**/*.md`, используйте этап 2, затем верните исключение.

## Границы этих файлов

Это файлы сборки, они не переносят Java-сервисы в существующий Compose. Запуск требует адресов PostgreSQL, Redis, Keycloak и соседних сервисов через переменные окружения. Значение `localhost` внутри контейнера обозначает сам контейнер.

Тесты при сборке пропущены через `-DskipTests`: PostgreSQL-тестам нужен Testcontainers. Их запускают отдельно перед сборкой образов.

Существующие учебные пароли и client-secret пока сохраняются в JAR. Полное выполнение задания по безопасности потребует изменения конфигурации приложения.

Теги базовых образов могут обновляться. Для воспроизводимых сравнений зафиксируйте использованные digest.

## Что означают команды

- `ARG SERVICE=library-service` — какой сервис собираем. По умолчанию каталог фильмов.
- `WORKDIR /build` — рабочая папка внутри образа.
- `COPY` — копирование файлов с компьютера в образ.
- `mvn -f ${SERVICE}/pom.xml` — запуск Maven для выбранного сервиса. Родительский `pom.xml` Maven находит на уровень выше.
- `-DskipTests package` — собрать JAR без запуска тестов.
- `RUN cp ... /app.jar` — дать собранному JAR простое имя, не зависящее от версии проекта.
- `FROM ... AS builder` — назвать стадию сборки, чтобы забрать из неё готовый JAR.
- `COPY --from=builder` — скопировать JAR из стадии сборки в образ для запуска.
- `ENTRYPOINT` — команда запуска приложения.

В третьем варианте сначала копируются два `pom.xml` и скачиваются зависимости. Затем копируются исходники и собирается приложение. При изменении только исходников Docker повторно использует слой с зависимостями.
