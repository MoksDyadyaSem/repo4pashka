# Каталог фильмов

Учебный проект для проверки таймаутов, ретраев и идемпотентности. BFF принимает запросы браузера, каталог хранит фильмы и режиссёров в PostgreSQL, сервис рекомендаций возвращает демонстрационный список похожих фильмов.

## Запуск на macOS

Нужны Docker Desktop, JDK 21, Bash, `curl` и `jq`. Выполняйте команды из корня проекта. Если терминал открыт в zsh, запустите `bash`. Если `jq` отсутствует, его можно установить через `brew install jq`.

```bash
export JAVA_HOME="$(/usr/libexec/java_home -v 21)"
docker compose up -d
docker compose ps
./mvnw -DskipTests package
```

Проверьте готовность Keycloak и TCP-прокси:

```bash
curl -fsS http://localhost:8085/realms/course/.well-known/openid-configuration
curl -fsS -A sop-lab09 http://localhost:8474/proxies/recommendation
```

Запустите по одной команде в трёх терминалах. Если терминал по умолчанию выбирает другую версию Java, повторите в нём `export JAVA_HOME` из первого блока.

```bash
./mvnw -pl recommendation-service spring-boot:run
```

```bash
./mvnw -pl library-service spring-boot:run
```

```bash
./mvnw -pl gateway-service spring-boot:run
```

При первом запуске каталога Flyway применит V5. Старые записи каталога и сохранённые результаты идемпотентных запросов перейдут в новую схему с прежними UUID. Значение ISBN перенесётся в код каталога.

## Изменение страницы без перезапуска

