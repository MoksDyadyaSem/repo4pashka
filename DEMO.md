# Демонстрация тем проекта

По одному файлу на реализованную лабораторную LMS. В каждом: простое объяснение → код → подробное демо и команды → команда для доказательства результата. Команды для macOS, Bash и Chrome. Docker используется только как инфраструктура; Docker и Kubernetes как темы исключены.

## Демонстрации на странице проекта

После запуска откройте http://localhost:8088 и войдите через Keycloak. Страница показывает семь тем, кнопки HTTP-опытов, фактические запросы и ответы. Для SQL и тестов есть команды для копирования. Трасса, логи конкретного запроса и состояние Prometheus доступны прямо в шагах страницы. Вставлять JavaScript в Console для этих кнопок не нужно. Кнопки создания явно подписаны и оставляют тестовые записи в базе.

Ключ идемпотентности и данные опыта хранятся в памяти страницы до перезагрузки. Каждый запрос и его ответ показаны в единой открытой карточке рядом с кнопкой: полный URL, метод, заголовки, тело, HTTP-код и время. Автоматической прокрутки страницы нет. CSRF-токены видны в ответе /bff/csrf и заголовках POST. Access- и refresh-токены хранятся на сервере BFF. Текстовые сценарии ниже остаются подробными заметками для самостоятельного показа.

## Темы

- [1. Данные, PostgreSQL, JPA и миграции](demos/01-data-and-migrations.md)
- [2. Серверный сеанс, cookie, CSRF и права](demos/02-session-cookie-csrf.md)
- [3. OAuth, OIDC, JWT и сервисные учётные записи](demos/03-oauth-oidc-jwt.md)
- [5. API Gateway, BFF, Redis и передача токенов](demos/05-gateway-bff.md)
- [6. Корреляция запросов и распределённая трассировка](demos/06-request-correlation-tracing.md)
- [7. Метрики, логи, SLI, SLO и алерты](demos/07-observability.md)
- [8. Таймауты, повторы и идемпотентность](demos/08-timeouts-retry-idempotency.md)

Номер 4 пропущен, как в программе LMS: отдельной реализованной лабораторной здесь нет. Для работ 9 и 10 см. [проверки устойчивости и доставки событий](demos/09-10-resilience-outbox.md).

## Как пользоваться

Основной путь: браузер → BFF → каталог → Toxiproxy → рекомендации. PostgreSQL хранит фильмы, режиссёров и ключи идемпотентности; Redis хранит сеансы BFF; Keycloak проверяет учётные записи и выдаёт токены.

Один раз выполните подготовку ниже, затем откройте нужный файл темы. У каждого файла указаны нужные переменные, функции, данные и ожидаемые результаты. Локальный form login на 18090 — отдельный режим, его нельзя подставить вместо JWT-каталога на 8080.

В LMS книги/авторы, здесь фильмы/режиссёры. Endpoint и команды уже адаптированы к проекту. Живой HTTP-прогон не выполнен: при подготовке исходного руководства Docker daemon был выключен. Проверка синтаксиса команд не заменяет проверку работающего стенда.

## Подготовка стенда

Откройте корень проекта в IDE. Нужны Docker Desktop, JDK 21, Bash, curl и jq. Проверьте, что порты не заняты другим проектом. Сборка не запускает Java-сервисы.

В первом терминале:

```bash
export JAVA_HOME="$(/usr/libexec/java_home -v 21)"
docker info
docker compose up -d
docker compose ps
./mvnw -DskipTests package
curl -fsS http://localhost:8085/realms/course/.well-known/openid-configuration | jq '{issuer,token_endpoint,jwks_uri}'
curl -fsS -A sop-demo http://localhost:8474/proxies/recommendation | jq '{name,upstream,enabled,toxics}'
```

Если Keycloak ещё не отвечает, подождите и повторите curl. Gateway запускается только после готовности Keycloak. Прокси должен быть включён, upstream — `host.docker.internal:8083`, список `toxics` — пустой. Не продолжайте сетевые опыты при наличии неизвестных правил.

Запустите три приложения в трёх отдельных терминалах из корня проекта. В каждом сначала выставьте JAVA_HOME как выше.

```bash
./mvnw -pl recommendation-service spring-boot:run
```

