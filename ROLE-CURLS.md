# Проверка ролей

Сеансы и заголовки подготовлены в /tmp/film-role-demo. При истечении сервисных токенов (около пяти минут) выполните из корня проекта:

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

Выполните команду дважды. Оба ответа 201, одинаковый UUID, на повторе Idempotency-Replayed: true. Для нового опыта задайте новый UUID.

```bash
curl -i -b /tmp/film-role-demo/editor.cookies   -H @/tmp/film-role-demo/editor.headers   -H 'Content-Type: application/json'   -H 'Idempotency-Key: 77777777-7777-4777-8777-777777777777'   -d '{"name":"Idempotent Role Demo"}' http://localhost:8088/api/directors/idempotent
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
