# Работа 2. Серверный сеанс, cookie, CSRF и права

[Тема в LMS](https://lms.ctutp.ru/lms/courses/3clnvjvlns/learn/1-2) · [Оглавление и запуск стенда](../DEMO.md)

Перед началом запустите PostgreSQL через общую подготовку. Для этой темы используйте отдельный экземпляр каталога на 18090, как описано далее. Функции demo для BFF здесь не нужны. Все терминальные команды выполняются из корня проекта.

## Локальный form login и JSESSIONID

### Простое объяснение

Это альтернативный режим каталога: пользователь входит прямо в Spring-приложение, без BFF и Keycloak. Оно хранит локальный сеанс и выдаёт cookie JSESSIONID. В текущей основной цепочке вместо него используется JWT-каталог и сеанс BFF в Redis.

### Как сделано в коде

[library-service/src/main/java/edu/rutmiit/enterprise/library/config/SessionSecurityConfig.java](../library-service/src/main/java/edu/rutmiit/enterprise/library/config/SessionSecurityConfig.java): профиль `session-auth`, учебные пользователи, BCrypt, `HttpSessionCsrfTokenRepository`, `migrateSession`, не больше одного активного сеанса пользователя, удаление JSESSIONID при выходе. [library-service/src/main/java/edu/rutmiit/enterprise/library/api/CsrfController.java](../library-service/src/main/java/edu/rutmiit/enterprise/library/api/CsrfController.java) возвращает `/csrf`. В отличие от раннего снимка LMS здесь CSRF хранится в серверном сеансе, а не в CookieCsrfTokenRepository.

### Демонстрация в отдельном процессе

Оставьте обычный каталог на 8080, а отдельный экземпляр запустите в новом терминале:

```bash
export JAVA_HOME="$(/usr/libexec/java_home -v 21)"
SERVER_PORT=18090 MANAGEMENT_PORT=19090 ./mvnw -pl library-service spring-boot:run -Dspring-boot.run.profiles=session-auth
```

В отдельном окне браузера откройте http://localhost:18090/login и войдите как editor/editor. В DevTools → Application → Cookies покажите JSESSIONID и её признаки. Это другой сервисный вход: cookie не называется SESSION. Используйте отдельное окно от опытов BFF: cookie привязаны к хосту и пути, а не к порту.

В Console на 18090:

```javascript
window.localDemo = {};
localDemo.csrf = await fetch('/csrf').then(r => r.json());
console.log('Чтение:', (await fetch('/api/films')).status);
console.log('Без CSRF:', (await fetch('/api/directors', {
  method: 'POST', headers: {'Content-Type': 'application/json'},
  body: JSON.stringify({name: 'Local without CSRF'})
})).status);
console.log('С CSRF:', (await fetch('/api/directors', {
  method: 'POST', headers: {'Content-Type': 'application/json', [localDemo.csrf.headerName]: localDemo.csrf.token},
  body: JSON.stringify({name: 'Local editor'})
})).status);
```

Ожидается `200, 403, 201`. В инкогнито войдите student/student, получите его собственный `/csrf`: чтение 200, запись с правильным CSRF 403. После этого вернитесь к editor:

```javascript
localDemo.csrf = await fetch('/csrf').then(r => r.json());
console.log('Выход:', (await fetch('/logout', {
  method: 'POST', headers: {[localDemo.csrf.headerName]: localDemo.csrf.token}, redirect: 'manual'
})).type);
```

Затем откройте `/api/films` как страницу: снова потребуется вход. В Network с Preserve log покажите переход на login. Итоговый 200 после автоматического редиректа не является доступом к данным — это может быть HTML страницы входа.

Для строгой проверки смены сеанса, выхода и ограничения одной сессии:

```bash
./mvnw -pl library-service -Dtest=SessionHttpTest test
```

`newLoginExpiresPreviousSessionAndLogoutAllowsAnotherLogin` проверяет вытеснение первого сеанса вторым. `lessonRequestsEnforceAuthenticationCsrfRolesAndLogout` проверяет вход, роли, CSRF и отказ со старой cookie после logout. Обязательно покажите нулевое число skipped. После показа остановите только процесс на 18090; основной каталог JWT должен остаться на 8080.

## Как доказать результат

В терминале из корня проекта:

```bash
./mvnw -pl library-service -Dtest=SessionHttpTest test
```

Покажите проверки старой cookie после logout, недостаточной роли и отсутствия CSRF в `SessionHttpTest`. В итоговом отчёте должны быть `Failures: 0`, `Errors: 0`, `Skipped: 0`. `Skipped > 0` не доказывает работу сеансов. HTTP-опыты в этом файле показывают то же поведение на запущенном приложении.

## Что проверить при ошибке

[Общие причины сбоев и проверка стенда](../DEMO.md#если-демонстрация-не-получилась). Показанные ответы — ожидаемый контракт. Если команда дала другой результат, сначала разберите причину; не считайте опыт завершённым.
