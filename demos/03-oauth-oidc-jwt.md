# Работа 3. OAuth, OIDC, JWT и сервисные учётные записи

[Тема в LMS](https://lms.ctutp.ru/lms/courses/3clnvjvlns/learn/1-3) · [Оглавление и запуск стенда](../DEMO.md)

Сначала выполните [общую подготовку](../DEMO.md#подготовка-стенда): запустите инфраструктуру и три Java-сервиса. Все терминальные команды выполняются из корня проекта в Bash.

## OAuth, OIDC, JWT и сервисные учётные записи

### Простое объяснение

Keycloak — место проверки учётных записей. OIDC нужен для входа пользователя; OAuth позволяет получить разрешение вызывать API. Access token предъявляют API, ID token описывает вход пользователя, refresh token нужен для обновления доступа. Их нельзя менять местами.

JWT — подписанный токен. Подпись защищает от подделки, но не скрывает содержимое. API проверяет подпись, издателя `iss`, адресата `aud`, время действия и права. `401` означает отсутствие пригодного токена, `403` — например, нехватку роли при пригодном токене.

### Как сделано в коде

- [infra/keycloak/course-realm.json](../infra/keycloak/course-realm.json) — клиенты, роли и audiences.
- [recommendation-service/src/main/java/edu/rutmiit/enterprise/recommendation/config/JwtDecoderConfig.java](../recommendation-service/src/main/java/edu/rutmiit/enterprise/recommendation/config/JwtDecoderConfig.java) — RS256, issuer, audience, обязательные `exp` и `sub`.
- [recommendation-service/src/main/java/edu/rutmiit/enterprise/recommendation/config/JwtRoleConverter.java](../recommendation-service/src/main/java/edu/rutmiit/enterprise/recommendation/config/JwtRoleConverter.java) — роли Keycloak в `ROLE_SERVICE`/`ROLE_OPERATOR`.
- [recommendation-service/src/main/java/edu/rutmiit/enterprise/recommendation/api/RecommendationController.java](../recommendation-service/src/main/java/edu/rutmiit/enterprise/recommendation/api/RecommendationController.java) — бизнес-метод для SERVICE, диагностика для OPERATOR.
- [library-service/src/main/java/edu/rutmiit/enterprise/library/config/HttpClientConfig.java](../library-service/src/main/java/edu/rutmiit/enterprise/library/config/HttpClientConfig.java) — получение сервисного токена; `RecommendationClient.java` получает его до retry. `ServiceTokenClientTest` проверяет переиспользование токена.

### Демонстрация

В четвёртом терминале Bash определите функцию. Она кладёт токены в переменные, не печатает их на экран:

```bash
demo_token() {
  curl -fsS http://localhost:8085/realms/course/protocol/openid-connect/token \
    --data-urlencode grant_type=client_credentials \
    --data-urlencode "client_id=course-$1-client" \
    --data-urlencode "client_secret=course-$1-secret" | jq -er .access_token
}
SERVICE_TOKEN=$(demo_token service)
OPS_TOKEN=$(demo_token ops)
OTHER_TOKEN=$(demo_token other)
DEMO_REC=http://localhost:8083/internal/recommendations/22222222-2222-4222-8222-222222222222
curl -sS -o /dev/null -w 'Без токена: %{http_code}\n' "$DEMO_REC"
curl -sS -o /dev/null -w 'SERVICE: %{http_code}\n' -H "Authorization: Bearer $SERVICE_TOKEN" "$DEMO_REC"
curl -sS -o /dev/null -w 'OPERATOR на бизнес-методе: %{http_code}\n' -H "Authorization: Bearer $OPS_TOKEN" "$DEMO_REC"
curl -sS -o /dev/null -w 'Чужой aud: %{http_code}\n' -H "Authorization: Bearer $OTHER_TOKEN" "$DEMO_REC"
curl -sS -o /dev/null -w 'OPERATOR на диагностике: %{http_code}\n' -H "Authorization: Bearer $OPS_TOKEN" http://localhost:8083/internal/admin/info
```

Ожидается `401, 200, 403, 401, 200`. В course-other-client подпись настоящая, но `aud=other-api`: это показывает, почему одной проверки подписи мало. Токены короткоживущие; при неожиданном 401 получите свежие. Не включайте `set -x`.

В Network при браузерном входе покажите `response_type=code`, `scope` с `openid`, `state`, `code_challenge` и `code_challenge_method=S256`. Код из редиректа шлюз обменивает на токены сам; браузерный JS токены не получает. PKCE связывает обмен с началом этого входа. Значения code, state, cookie и токенов на общий экран не копируйте.

## Как доказать результат

В том же Bash, где получены SERVICE_TOKEN и OTHER_TOKEN:

```bash
demo_allowed=$(curl -sS -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $SERVICE_TOKEN" "$DEMO_REC")
demo_wrong_audience=$(curl -sS -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $OTHER_TOKEN" "$DEMO_REC")
if [ "$demo_allowed" = 200 ] && [ "$demo_wrong_audience" = 401 ]; then
  printf '%s\n' 'Доказано: свой audience принят, чужой audience отклонён'
else
  printf 'Проверка не прошла: SERVICE=%s, OTHER=%s. Обновите токены и проверьте стенд.\n' "$demo_allowed" "$demo_wrong_audience"
fi
```

Токены имеют подпись одного Keycloak, но предназначены разным API. `200` и `401` вместе подтверждают проверку адресата; остальные команды демо отдельно показывают проверку роли.

## Что проверить при ошибке

[Общие причины сбоев и проверка стенда](../DEMO.md#если-демонстрация-не-получилась). Показанные ответы — ожидаемый контракт. Если команда дала другой результат, сначала разберите причину; не считайте опыт завершённым.
