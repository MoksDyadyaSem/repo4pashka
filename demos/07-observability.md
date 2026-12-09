# Работа 7. Метрики, логи, SLI, SLO и алерты

[Тема в LMS](https://lms.ctutp.ru/lms/courses/3clnvjvlns/learn/1-7) · [Оглавление и запуск стенда](../DEMO.md)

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

В том же терминале Bash определите получение сервисного токена:

```bash
demo_token() {
  curl -fsS http://localhost:8085/realms/course/protocol/openid-connect/token \
    --data-urlencode grant_type=client_credentials \
    --data-urlencode "client_id=course-$1-client" \
    --data-urlencode "client_secret=course-$1-secret" | jq -er .access_token
}
```

### Контрольный запрос для логов

В Console BFF выполните и сохраните requestId для поиска в Loki:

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

## Метрики, логи, SLI, SLO и алерты

### Простое объяснение

Логи рассказывают о конкретных событиях. Трасса показывает путь конкретного запроса. Метрики показывают общую картину: сколько запросов, сколько ошибок, сколько времени заняла работа.

Counter только растёт; rate показывает скорость его роста. Timer измеряет длительности. Gauge показывает текущее состояние, например число активных вычислений. SLI — измеренная доля хороших запросов; SLO — выбранная цель для этой доли. p95 — оценка времени, в которое укладывается 95% наблюдений, а не среднее время.

### Как сделано в коде

[recommendation-service/src/main/java/edu/rutmiit/enterprise/recommendation/service/RecommendationService.java](../recommendation-service/src/main/java/edu/rutmiit/enterprise/recommendation/service/RecommendationService.java): счётчики результатов, таймеры и `recommendation.active`; `finally` завершает измерение даже при ошибке. `DiagnosticMode.java`: NORMAL, задержка SLOW 750 мс, отказ FAIL 503, автоматический сброс через TTL. [infra/prometheus/alerts.yml](../infra/prometheus/alerts.yml): доля ошибок >20%, минимум 10 запросов за минуту, выдержка 20 секунд. Alloy → Loki собирает логи; Prometheus собирает метрики; Grafana их показывает; Alertmanager группирует уведомления.

### Демонстрация сбора

Откройте http://localhost:9090/targets: три цели UP. В Bash:

```bash
curl -fsS http://localhost:9083/actuator/prometheus | rg 'recommendation_active|recommendation_requests_total|jvm_memory_used_bytes'
curl -sS -o /dev/null -w '%{http_code}\n' http://localhost:8083/actuator/prometheus
```

На 9083 — текст метрик. На основном порту 8083 без токена ожидается отказ, а не публичная выдача метрик. В Prometheus запрос `up{job=~"gateway-service|library-service|recommendation-service"}` возвращает три единицы.

В том же Bash определите функции управления диагностикой и нагрузки (demo_token уже определена в начале файла):

```bash
demo_mode() {
  local token
  token=$(demo_token ops) || return
  curl -fsS -X PUT -H "Authorization: Bearer $token" \
    "http://localhost:8083/internal/admin/failure-mode?mode=$1&seconds=${2:-120}"
}
demo_traffic() {
  local token attempt
  token=$(demo_token service) || return
  for ((attempt=0; attempt<$1; attempt++)); do
    curl -sS --max-time 5 -o /dev/null -w '%{http_code} %{time_total}s\n' \
      -H "Authorization: Bearer $token" \
      http://localhost:8083/internal/recommendations/22222222-2222-4222-8222-222222222222
    sleep 0.2
  done
}
demo_mode NORMAL
demo_traffic 30
```

Ожидается 30 ответов `200`. Трафик идёт прямо в рекомендации: это опыт над метриками сервиса, не проверка BFF. Подождите два интервала сбора (около 10 секунд).

В Prometheus выполните:

```promql
sum(rate(http_server_requests_seconds_count{job="recommendation-service",uri="/internal/recommendations/{filmId}"}[1m]))
```

Вместо UUID в метке URI стоит шаблон `{filmId}`. Идентификаторы запросов и объектов не превращаются в бесконечно растущие labels.

### Демонстрация медленного успеха

```bash
(
  trap 'demo_mode NORMAL' EXIT
  demo_mode SLOW 45
  demo_traffic 20
)
```

Ожидаются `200`, но время каждого ответа около 750 мс или больше. В Grafana → Course Golden Signals ошибки могут оставаться нулевыми, а качество по порогу 500 мс ухудшится. Это показывает, что успешный ответ бывает слишком медленным.

В Prometheus:

```promql
histogram_quantile(0.95, sum by (le) (rate(http_server_requests_seconds_bucket{job="recommendation-service",uri="/internal/recommendations/{filmId}",status="200"}[1m])))
```

И `course:recommendation_good_ratio:rate5m`: доля успешных ответов не дольше 500 мс за пять минут. Гистограмма даёт оценку p95; точные 750 мс по ней не обещаем. При отсутствии трафика доля может быть NaN. Цель для защиты можно сформулировать как «не менее 99% успешных ответов за 500 мс в выбранном окне», но 99% — формулировка цели, а не измеренный результат и не автоматически заданный порог этого алерта.

### Демонстрация ошибки и алерта

Откройте http://localhost:9090/alerts и http://localhost:9093. Запустите:

```bash
(
  trap 'demo_mode NORMAL' EXIT
  demo_mode FAIL 120
  demo_traffic 100
  sleep 25
)
demo_traffic 30
```

Пока действует FAIL, ответы `503`; алерт должен пройти pending → firing после выполнения порогов и выдержки. Не ждите конца блока, чтобы смотреть интерфейс. В Alertmanager появится группа CourseRecommendationHighErrorRatio. После восстановления `200` старые ошибки ещё учитываются в минутном окне: алерт не обязан исчезнуть сразу. Если порог не выполнен, смотрите реальную величину `course:recommendation_error_ratio:rate1m` и число запросов, а не ждите вслепую.

В Grafana → Explore → Loki выполните:

```text
{job="course-apps"} | json | requestId="REQUEST_ID_КОНТРОЛЬНОГО_ЗАПРОСА"
```

Покажите логи и перейдите по traceId в Tempo. Не пытайтесь искать requestId в metrics labels. Для проверки правил без ожидания реальных минут существует [infra/prometheus/rules-test.yml](../infra/prometheus/rules-test.yml):

```bash
docker compose exec -T -w /etc/prometheus prometheus promtool test rules rules-test.yml
```

## Как доказать результат

В терминале после генерации трафика:

```bash
curl -fsS http://localhost:9090/api/v1/targets |
  jq '[.data.activeTargets[] | select(.health == "up") | .labels.job]'
curl -fsS http://localhost:9090/api/v1/alerts |
  jq '.data.alerts[] | select(.labels.alertname == "CourseRecommendationHighErrorRatio") | {name: .labels.alertname, state}'
```

Первый запрос должен показать gateway-service, library-service, recommendation-service. Второй выполняйте во время FAIL после выдержки: ожидается `state: "firing"`. После восстановления он может временно оставаться firing, пока ошибки не выйдут из окна. Доставку подтверждайте также в Alertmanager. После полного восстановления активный firing исчезнет; отсутствие ряда в покое нормально.

## Что проверить при ошибке

[Общие причины сбоев и проверка стенда](../DEMO.md#если-демонстрация-не-получилась). Показанные ответы — ожидаемый контракт. Если команда дала другой результат, сначала разберите причину; не считайте опыт завершённым.
