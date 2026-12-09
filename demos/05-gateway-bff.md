# Работа 5. API Gateway, BFF, Redis и передача токенов

[Тема в LMS](https://lms.ctutp.ru/lms/courses/3clnvjvlns/learn/1-5) · [Оглавление и запуск стенда](../DEMO.md)

Сначала выполните [общую подготовку](../DEMO.md#подготовка-стенда): запустите инфраструктуру и три Java-сервиса. Все терминальные команды выполняются из корня проекта в Bash.

Войдите как editor/editor на http://localhost:8088. В Console BFF определите demo.call и demo.write из общей подготовки. Если страницу перезагрузили, повторите определения. В другой файл темы переходить не нужно.

## Сеанс BFF, cookie и Redis

### Простое объяснение

После входа браузер получает номер сеанса в cookie `SESSION`. Само состояние сеанса хранит сервер в Redis. Номер позволяет серверу узнать пользователя при следующем запросе. Это не JWT и не пароль пользователя.

### Как сделано в коде

[gateway-service/src/main/java/edu/rutmiit/enterprise/gateway/SecurityConfig.java](../gateway-service/src/main/java/edu/rutmiit/enterprise/gateway/SecurityConfig.java): `oauth2Login`, `WebSessionServerOAuth2AuthorizedClientRepository`. В [gateway-service/src/main/resources/application.yml](../gateway-service/src/main/resources/application.yml): Redis, namespace `course:gateway:sessions`, время сеанса 30 минут и признаки cookie.

### Демонстрация

1. В DevTools → Network включите Preserve log и выполните вход. Покажите переход к Keycloak и возврат на `/login/oauth2/code/keycloak`.
2. В Application → Cookies для BFF найдите `SESSION`: HttpOnly включён, SameSite=Lax. Secure на локальном HTTP выключен.
3. В Local Storage и Session Storage BFF нет сохранённого приложением access token.
4. В Console: `await demo.call('/bff/me')` → `200`, `editor`.
5. В терминале покажите имена Redis-ключей, не значения:

```bash
docker compose exec -T redis redis-cli --scan --pattern 'course:gateway:sessions:*'
```

6. Остановите только gateway через Ctrl+C и запустите его снова. Не перезапускайте Redis и Keycloak. Не перезагружая страницу, повторите `/bff/me` и `/api/films`. Оба должны вернуть `200`: сохранились и пользователь, и OAuth-клиент для передачи токена. Если access token успел истечь, обновление/повторный вход зависят от состояния OAuth-сессии; для опыта используйте свежий вход.

## CSRF и права читателя и редактора

### Простое объяснение

Cookie браузер отправляет сам. CSRF-токен — дополнительное значение для запроса, который меняет данные. Оно помогает отклонять подделанные запросы с чужого сайта. Роль — отдельная проверка: даже с правильным CSRF читатель не может создавать режиссёров.

### Как сделано в коде

[gateway-service/src/main/java/edu/rutmiit/enterprise/gateway/BffController.java](../gateway-service/src/main/java/edu/rutmiit/enterprise/gateway/BffController.java) возвращает `/bff/csrf`; [gateway-service/src/main/java/edu/rutmiit/enterprise/gateway/SecurityConfig.java](../gateway-service/src/main/java/edu/rutmiit/enterprise/gateway/SecurityConfig.java) сохраняет CSRF-защиту. [library-service/src/main/java/edu/rutmiit/enterprise/library/api/CatalogController.java](../library-service/src/main/java/edu/rutmiit/enterprise/library/api/CatalogController.java) требует `EDITOR` для POST и `READER` или `EDITOR` для GET через `@PreAuthorize`.

### Демонстрация

Сеанс editor уже открыт. В Console выполните POST без CSRF:

```javascript
await demo.call('/api/directors', {
  method: 'POST', headers: {'Content-Type': 'application/json'},
  body: JSON.stringify({name: 'Without CSRF'})
});
```

Ожидается `403`. Это отказ по CSRF, а не доказательство отсутствия роли.

Теперь тот же тип действия с CSRF:

```javascript
await demo.write('/api/directors', {name: 'With CSRF'});
```

Ожидается `201`. В отдельном окне инкогнито войдите в BFF как `student` / `student`; заново определите `demo.call` и `demo.write` из подготовки. Выполните GET `/api/films` → `200`, POST с `demo.write` → `403`. Здесь CSRF получен именно для student, поэтому проверяется недостаток роли. Сохраните обычное окно editor для остальных опытов.

## API Gateway, BFF и TokenRelay

### Простое объяснение

Браузер обращается к одному входу — BFF. BFF хранит токен на сервере и сам прикрепляет его к запросу в каталог. Каталог всё равно проверяет доступ: он не доверяет запросу просто потому, что его отправил шлюз.

### Как сделано в коде

[gateway-service/src/main/resources/application.yml](../gateway-service/src/main/resources/application.yml): маршрут на `LIBRARY_URL`, список путей films/directors, `RemoveRequestHeader=Cookie`, `TokenRelay=`. Cookie пользователя не нужна каталогу: ему передаётся Bearer-токен. [library-service/src/main/java/edu/rutmiit/enterprise/library/config/OAuthSecurityConfig.java](../library-service/src/main/java/edu/rutmiit/enterprise/library/config/OAuthSecurityConfig.java) настраивает stateless JWT-режим. `BffController.me` обрабатывается самим шлюзом без вызова каталога.

### Демонстрация

В терминале:

```bash
curl -sS -o /dev/null -w 'Каталог без токена: %{http_code}\n' http://localhost:8080/api/films
```

Ожидается `401`. В обычном браузерном окне editor: `await demo.call('/api/films')` → `200`. В Network видно обращение браузера к 8088 с cookie, без access token от JS. Защищённый каталог при этом отдаёт данные: BFF передал токен.

Остановите только Java-процесс каталога. `/bff/me` продолжает возвращать `200`, а `/api/films` через BFF даёт сетевую ошибку. В этом проекте gateway не задаёт отдельный перевод всех сетевых исключений в 502/503: не обещайте универсальный код, покажите фактический ответ и Connection refused в логах. После запуска каталога `/api/films` снова работает без перезапуска BFF.

## Как доказать результат

В терминале:

```bash
curl -sS -o /dev/null -w 'Без Bearer напрямую в каталог: %{http_code}\n' http://localhost:8080/api/films
```

Ожидается `401`. В Console авторизованного editor на 8088:

```javascript
demo.proofMe = await demo.call('/bff/me');
demo.proofFilms = await demo.call('/api/films');
if (demo.proofMe.status !== 200 || demo.proofFilms.status !== 200 || !Array.isArray(demo.proofFilms.body)) {
  throw new Error('Не восстановлен сеанс или TokenRelay');
}
console.log('Доказано: BFF получает данные защищённого каталога через серверный сеанс');
```

Выполните это до и после перезапуска только gateway при работающем Redis. Вторая проверка показывает сохранение не только пользователя, но и OAuth-клиента для TokenRelay.

## Что проверить при ошибке

[Общие причины сбоев и проверка стенда](../DEMO.md#если-демонстрация-не-получилась). Показанные ответы — ожидаемый контракт. Если команда дала другой результат, сначала разберите причину; не считайте опыт завершённым.
