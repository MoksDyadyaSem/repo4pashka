# Curl-команды для демонстрации лабораторных

Выполняйте блоки по порядку в одном Bash-терминале. Начните с перехода в проект и проверки готовности. Три Java-сервиса должны быть запущены по инструкции README.

```bash
cd /Users/makarenkom/IdeaProjects/08-timeouts-retry-idempotency
bash
for port in 8080 8083 8088; do
  curl -fsS "http://localhost:$port/readyz" || break
done
```

Сеансы и заголовки создаются в /tmp/film-role-demo. Обновляйте сервисные токены перед демонстрацией, они живут около пяти минут:

```bash
bash scripts/prepare-role-demo.sh
```

Команды ниже содержат полные адреса и пути. Cookie и Bearer читаются curl из файлов.

## Читатель

Чтение — 200. Создание с корректным CSRF — 403.

```bash
curl -i -b /tmp/film-role-demo/student.cookies http://localhost:8088/api/films
curl -i -b /tmp/film-role-demo/student.cookies   -H @/tmp/film-role-demo/student.headers   -H 'Content-Type: application/json'   -d '{"name":"Reader cannot create"}' http://localhost:8088/api/directors
```

## Редактор

Чтение — 200. Создание с CSRF — 201. Создание без CSRF — 403.

```bash
curl -i -b /tmp/film-role-demo/editor.cookies http://localhost:8088/api/films
curl -i -b /tmp/film-role-demo/editor.cookies   -H @/tmp/film-role-demo/editor.headers   -H 'Content-Type: application/json'   -d '{"name":"Role Demo Director"}' http://localhost:8088/api/directors
curl -i -b /tmp/film-role-demo/editor.cookies   -H 'Content-Type: application/json'   -d '{"name":"Without CSRF"}' http://localhost:8088/api/directors
```

## Идемпотентность редактора

Выполните команду дважды. Оба ответа 201, одинаковый UUID, на повторе Idempotency-Replayed: true. Блок генерирует новый UUID, отправляет два одинаковых запроса, затем другое тело (422) и проверяет одну запись в обеих таблицах.

```bash
idempotency_key=$(uuidgen | tr '[:upper:]' '[:lower:]')
for attempt in 1 2; do
  curl -i -b /tmp/film-role-demo/editor.cookies \
    -H @/tmp/film-role-demo/editor.headers \
    -H 'Content-Type: application/json' -H "Idempotency-Key: $idempotency_key" \
    -d '{"name":"Демо идемпотентности"}' http://localhost:8088/api/directors/idempotent
done
curl -i -b /tmp/film-role-demo/editor.cookies \
  -H @/tmp/film-role-demo/editor.headers \
  -H 'Content-Type: application/json' -H "Idempotency-Key: $idempotency_key" \
  -d '{"name":"Другое имя"}' http://localhost:8088/api/directors/idempotent
docker compose exec -T postgres psql -U course -d library -v operation_key="$idempotency_key" <<'SQL'
SELECT count(*) AS key_rows FROM director_idempotency WHERE operation_key = :'operation_key'::uuid;
SELECT count(*) AS director_rows FROM directors
WHERE id = (SELECT director_id FROM director_idempotency WHERE operation_key = :'operation_key'::uuid);
SQL
```

## Сервис и оператор

Сервис может получить рекомендации (200), но не операторскую диагностику (403). Оператор может получить диагностику (200), но не рекомендации (403).

```bash
curl -i -H @/tmp/film-role-demo/service.headers   http://localhost:8083/internal/recommendations/22222222-2222-4222-8222-222222222222
curl -i -H @/tmp/film-role-demo/service.headers http://localhost:8083/internal/admin/info
curl -i -H @/tmp/film-role-demo/ops.headers http://localhost:8083/internal/admin/info
curl -i -H @/tmp/film-role-demo/ops.headers   http://localhost:8083/internal/recommendations/22222222-2222-4222-8222-222222222222
```

## Отсутствующий токен и чужая аудитория

Оба запроса дают 401.

```bash
curl -i http://localhost:8083/internal/recommendations/22222222-2222-4222-8222-222222222222
curl -i -H @/tmp/film-role-demo/other.headers   http://localhost:8083/internal/recommendations/22222222-2222-4222-8222-222222222222
```

Файлы /tmp/film-role-demo содержат действующие данные авторизации. Доступ к каталогу разрешён только текущему пользователю ОС. При завершении демонстрации удалите этот каталог.

## Хранение и миграции — работа 1

```bash
docker compose exec -T postgres psql -U course -d library -c 'SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank;'
docker compose exec -T postgres psql -U course -d library -c 'SELECT f.id,f.title,d.name,f.release_year FROM films f JOIN directors d ON d.id=f.director_id ORDER BY f.title;'
```

## BFF и Redis — работа 5

```bash
curl -i http://localhost:8080/api/films
curl -i http://localhost:8088/api/films
curl -i -b /tmp/film-role-demo/editor.cookies http://localhost:8088/bff/me
docker compose exec -T redis redis-cli --scan --pattern 'course:gateway:sessions:*'
```

Ожидаются 401 для прямого каталога, 302 для BFF без cookie и 200 для пользователя с сеансом.

## Рекомендации, логи и трасса — работа 6

UUID соответствует фильму «Начало». Request ID и Trace ID генерируются в этом блоке перед использованием.

```bash
request_id=$(uuidgen | tr '[:upper:]' '[:lower:]')
trace_id=$(uuidgen | tr -d '-' | tr '[:upper:]' '[:lower:]')
curl -i -b /tmp/film-role-demo/editor.cookies   -H "X-Request-ID: $request_id"   -H "traceparent: 00-$trace_id-00f067aa0ba902b7-01"   http://localhost:8088/api/films/c5f8722c-c760-49c9-98b4-701e07c689d3/recommendation
grep -F "$request_id" runtime-logs/{gateway,library,recommendation}-service.log
for attempt in {1..15}; do
  if curl -fsS -H 'Accept: application/json' "http://localhost:3200/api/traces/$trace_id" 2>/dev/null; then
    break
  fi
  sleep 2
done
```