```bash
unset RECOMMENDATION_URL
./mvnw -pl library-service spring-boot:run
```

```bash
./mvnw -pl gateway-service spring-boot:run
```

В четвёртом терминале выполните `bash`. Все последующие терминальные переменные и функции относятся к нему. Не закрывайте его между опытами.

```bash
for port in 8080 8083 8088; do
  curl -fsS "http://localhost:$port/readyz"
  printf '\n'
done
```

Ожидается три `{"status":"UP"}`. Затем откройте http://localhost:8088, нажмите вход через Keycloak и войдите как `editor` / `editor`.

Откройте Chrome DevTools → Console именно на странице `localhost:8088`. Выполните один раз:

```javascript
window.demo = {};
demo.call = async (path, options = {}) => {
  const response = await fetch(path, {credentials: 'same-origin', ...options});
  const text = await response.text();
  let body;
  try { body = JSON.parse(text); } catch { body = text; }
  const result = {
    status: response.status,
    replayed: response.headers.get('Idempotency-Replayed'),
    requestId: response.headers.get('X-Request-ID'),
    body
  };
  console.log(result);
  return result;
};
demo.write = async (path, body, extraHeaders = {}) => {
  const csrf = await fetch('/bff/csrf').then(r => r.json());
  return demo.call(path, {
    method: 'POST',
    headers: {'Content-Type': 'application/json', [csrf.headerName]: csrf.token, ...extraHeaders},
    body: JSON.stringify(body)
  });
};
await demo.call('/bff/me');
```

Должны увидеть `status: 200`, имя `editor`. `demo.call` показывает HTTP-код и тело, а `demo.write` дополнительно получает CSRF-токен для записи. Это клиентские функции для показа, а не обход защиты. После перезагрузки страницы определения нужно выполнить заново. Не выводите на экран cookie и токены доступа.

## Если демонстрация не получилась

| Симптом | Что проверить первым |
| --- | --- |
| `demo is not defined` | Определения Console потерялись после перезагрузки; повторите подготовку |
| POST вернул 403 | Сначала свежий CSRF этой сессии, затем роль; сам 403 не различает причины |
| Вместо JSON пришёл HTML | Сеанс истёк, fetch прошёл по редиректу на страницу входа |
| Прямой вызов рекомендаций вернул 401 | Получите свежий токен, проверьте issuer/audience |
| Нет двух попыток при LATENCY | Каталог должен обращаться к localhost:8666; RECOMMENDATION_URL не должен обходить прокси |
| Трасса/логи не находятся | Новый requestId/traceId, диапазон Grafana, readiness Tempo/Loki, задержка доставки |
| PromQL пустой или NaN | Создайте трафик, дождитесь двух опросов, проверьте URI `{filmId}` |
| Алерт не firing | Посмотрите долю, минимум 10 запросов и непрерывные 20 секунд условия |
| Тест зелёный, но skipped > 0 | Нет доступного Docker/Testcontainers; это не подтверждение опыта |
| После опытов всё ещё 504/502 | `demo_proxy NORMAL`, затем readiness и нормальный запрос |

## Источники и границы

Повторно сверены практические разделы LMS «Проектирование корпоративных приложений»: [данные](https://lms.ctutp.ru/lms/courses/3clnvjvlns/learn/1-1), [сеансы](https://lms.ctutp.ru/lms/courses/3clnvjvlns/learn/1-2), [OAuth и JWT](https://lms.ctutp.ru/lms/courses/3clnvjvlns/learn/1-3), [BFF](https://lms.ctutp.ru/lms/courses/3clnvjvlns/learn/1-5), [трассировка](https://lms.ctutp.ru/lms/courses/3clnvjvlns/learn/1-6), [наблюдаемость](https://lms.ctutp.ru/lms/courses/3clnvjvlns/learn/1-7), [таймауты и идемпотентность](https://lms.ctutp.ru/lms/courses/3clnvjvlns/learn/1-8). Команды и имена адаптированы к текущему коду, а не к историческим снимкам LMS.

Saga, GraphQL и gRPC не входят в реализованные сценарии проекта. Упоминание технологии в теории LMS не означает наличие её реализации здесь. Docker и Kubernetes исключены по запросу.
