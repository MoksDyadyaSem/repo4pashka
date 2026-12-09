# Работа 8. Таймауты, повторы и идемпотентность

[Тема в LMS](https://lms.ctutp.ru/lms/courses/3clnvjvlns/learn/1-8) · [Оглавление и запуск стенда](../DEMO.md)

Сначала выполните [общую подготовку](../DEMO.md#подготовка-стенда): запустите инфраструктуру и три Java-сервиса. Все терминальные команды выполняются из корня проекта в Bash.

Войдите как editor/editor на http://localhost:8088. В Console BFF определите demo.call и demo.write из общей подготовки. Если страницу перезагрузили, повторите определения. В другой файл темы переходить не нужно.

## Подготовка данных этой темы

В Console BFF создайте тестовый фильм:

```javascript
demo.director = (await demo.write('/api/directors', {name: 'Demo Director'})).body;
demo.filmBody = {
  title: 'Demo Film', catalogCode: 'DEMO-' + crypto.randomUUID().replaceAll('-', '').slice(0, 15),
  directorId: demo.director.id, releaseYear: 2020
};
demo.film = (await demo.write('/api/films', demo.filmBody)).body;
await demo.call('/api/films/' + demo.film.id);
console.log('Сохраните UUID фильма:', demo.film.id);
```

## Контрольный запрос рекомендаций

Этот блок в Console BFF выполняйте сначала в NORMAL, затем после LATENCY или DISCONNECT и после восстановления. Каждый запуск создаёт новый requestId и traceId.

```javascript
demo.requestId = crypto.randomUUID();
demo.traceId = crypto.randomUUID().replaceAll('-', '');
await demo.call('/api/films/' + demo.film.id + '/recommendation', {
  headers: {
    'X-Request-ID': demo.requestId,
    traceparent: '00-' + demo.traceId + '-00f067aa0ba902b7-01'
  }
});
console.log('Request ID:', demo.requestId, 'Trace ID:', demo.traceId);
```

Ожидания: NORMAL → 200, LATENCY → 504, DISCONNECT → 502. Сравнивайте ответы вместе с логами, а не только по времени.

## Идемпотентность POST

### Простое объяснение

Вы нажали «создать режиссёра». Сервер сохранил запись, но ответ потерялся. Повтор обычного POST способен создать ещё одну запись.

Ключ идемпотентности обозначает одно намерение создать объект. Повторяете старое намерение — отправляете прежний ключ. Новое намерение — новый ключ. Сервер сохраняет результат первого выполнения и отдаёт его при повторе. Равенство HTTP-кодов само по себе этого не доказывает: нужно проверить UUID и число записей в базе.

### Как сделано в коде

[library-service/src/main/java/edu/rutmiit/enterprise/library/api/IdempotentDirectorController.java](../library-service/src/main/java/edu/rutmiit/enterprise/library/api/IdempotentDirectorController.java) проверяет роль, полный UUID и отдаёт `Idempotency-Replayed`. [library-service/src/main/java/edu/rutmiit/enterprise/library/service/IdempotentDirectorService.java](../library-service/src/main/java/edu/rutmiit/enterprise/library/service/IdempotentDirectorService.java):

1. Берёт проверенного пользователя из Principal, операция — `create-director-v1`.
2. Обрезает крайние пробелы имени и считает SHA-256 для сравнения тел.
3. В одной `@Transactional` пытается вставить ключ через `INSERT ... ON CONFLICT DO NOTHING`.
4. Победитель создаёт режиссёра и сохраняет снимок ответа со статусом COMPLETED.
5. Повтор возвращает сохранённый UUID и имя. Другое имя с тем же ключом — 422, истёкший ключ — 410.

Ключ уникален в сочетании «пользователь + операция + UUID», а не на всю систему. Отпечаток не является шифрованием. `@Transactional` связывает запись режиссёра и ключа: либо фиксируются обе, либо ни одна.

Ключевые строки реального кода:

```java
@Transactional(isolation = Isolation.READ_COMMITTED, timeout = 3)
public Result create(String principal, UUID key, CreateDirectorRequest request) {
```

Аннотация открывает одну транзакцию для всего метода. Внутри `INSERT ... ON CONFLICT DO NOTHING` решает, кто первый занял ключ. Затем `catalog.createDirector(...)` создаёт объект, а `UPDATE director_idempotency SET state = 'COMPLETED' ...` сохраняет результат. При повторе ветка `claimed == 0` читает сохранённый ответ. Покажите эти четыре места в IDE подряд.

### Опыт А. Показываем проблему обычного POST

В обычном окне editor с определёнными функциями `demo`:

```javascript
demo.plainName = 'Ordinary-' + crypto.randomUUID();
demo.plain1 = await demo.write('/api/directors', {name: demo.plainName});
demo.plain2 = await demo.write('/api/directors', {name: demo.plainName});
console.log('Разные UUID:', demo.plain1.body.id, demo.plain2.body.id);
console.log('Число записей:', (await demo.call('/api/directors')).body.filter(x => x.name === demo.plainName).length);
```

Два `201`, разные UUID, число записей `2`. Одинаковое имя допустимо: это не уникальный бизнес-ключ.

### Опыт Б. Тот же запрос с одним ключом

```javascript
demo.key = crypto.randomUUID();
demo.idemName = 'Idempotent-' + crypto.randomUUID();
demo.idem1 = await demo.write('/api/directors/idempotent', {name: demo.idemName}, {'Idempotency-Key': demo.key});
demo.idem2 = await demo.write('/api/directors/idempotent', {name: demo.idemName}, {'Idempotency-Key': demo.key});
console.log({sameId: demo.idem1.body.id === demo.idem2.body.id, key: demo.key});
console.log('Число записей:', (await demo.call('/api/directors')).body.filter(x => x.name === demo.idemName).length);
```

Первый ответ — `201`, `replayed: "false"`. Второй — `201`, `replayed: "true"`. UUID одинаковый, число записей `1`. Не выполняйте `demo.key = crypto.randomUUID()` между первым запросом и повтором.

В терминале скопируйте только ключ из Console и проверьте БД:

```bash
DEMO_KEY='ВСТАВЬТЕ_demo.key'
docker compose exec -T postgres psql -U course -d library -v operation_key="$DEMO_KEY" <<'SQL'
SELECT operation, operation_key, state, director_id, response_name
FROM director_idempotency WHERE operation_key = :'operation_key'::uuid;
SELECT count(*) AS director_rows FROM directors
WHERE id IN (SELECT director_id FROM director_idempotency WHERE operation_key = :'operation_key'::uuid);
SELECT count(*) AS key_rows FROM director_idempotency WHERE operation_key = :'operation_key'::uuid;
SQL
```

В локальном опыте с новым UUID ожидаются COMPLETED, `director_rows=1`, `key_rows=1`. Так доказывается состояние, а не только красивый ответ API.

### Опыт В. Ошибочные запросы

```javascript
await demo.write('/api/directors/idempotent', {name: 'Changed name'}, {'Idempotency-Key': demo.key});
await demo.write('/api/directors/idempotent', {name: demo.idemName});
await demo.write('/api/directors/idempotent', {name: demo.idemName}, {'Idempotency-Key': '1-1-1-1-1'});
await demo.call('/api/directors/idempotent', {
  method: 'POST', headers: {'Content-Type': 'application/json', 'Idempotency-Key': demo.key},
  body: JSON.stringify({name: demo.idemName})
});
```

Ожидается по порядку `422, 400, 400, 403`. После них повторите SQL: нового режиссёра нет. Ключ не заменяет CSRF, сеанс и роль.

### Опыт Г. Два параллельных HTTP-вызова

```javascript
demo.parallelKey = crypto.randomUUID();
demo.parallelName = 'Parallel-' + crypto.randomUUID();
demo.parallelCsrf = await fetch('/bff/csrf').then(r => r.json());
demo.parallelSend = () => demo.call('/api/directors/idempotent', {
  method: 'POST',
  headers: {'Content-Type': 'application/json', [demo.parallelCsrf.headerName]: demo.parallelCsrf.token, 'Idempotency-Key': demo.parallelKey},
  body: JSON.stringify({name: demo.parallelName})
});
demo.parallelResults = await Promise.all([demo.parallelSend(), demo.parallelSend()]);
console.log(demo.parallelResults);
```

При обычной скорости ожидаются два `201`, один с replay=false, второй с replay=true, одинаковый UUID. При удержании ключа дольше секунды допустим `409`: повторите этот запрос с тем же ключом позже. Новый ключ здесь создавать нельзя. Поставьте `DEMO_KEY` равным `demo.parallelKey` и повторите SQL-проверку одной записи. Promise.all отправляет вызовы параллельно, но не гарантирует точное одновременное попадание в транзакции; управляемую гонку доказывает следующий тест.

### Опыт Д. Конкуренция, откат, срок жизни

Перед запуском откройте [library-service/src/test/java/edu/rutmiit/enterprise/library/DirectorIdempotencyIntegrationTest.java](../library-service/src/test/java/edu/rutmiit/enterprise/library/DirectorIdempotencyIntegrationTest.java). Покажите методы:

- `concurrentDuplicatesCommitOneEffect` — два потока стартуют через CountDownLatch; результат один.
- `outerRollbackRemovesBothEffectAndKey` — искусственный сбой до commit; в обеих таблицах 0 записей, затем тот же ключ успешно выполняется.
- `waitingForConcurrentOwnerIsBoundedAndDoesNotApplyAnotherEffect` — удержание транзакции и ответ 409.
- `expiredKeyIsNotSilentlyReused` — ответ 410 после истечения срока.
- `sameKeyFromDifferentPrincipalsDoesNotLeakAnotherResult` — разные пользователи не получают чужой ответ.

```bash
./mvnw -pl library-service -Dtest=DirectorIdempotencyIntegrationTest test
```

Покажите сами assert с подсчётом строк, затем отчёт с нулевыми errors/failures/skipped. Это отдельная тестовая PostgreSQL, рабочие данные не меняются. Тест напрямую вызывает сервис и проверяет транзакции; роль/CSRF доказываются HTTP-опытами выше.

Фраза для защиты: «Повтор использует старый ключ. Я сравнил ответ и проверил БД: один режиссёр и один сохранённый результат. Для отката и настоящей гонки показаны отдельные интеграционные тесты».

## Таймауты, частичный отказ и восстановление

### Простое объяснение

Соседний сервис может работать, но отвечать слишком долго. Таймаут ограничивает, сколько клиент ждёт. Он не означает, что удалённый сервер ничего не сделал, и не отменяет уже сохранённые данные.

### Как сделано в коде

[library-service/src/main/java/edu/rutmiit/enterprise/library/config/HttpClientConfig.java](../library-service/src/main/java/edu/rutmiit/enterprise/library/config/HttpClientConfig.java) задаёт connect 200 мс и read 800 мс для рекомендаций, отдельно 200/500 мс для токена. [gateway-service/src/main/resources/application.yml](../gateway-service/src/main/resources/application.yml) ограничивает ожидание каталога: connect 500 мс, response 4 с. `RecommendationClient` превращает таймаут рекомендаций в 504, отказ соединения — в 502. Это разные границы, не один таймер на всё действие пользователя.

### Демонстрация

Сначала выполните блок «Контрольный запрос рекомендаций» из начала этого файла: ожидается `200`. В терминале подготовьте управление только учебным прокси:

```bash
demo_proxy() {
  local proxy payload
  proxy=$(curl -fsS -A sop-demo http://localhost:8474/proxies/recommendation) || return
  if jq -e 'any(.toxics[]; .name != "course-lab09-latency")' <<< "$proxy" > /dev/null; then
    printf '%s\n' 'Есть посторонние правила; остановите опыт и разберитесь с ними.' >&2
    return 1
  fi
  if jq -e 'any(.toxics[]; .name == "course-lab09-latency")' <<< "$proxy" > /dev/null; then
    curl -fsS -A sop-demo -X DELETE http://localhost:8474/proxies/recommendation/toxics/course-lab09-latency || return
  fi
  payload=$(jq -c --arg mode "$1" '{name,listen,upstream,enabled:($mode != "DISCONNECT")}' <<< "$proxy")
  curl -fsS -A sop-demo -H 'Content-Type: application/json' -d "$payload" http://localhost:8474/proxies/recommendation > /dev/null || return
  if [ "$1" = LATENCY ]; then
    curl -fsS -A sop-demo -H 'Content-Type: application/json' -d \
      '{"name":"course-lab09-latency","type":"latency","stream":"downstream","toxicity":1,"attributes":{"latency":1300,"jitter":100}}' \
      http://localhost:8474/proxies/recommendation/toxics
  fi
}
demo_proxy LATENCY
```

Теперь повторите блок «Контрольный запрос рекомендаций» из начала этого файла: он задаст новые requestId и traceId. Ожидается `504` примерно после двух ожиданий по 800 мс и паузы; точное время видно в Network → Timing. Не утверждайте, что 504 пришёл именно от таймера BFF: в этом опыте его возвращает каталог.

Обязательно восстановите сеть и повторите запрос:

```bash
demo_proxy NORMAL
```

Снова `200`. Далее:

```bash
demo_proxy DISCONNECT
```

Один запрос рекомендаций → ожидается `502`. Сам Java-процесс рекомендаций жив, но порт прокси выключен. Connection refused возвращается быстро: connect timeout — верхняя граница, а не обязательная пауза. После опыта немедленно:

```bash
demo_proxy NORMAL
```

Проверьте `200` ещё раз. Правила Toxiproxy не имеют автоматического TTL, закрытие окна терминала их не снимает. Это отличается от DiagnosticMode, который сбрасывается по времени.

## Повторы, backoff, jitter и бюджет времени

### Простое объяснение

Retry — ещё одна попытка после временного сбоя. `max-attempts=2` — первая попытка и один повтор. Backoff задаёт растущую паузу, jitter немного меняет её случайно, чтобы клиенты не повторяли запрос одновременно.

Бюджет — сколько времени ещё можно потратить. Если на следующую попытку не хватает времени, начинать её нельзя. Наш TimeBudget локальный: он не передаёт сквозной deadline на соседние серверы.

### Как сделано в коде

[library-service/src/main/java/edu/rutmiit/enterprise/library/service/RecommendationRetry.java](../library-service/src/main/java/edu/rutmiit/enterprise/library/service/RecommendationRetry.java) — единственное место бизнес-повторов. `HttpFailures.java` разрешает таймауты/ошибки соединения и 429/502/503/504; обычные POST не повторяются. `RetryDelay.java` рассчитывает паузу и Retry-After, `TimeBudget.java` считает остаток через System.nanoTime. `RecommendationSettings.java` проверяет настройки.

В `application.yml`: две попытки, бюджет 2600 мс, резерв 100 мс, пауза 150 мс с jitter 0.5. Первый повтор ждёт 75–225 мс. Допуск: `2 × (200 + 800) + 225 + 100 = 2325 < 2600`. Получение токена происходит до блока retry с отдельными таймаутами.

### Демонстрация двух попыток

В терминале включите `demo_proxy LATENCY`. В Console повторите блок «Контрольный запрос рекомендаций» из начала этого файла: он задаст новые requestId и traceId. Скопируйте новый requestId:

```bash
DEMO_REQUEST_ID='ВСТАВЬТЕ_REQUEST_ID_МЕДЛЕННОГО_ЗАПРОСА'
rg -F "$DEMO_REQUEST_ID" runtime-logs/library-service.log |
  jq -c 'select(.event == "recommendation.attempt" or .event == "recommendation.retry") | {event,attempt,delayMs,traceId}'
```

Должны быть три события: attempt 1 → retry с attempt 2 и delayMs → attempt 2. Посчитайте именно попытки:

```bash
rg -F "$DEMO_REQUEST_ID" runtime-logs/library-service.log |
  jq -s '[.[] | select(.event == "recommendation.attempt")] | length'
```

Ожидается `2`, в браузере — `504`. В Tempo найдите traceId этого опыта: два ошибочных клиентских HTTP spans у каталога. У рекомендаций spans могут быть успешными: ответ задержан уже в сети. Число попыток нельзя доказывать одним временем ответа.

```bash
demo_proxy NORMAL
```

Свежий нормальный запрос даёт `200` и одну attempt. В Prometheus можно показать общую цену повторов:

```promql
sum(rate(library_recommendation_attempts_total{job="library-service"}[1m]))
/
sum(rate(library_recommendation_operations_total{job="library-service"}[1m]))
```

Это среднее количество попыток на операцию в окне. При смеси нормального и аварийного трафика число не обязано равняться 2; конкретные две попытки уже доказаны логами.

### Демонстрация правил, которые нельзя вызвать через Toxiproxy

Откройте [library-service/src/test/java/edu/rutmiit/enterprise/library/service/RecommendationRetryTest.java](../library-service/src/test/java/edu/rutmiit/enterprise/library/service/RecommendationRetryTest.java):

- `permanentHttpStatusesAreNotRetried` — постоянные ошибки не повторяются.
- `tooLargeRetryAfterDoesNotSleepOrLaunchAnotherAttempt` — Retry-After: 30 не заставляет ждать 30 секунд.
- `consumedBudgetPreventsSecondAttempt` — исчерпанный бюджет не допускает повтор.
- `retryAfterSupportsSecondsDatesPastAndMalformedValues` — два формата Retry-After.
- `boundedExponentialJitterHasExpectedRange` — диапазон паузы и её предел.

```bash
./mvnw -pl library-service '-Dtest=RecommendationRetryTest,ServiceTokenClientTest' test
```

Покажите сценарий, assert числа вызовов и результат тестов. Таймер в тестах управляемый: ждать реальные 30 секунд не нужно. Toxiproxy работает с TCP, он не создаёт HTTP 429 с Retry-After. При двух попытках видна одна пауза, поэтому экспоненциальный рост серии пауз проверяется тестом, а не обещается на этом сетевом опыте.

## Как доказать результат

В Console editor после двух идемпотентных запросов:

```javascript
demo.proofDirectors = (await demo.call('/api/directors')).body;
if (demo.idem1.status !== 201 || demo.idem2.status !== 201 ||
    demo.idem1.body.id !== demo.idem2.body.id || demo.idem2.replayed !== 'true' ||
    demo.proofDirectors.filter(x => x.name === demo.idemName).length !== 1) {
  throw new Error('Идемпотентность не подтверждена');
}
console.log('Доказано: один UUID, повтор сохранённого ответа, один режиссёр');
```

Покажите SQL-подсчёт из опыта Б: одна строка в directors и одна строка ключа. Для сетевого опыта покажите две attempt в логах конкретного requestId и 504, затем NORMAL → 200. Для атомарности и управляемой конкуренции:

```bash
./mvnw -pl library-service -Dtest=DirectorIdempotencyIntegrationTest test
```

Не заменяйте SQL-проверку совпадением HTTP-кодов. У теста должны быть нулевые failures/errors/skipped. После опытов:

```bash
demo_proxy NORMAL
```

## Что проверить при ошибке

[Общие причины сбоев и проверка стенда](../DEMO.md#если-демонстрация-не-получилась). Показанные ответы — ожидаемый контракт. Если команда дала другой результат, сначала разберите причину; не считайте опыт завершённым.
