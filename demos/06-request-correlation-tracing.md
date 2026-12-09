# Работа 6. Корреляция запросов и распределённая трассировка

[Тема в LMS](https://lms.ctutp.ru/lms/courses/3clnvjvlns/learn/1-6) · [Оглавление и запуск стенда](../DEMO.md)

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

## Корреляция запросов и распределённая трасса

### Простое объяснение

`requestId` — номер для поиска одного запроса в журналах разных сервисов. `traceId` связывает дерево его выполнения. `span` — отдельный участок работы в этом дереве. Одинаковый traceId не означает одинаковый spanId.

### Как сделано в коде

`RequestIds.java` проверяет полный UUID, `RequestIdFilter.java` в servlet-сервисах пишет requestId в MDC, `RequestIdWebFilter.java` в gateway переносит его через Reactor Context. `HttpClientConfig.java` передаёт `X-Request-ID` дальше. Boot RestClient.Builder и настройки W3C/OTLP связывают spans. [infra/otel/otel-collector.yaml](../infra/otel/otel-collector.yaml) принимает трассы и отправляет их в Tempo.

### Демонстрация

В Bash проверьте нормализацию даже при отказе доступа:

```bash
curl -sS -D - -o /dev/null -H 'X-Request-ID: 11111111-1111-4111-8111-111111111111' http://localhost:8080/livez
curl -sS -D - -o /dev/null -H 'X-Request-ID: 1-1-1-1-1' http://localhost:8080/livez
curl -sS -D - -o /dev/null http://localhost:8080/api/films
```

Первый UUID сохранится, второй заменится новым полным UUID. У ответа `401` также есть `X-Request-ID`.

В Console editor после подготовки фильма в начале этого файла:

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

Ожидается `200`, тот же requestId, filmId и названия рекомендаций. В терминале вставьте только напечатанный requestId:

```bash
DEMO_REQUEST_ID='ВСТАВЬТЕ_REQUEST_ID'
rg -F "$DEMO_REQUEST_ID" runtime-logs
```

Покажите записи трёх сервисов с общими requestId и traceId. В Grafana http://localhost:3000 → Explore → Tempo выберите поиск по Trace ID и вставьте `demo.traceId`. Расширьте диапазон до последних 15 минут, дайте сборщику несколько секунд.

В штатном пути ожидается пять HTTP spans: серверный gateway, клиентский gateway → каталог, серверный каталог, клиентский каталог → рекомендации, серверный рекомендаций. Toxiproxy своих spans не создаёт. Не складывайте все длительности: родитель включает время дочерних участков.

Дополнительный отрицательный опыт: запросите рекомендации для `crypto.randomUUID()` вместо существующего фильма. Ожидается `404`, сетевого вызова рекомендаций в трассе нет: `catalog.film(id)` отсекает неизвестный фильм раньше.

## Как доказать результат

Скопируйте traceId из контрольного запроса в переменную Bash:

```bash
DEMO_TRACE_ID='ВСТАВЬТЕ_TRACE_ID'
curl -fsS -H 'Accept: application/json' "http://localhost:3200/api/traces/$DEMO_TRACE_ID" |
  jq '[ (.batches // [])[], (.resourceSpans // [])[] |
    ((.scopeSpans // [])[], (.instrumentationLibrarySpans // [])[]).spans[] |
    select(.name | test("^http "; "i")) ] | length'
```

Ожидается `5` HTTP spans штатного запроса. Если трасса ещё не доставлена, подождите несколько секунд и повторите. Дополнительно команда `rg -F` из демо должна найти один requestId в логах всех трёх сервисов. Одно число без дерева и имён сервисов не доказывает правильную связь вызовов — покажите также Tempo.

## Что проверить при ошибке

[Общие причины сбоев и проверка стенда](../DEMO.md#если-демонстрация-не-получилась). Показанные ответы — ожидаемый контракт. Если команда дала другой результат, сначала разберите причину; не считайте опыт завершённым.