Блок ждёт экспорт трассы до 30 секунд.

## Наблюдаемость — работа 7

```bash
curl -fsS http://localhost:9090/api/v1/targets | jq '.data.activeTargets[] | {job:.labels.job,health}'
curl -fsS http://localhost:9083/actuator/prometheus | sed -n '1,30p'
curl -fsSG http://localhost:9090/api/v1/query --data-urlencode 'query=recommendation_requests_total' | jq .
curl -fsS http://localhost:9090/api/v1/alerts | jq .
curl -fsS http://localhost:9093/api/v2/alerts | jq .
curl -fsSG http://localhost:3100/loki/api/v1/query_range   --data-urlencode "query={job=\"course-apps\"} | json | requestId=\"$request_id\"" | jq .
```

Включение HTTP 503 на 120 секунд:

```bash
curl -i -X PUT -H @/tmp/film-role-demo/ops.headers   'http://localhost:8083/internal/admin/failure-mode?mode=FAIL&seconds=120'
for attempt in {1..180}; do
  curl -sS -o /dev/null -w '%{http_code}\n' -H @/tmp/film-role-demo/service.headers     http://localhost:8083/internal/recommendations/22222222-2222-4222-8222-222222222222
  sleep 0.3
done
curl -fsS http://localhost:9090/api/v1/alerts | jq .
curl -fsS http://localhost:9093/api/v2/alerts | jq .
curl -i -X PUT -H @/tmp/film-role-demo/ops.headers   'http://localhost:8083/internal/admin/failure-mode?mode=NORMAL&seconds=90'
```

Алерт требует 20 секунд выдержки. После восстановления ошибки остаются в минутном окне некоторое время. При 401 обновите токены командой подготовки в начале файла.

## Сетевая задержка и ретраи — работа 8

Выполняйте на локальном учебном стенде. Блок сбрасывает только собственную задержку при выходе. Если terminal принудительно закрыт, используйте команду ручного восстановления ниже.

```bash
(
  set -e
  trap 'curl -fsS -A sop-lab09 -X DELETE http://localhost:8474/proxies/recommendation/toxics/course-lab09-latency > /dev/null' EXIT
  curl -fsS -A sop-lab09 -H 'Content-Type: application/json'     -d '{"name":"course-lab09-latency","type":"latency","stream":"downstream","toxicity":1,"attributes":{"latency":1300,"jitter":100}}'     http://localhost:8474/proxies/recommendation/toxics
  slow_request=$(uuidgen | tr '[:upper:]' '[:lower:]')
  curl -sS -i -b /tmp/film-role-demo/editor.cookies -H "X-Request-ID: $slow_request"     http://localhost:8088/api/films/c5f8722c-c760-49c9-98b4-701e07c689d3/recommendation
  grep -F "$slow_request" runtime-logs/library-service.log |
    jq -c 'select(.event == "recommendation.attempt" or .event == "recommendation.retry") | {event,attempt,delayMs}'
)
```

Ожидается 504, попытка 1, пауза и попытка 2. Отключение соединения с восстановлением:

```bash
(
  set -e
  trap 'curl -fsS -A sop-lab09 -H "Content-Type: application/json" -d "{\"enabled\":true}" http://localhost:8474/proxies/recommendation > /dev/null' EXIT
  curl -fsS -A sop-lab09 -H 'Content-Type: application/json' -d '{"enabled":false}'     http://localhost:8474/proxies/recommendation
  curl -i -b /tmp/film-role-demo/editor.cookies     http://localhost:8088/api/films/c5f8722c-c760-49c9-98b4-701e07c689d3/recommendation
)
curl -i -b /tmp/film-role-demo/editor.cookies   http://localhost:8088/api/films/c5f8722c-c760-49c9-98b4-701e07c689d3/recommendation
```

Ожидаются 502 во время отключения и 200 после восстановления.

Ручное восстановление:

```bash
curl -i -A sop-lab09 -X DELETE http://localhost:8474/proxies/recommendation/toxics/course-lab09-latency
curl -i -A sop-lab09 -H 'Content-Type: application/json' -d '{"enabled":true}' http://localhost:8474/proxies/recommendation
```

При удалении уже отсутствующего toxic ответ 404 допустим.

## Адреса и учётные данные

| Ресурс | Адрес | Логин | Пароль |
| --- | --- | --- | --- |
| Приложение, редактор | http://localhost:8088 | editor | editor |
| Приложение, читатель | http://localhost:8088 | student | student |
| Grafana | http://localhost:3000 | admin | admin-dev-only |
| Keycloak Admin | http://localhost:8085/admin | admin | admin-dev-only |
| Prometheus | http://localhost:9090 | Без входа | — |
| Prometheus Targets | http://localhost:9090/targets | Без входа | — |
| Prometheus Alerts | http://localhost:9090/alerts | Без входа | — |
| Alertmanager | http://localhost:9093 | Без входа | — |
| Tempo API | http://localhost:3200 | Без входа | — |
| Loki API | http://localhost:3100 | Без входа | — |
| PostgreSQL | localhost:5432, база library | course | course-dev-only |
| Redis | localhost:6379 | Без входа | — |

Tempo и Loki открываются в Grafana Explore http://localhost:3000/explore. Golden Signals — http://localhost:3000/d/course-golden-signals. Retry Budget — http://localhost:3000/d/course-retry-budget. Учётные данные PostgreSQL указаны для настроек по умолчанию.