[DevTools](https://docs.spring.io/spring-boot/4.1/reference/using/devtools.html) и [addResources](https://docs.spring.io/spring-boot/maven-plugin/run.html) настроены для локальной разработки gateway.

Gateway подключает Spring Boot DevTools. При запуске через `./mvnw -pl gateway-service spring-boot:run` ресурсы берутся прямо из `gateway-service/src/main/resources` благодаря `addResources=true`.

Измените `static/index.html`, сохраните файл и обновите браузер. Пересборка и перезапуск gateway для HTML не нужны. Обновление браузера вручную сбрасывает временные данные текущего опыта.

Для изменения Java-кода нужен Build Project в IDE или `./mvnw -pl gateway-service compile`: DevTools увидит новые классы и перезапустит контекст. Автоматическое обновление вкладки браузера отдельно не настроено. При запуске упакованного JAR или Docker-образа этот режим разработки не используется.

## Доказательства в интерфейсе

Страница на 8088 разбита на семь тем с последовательными шагами. У каждого шага свой результат и раскрываемые запрос/ответ. В теме трассировки можно выбрать фильм, отправить GET и загрузить таблицы spans и логов без перехода в Grafana. Если Tempo или Loki ещё не получили данные, повторите кнопку доказательства через несколько секунд.

Для локального `spring-boot:run` Maven включает `app.demo.enabled=true`. Защищённые сеансом endpoints `/bff/demo/*` выполняют только фиксированные операции чтения: трасса по traceId, логи по requestId, targets/alerts Prometheus и проверка каталога без токена. Произвольный URL или LogQL от браузера не принимается. Адреса хранилищ задаются через `app.demo.tempo-url`, `app.demo.loki-url`, `app.demo.prometheus-url`. Без явного включения контроллер отсутствует, в том числе при обычном запуске JAR.

В карточке запроса кнопка «Подставить cookie в curl» получает cookie текущего сеанса через `POST /bff/demo/session-cookie` с CSRF-защитой. Ответ имеет `Cache-Control: no-store`; cookie не сохраняется в localStorage. HttpOnly остаётся включённым, а endpoint доступен только при включённом демо-режиме и после входа. Готовая команда содержит действующую cookie и позволяет выполнять запросы от вашего имени — не пересылайте её другим.

## Адреса и API

| Компонент | Адрес |
| --- | --- |
| Веб-клиент и BFF | [localhost:8088](http://localhost:8088), вход в Keycloak под `editor` / `editor` |
| Каталог и рекомендации | `localhost:8080` и `localhost:8083` |
| Toxiproxy | `localhost:8666`, API на `localhost:8474` |
| Метрики каталога, рекомендаций и BFF | `localhost:9080`, `localhost:9083` и `localhost:9088` по пути `/actuator/prometheus` |
| Grafana | [localhost:3000](http://localhost:3000), `admin` / `admin-dev-only` |
| Prometheus и Alertmanager | `localhost:9090` и `localhost:9093` |
| Tempo и Loki | `localhost:3200` и `localhost:3100` |

| Запрос через BFF | Назначение |
| --- | --- |
| `GET /api/directors`, `POST /api/directors` | Список режиссёров и создание по полю `name` |
| `GET /api/films`, `POST /api/films` | Список и создание фильма. Поля запроса — `title`, `catalogCode`, `directorId`, `releaseYear` |
| `GET /api/films/{id}` | Карточка фильма |
| `GET /api/films/{id}/recommendation` | Демонстрационные рекомендации по фильму |
| `POST /api/directors/idempotent` | Создание режиссёра с заголовком `Idempotency-Key` в формате UUID |

## Проверка готовности

```bash
for url in \
  http://localhost:{8080,8083,8088}/{livez,readyz} \
  http://localhost:{9080,9083,9088}/actuator/prometheus \
  http://localhost:{9090,9093}/-/ready \
  http://localhost:{3100,3200}/ready \
  http://localhost:3000/api/health
do
  curl -sS -o /dev/null --max-time 10 -w "%{http_code} $url\n" "$url"
done
```

Все строки должны вернуть `200`. Если Tempo или Loki отвечает `503`, подождите 15–20 секунд и повторите блок.

## Вход через BFF и выбор фильма

Выполните этот блок один раз в отдельном сеансе Bash. Следующие блоки используют те же переменные и cookie. При выходе из Bash временные файлы удалятся.

```bash
LAB_GATEWAY=http://localhost:8088
LAB_ISSUER=http://localhost:8085/realms/course
LAB_RECOMMENDATION=http://localhost:8083
LAB_PROXY=http://localhost:8474/proxies/recommendation
LAB_TEMPO=http://localhost:3200
LAB_PROMETHEUS=http://localhost:9090
LAB_TMP=$(mktemp -d "${TMPDIR:-/tmp}/film-lab.XXXXXXXX")
trap 'rm -f "$LAB_TMP"/{cookies,body,headers}; rmdir "$LAB_TMP"' EXIT

lab_api() {
  curl -fsS -b "$LAB_TMP/cookies" -c "$LAB_TMP/cookies" "$@"
}

lab_call() {
  curl -sS --max-time 10 -b "$LAB_TMP/cookies" -c "$LAB_TMP/cookies" \
    -D "$LAB_TMP/headers" -o "$LAB_TMP/body" -w '%{http_code}' "$@"
}

lab_login() {
  local page login_action csrf director_id film
  page=$(curl -fsSL -c "$LAB_TMP/cookies" -b "$LAB_TMP/cookies" \
    "$LAB_GATEWAY/oauth2/authorization/keycloak") || return
  login_action=$(printf '%s\n' "$page" |
    sed -n 's/.*<form id="kc-form-login"[^>]*action="\([^"]*\)".*/\1/p' |
    sed 's/\&amp;/\&/g')
  case "$login_action" in
    http://localhost:8085/realms/course/login-actions/*) ;;
    *) printf '%s\n' 'Форма входа Keycloak не найдена.' >&2; return 1 ;;
  esac
  curl -fsSL -c "$LAB_TMP/cookies" -b "$LAB_TMP/cookies" \
    --data-urlencode 'username=editor' --data-urlencode 'password=editor' \
    "$login_action" > /dev/null || return
  lab_api "$LAB_GATEWAY/bff/me" | jq -e 'select(.name == "editor")' || return

  csrf=$(lab_api "$LAB_GATEWAY/bff/csrf") || return
  LAB_CSRF="$(jq -er .headerName <<< "$csrf"): $(jq -er .token <<< "$csrf")"
  film=$(lab_api "$LAB_GATEWAY/api/films" | jq '.[0]') || return
  if [ "$film" = null ]; then
    director_id=$(lab_api -H "$LAB_CSRF" -H 'Content-Type: application/json' \
      -d '{"name":"Дени Вильнёв"}' "$LAB_GATEWAY/api/directors" | jq -er .id) || return
    film=$(jq -nc --arg id "$director_id" \
      '{title:"Прибытие", catalogCode:"ARRIVAL-2016", directorId:$id, releaseYear:2016}' |
      lab_api -H "$LAB_CSRF" -H 'Content-Type: application/json' --data-binary @- \
        "$LAB_GATEWAY/api/films") || return
  fi
  LAB_FILM_ID=$(jq -er .id <<< "$film") || return
  jq . <<< "$film"
}

lab_login
```

## Рекомендации и трассировка

```bash
lab_recommend() {
  LAB_REQUEST_ID=$(uuidgen | tr '[:upper:]' '[:lower:]')
  LAB_TRACE_ID=$(uuidgen | tr -d '-' | tr '[:upper:]' '[:lower:]')
  LAB_STATUS=$(lab_call -H "X-Request-ID: $LAB_REQUEST_ID" \
    -H "traceparent: 00-$LAB_TRACE_ID-00f067aa0ba902b7-01" \
    "$LAB_GATEWAY/api/films/${1:-$LAB_FILM_ID}/recommendation") || return
  printf 'HTTP %s\nRequest ID %s\nTrace ID %s\n' "$LAB_STATUS" "$LAB_REQUEST_ID" "$LAB_TRACE_ID"
  jq . "$LAB_TMP/body"
}

lab_spans() {
  local attempt spans
  for attempt in {1..15}; do
    if spans=$(curl -fsS --max-time 5 -H 'Accept: application/json' \
      "$LAB_TEMPO/api/traces/$1" 2>/dev/null |
      jq '[ (.batches // [])[], (.resourceSpans // [])[] |
        (.resource.attributes[] | select(.key == "service.name").value.stringValue) as $service |
        ((.scopeSpans // [])[], (.instrumentationLibrarySpans // [])[]).spans[] |
        select(.name | test("^http "; "i")) | . + {service:$service} ]') &&
      jq -e "$2" <<< "$spans" > /dev/null
    then
      printf '%s\n' "$spans"
      return
    fi
    sleep 2
  done
  printf 'Tempo не вернул нужные spans для %s\n' "$1" >&2
  return 1
}

lab_recommend && [ "$LAB_STATUS" = 200 ] &&
  jq -e --arg film "$LAB_FILM_ID" '.filmId == $film' "$LAB_TMP/body" &&
  lab_spans "$LAB_TRACE_ID" 'length >= 5' |
    jq -e 'length == 5 and (map(.service) | unique) ==
      ["gateway-service","library-service","recommendation-service"]'

grep -F "$LAB_REQUEST_ID" runtime-logs/{gateway,library,recommendation}-service.log
```

## Идемпотентность

Первый запрос и его повтор возвращают `201` и одинаковое тело. Заголовок `Idempotency-Replayed` на повторе равен `true`. Тот же ключ с другим именем даёт `422`.

```bash
(
  set -e
  key=$(uuidgen | tr '[:upper:]' '[:lower:]')
  name="Режиссёр $key"
  endpoint="$LAB_GATEWAY/api/directors/idempotent"
  body=$(jq -nc --arg name "$name" '{name:$name}')

  [ "$(lab_call -H "$LAB_CSRF" -H "Idempotency-Key: $key" \
    -H 'Content-Type: application/json' -d "$body" "$endpoint")" = 201 ]
  first=$(jq -cS . "$LAB_TMP/body")

  [ "$(lab_call -H "$LAB_CSRF" -H "Idempotency-Key: $key" \
    -H 'Content-Type: application/json' -d "$body" "$endpoint")" = 201 ]
  [ "$(jq -cS . "$LAB_TMP/body")" = "$first" ]
  grep -iq '^Idempotency-Replayed: true' "$LAB_TMP/headers"

  [ "$(lab_call -H "$LAB_CSRF" -H "Idempotency-Key: $key" \
    -H 'Content-Type: application/json' -d '{"name":"Другое имя"}' "$endpoint")" = 422 ]
  [ "$(lab_call -H "$LAB_CSRF" -H 'Content-Type: application/json' \
    -d "$body" "$endpoint")" = 400 ]
  [ "$(lab_call -H "$LAB_CSRF" -H 'Idempotency-Key: bad-key' \
    -H 'Content-Type: application/json' -d "$body" "$endpoint")" = 400 ]
  [ "$(lab_call -H "Idempotency-Key: $key" -H 'Content-Type: application/json' \
    -d "$body" "$endpoint")" = 403 ]
  lab_api "$LAB_GATEWAY/api/directors" |
    jq -e --arg name "$name" '[.[] | select(.name == $name)] | length == 1'
)
```

## Таймауты и ретраи

Проверка меняет только учебный прокси рекомендаций. После выхода из блока прокси восстанавливается, временная задержка удаляется.

```bash
lab_proxy() {
  local path=$1
  shift
  curl -fsS -A sop-lab09 "$@" "$LAB_PROXY$path"
}

lab_proxy_mode() {
  local mode=$1 proxy payload
  proxy=$(lab_proxy "") || return
  jq -e '.upstream == "host.docker.internal:8083" and
    (.listen == "0.0.0.0:8666" or .listen == "[::]:8666")' <<< "$proxy" > /dev/null || return
  if jq -e 'any(.toxics[]; .name == "course-lab09-latency")' <<< "$proxy" > /dev/null; then
    lab_proxy /toxics/course-lab09-latency -X DELETE > /dev/null || return
  fi
  payload=$(jq -c --arg mode "$mode" \
    '{name,listen,upstream,enabled:($mode != "DISCONNECT")}' <<< "$proxy")
  lab_proxy "" -H 'Content-Type: application/json' -d "$payload" > /dev/null || return
  if [ "$mode" = LATENCY ]; then
    lab_proxy /toxics -H 'Content-Type: application/json' -d \
      '{"name":"course-lab09-latency","type":"latency","stream":"downstream","toxicity":1,"attributes":{"latency":1300,"jitter":100}}' > /dev/null
  fi
}

lab_attempts() {
  grep -F "$LAB_REQUEST_ID" runtime-logs/library-service.log |
    jq -se --argjson expected "$1" '[.[] | select(.event == "recommendation.attempt")] |
      length == $expected'
}

(
  set -e -o pipefail
  lab_proxy "" | jq -e 'all(.toxics[]; .name == "course-lab09-latency")' > /dev/null
  trap 'lab_proxy_mode NORMAL' EXIT

  lab_proxy_mode NORMAL
  lab_recommend && [ "$LAB_STATUS" = 200 ] && lab_attempts 1 || exit 1
  lab_proxy_mode LATENCY
  lab_recommend && [ "$LAB_STATUS" = 504 ] && lab_attempts 2 || exit 1
  lab_spans "$LAB_TRACE_ID" '[.[] | select(.service == "library-service" and
    .kind == "SPAN_KIND_CLIENT" and .status.code == "STATUS_CODE_ERROR")] | length == 2' |
    jq -r '.[] | select(.service == "library-service" and .kind == "SPAN_KIND_CLIENT") |
      [.spanId, .status.code] | @tsv'

  lab_proxy_mode DISCONNECT
  lab_recommend && [ "$LAB_STATUS" = 502 ] && lab_attempts 2 || exit 1
  lab_proxy_mode NORMAL
  lab_recommend && [ "$LAB_STATUS" = 200 ] && lab_attempts 1 || exit 1
)
```

Для ручного восстановления из того же сеанса Bash:

```bash
lab_proxy_mode NORMAL
lab_recommend
```

## Метрики, логи и алерты

Сначала выполните блок с рекомендациями и трассировкой, чтобы получить свежие `LAB_REQUEST_ID` и `LAB_TRACE_ID`. Prometheus и Loki могут показать данные с задержкой в несколько секунд.

```bash
curl -fsS "$LAB_PROMETHEUS/api/v1/targets" |
  jq -e '[.data.activeTargets[] | select(.health == "up") | .labels.job] | length == 3'

curl -fsSG "$LAB_PROMETHEUS/api/v1/query" \
  --data-urlencode 'query=recommendation_requests_total{result="success"}' |
  jq -e '.data.result | select(length > 0)'

curl -fsSG "$LAB_PROMETHEUS/api/v1/query_exemplars" --data-urlencode \
  'query=http_server_requests_seconds_bucket{job="recommendation-service",uri="/internal/recommendations/{filmId}"}' |
  jq -er '[.data[].exemplars[] | select(.labels.trace_id)] | max_by(.timestamp).labels.trace_id'

(
  set -o pipefail
  for attempt in {1..12}; do
    if curl -fsSG http://localhost:3100/loki/api/v1/query_range \
      --data-urlencode "query={job=\"course-apps\"} | json | requestId=\"$LAB_REQUEST_ID\" | traceId=\"$LAB_TRACE_ID\"" |
      jq -e '[.data.result[].stream.service] | unique | select(length == 3)'
    then
      exit 0
    fi
    sleep 2
  done
  printf '%s\n' 'Loki не получил логи всех трёх сервисов.' >&2
  exit 1
)

open http://localhost:3000/d/course-golden-signals
```

Для проверки алерта включите диагностический `FAIL` и подайте нагрузку. Блок ждёт срабатывания алерта, затем возвращает режим `NORMAL` и ждёт восстановления.

```bash
lab_token() {
  curl -fsS "$LAB_ISSUER/protocol/openid-connect/token" \
    --data-urlencode grant_type=client_credentials \
    --data-urlencode "client_id=course-$1-client" \
    --data-urlencode "client_secret=course-$1-secret" | jq -er .access_token
}

lab_diagnostic() {
  local token
  token=$(lab_token ops) || return
  curl -fsS -X PUT -H "Authorization: Bearer $token" \
    "$LAB_RECOMMENDATION/internal/admin/failure-mode?mode=$1&seconds=${2:-90}"
}

lab_traffic() {
  local token attempt status
  token=$(lab_token service) || return
  for ((attempt=0; attempt<$1; attempt++)); do
    status=$(curl -sS --max-time 10 -o /dev/null -w '%{http_code}' \
      -H "Authorization: Bearer $token" "$LAB_RECOMMENDATION/internal/recommendations/$(uuidgen)") || return
    printf '%s\n' "$status"
    sleep 0.1
  done
}

lab_firing() {
  curl -fsS "$LAB_PROMETHEUS/api/v1/alerts" | jq -er \
    'any(.data.alerts[]; .labels.alertname == "CourseRecommendationHighErrorRatio" and .state == "firing")'
}

(
  set -e -o pipefail
  trap 'lab_diagnostic NORMAL > /dev/null' EXIT
  lab_diagnostic FAIL 120
  for attempt in {1..14}; do
    lab_traffic 12 | sort | uniq -c
    [ "$(lab_firing)" != true ] || break
    sleep 3
  done
  [ "$(lab_firing)" = true ]

  for attempt in {1..10}; do
    if curl -fsS http://localhost:9093/api/v2/alerts | jq -e \
      '.[] | select(.labels.alertname == "CourseRecommendationHighErrorRatio")'
    then
      break
    fi
    sleep 2
  done
  [ "$attempt" -lt 10 ] || curl -fsS http://localhost:9093/api/v2/alerts | jq -e \
    'any(.[]; .labels.alertname == "CourseRecommendationHighErrorRatio")'

  lab_diagnostic NORMAL
  for attempt in {1..18}; do
    lab_traffic 5 | sort | uniq -c
    [ "$(lab_firing)" != false ] || break
    sleep 4
  done
  [ "$(lab_firing)" = false ]
)
```

## Maven и правила Prometheus

Для PostgreSQL-тестов нужен запущенный Docker Desktop. Если текущий Docker-контекст использует отдельный сокет, передайте его Testcontainers:

```bash
export DOCKER_HOST="$(docker context inspect --format '{{ .Endpoints.docker.Host }}')"
export TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock
./mvnw clean verify
./mvnw -pl library-service '-Dtest=RecommendationRetryTest,ServiceTokenClientTest' test
./mvnw -pl library-service '-Dtest=DirectorIdempotencyIntegrationTest,SchemaMigrationTest' test
docker compose exec -T -w /etc/prometheus prometheus promtool test rules rules-test.yml
```

## Остановка стенда

Завершите три процесса Maven через Ctrl+C, затем выполните:

```bash
docker compose down
```

## Бюджет и гарантии

| Граница | Значение |
| --- | ---: |
| gateway connect / response | 500 мс / 4 с |
| token endpoint connect / read | 200 мс / 500 мс, отдельно от retry |
| recommendation connect / read | 200 мс / 800 мс |
| локальный бюджет повторов / резерв | 2600 мс / 100 мс |
| попытки | максимум 2, включая исходную |
| первая пауза | около 75–225 мс |

Допуск двух попыток: `2 × (200 + 800) + 225 + 100 = 2325 мс < 2600`. Холодный токен получает отдельный допуск 700 мс, остаётся локальный запас до 4 с. Перед каждой попыткой каталог проверяет оставшееся время. Потеря HTTP-ответа всё ещё допускает, что удалённая операция уже завершилась.

Повтор разрешён только для GET рекомендаций и выбранных причин: тайм-аут, отказ/сброс соединения, 429/502/503/504. 400/401/403/404/409/422 и не объявленный временным 500 не повторяются. Retry-After поддерживает секунды и HTTP-date; если ожидание не помещается, новая попытка не начинается. Авторизация сервиса выполняется до retry и не повторяется вместе с бизнес-вызовом.

