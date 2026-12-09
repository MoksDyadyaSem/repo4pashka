# Работа 1. Данные, PostgreSQL, JPA и миграции

[Тема в LMS](https://lms.ctutp.ru/lms/courses/3clnvjvlns/learn/1-1) · [Оглавление и запуск стенда](../DEMO.md)

Сначала выполните [общую подготовку](../DEMO.md#подготовка-стенда): запустите инфраструктуру и три Java-сервиса. Все терминальные команды выполняются из корня проекта в Bash.

Войдите как editor/editor на http://localhost:8088. В Console BFF определите demo.call и demo.write из общей подготовки. Если страницу перезагрузили, повторите определения. В другой файл темы переходить не нужно.

## Владение данными, JPA и сохранение после перезапуска

### Простое объяснение

Каталог — хозяин фильмов и режиссёров. Остальные сервисы спрашивают у каталога через HTTP, а не читают его таблицы. PostgreSQL хранит данные отдельно от памяти Java: перезапуск приложения не удаляет фильм.

JPA связывает Java-объекты с таблицами. DTO — отдельный объект ответа API: клиент не получает внутреннюю сущность со всеми её служебными полями.

### Как сделано в коде

Откройте `library-service/src/main/java/edu/rutmiit/enterprise/library/`:

- [library-service/src/main/java/edu/rutmiit/enterprise/library/domain/FilmEntity.java](../library-service/src/main/java/edu/rutmiit/enterprise/library/domain/FilmEntity.java), `DirectorEntity.java` — таблицы, UUID, связь с режиссёром, поле `@Version`.
- [library-service/src/main/java/edu/rutmiit/enterprise/library/repository/FilmRepository.java](../library-service/src/main/java/edu/rutmiit/enterprise/library/repository/FilmRepository.java), `DirectorRepository.java` — чтение и запись через Spring Data JPA.
- [library-service/src/main/java/edu/rutmiit/enterprise/library/service/CatalogService.java](../library-service/src/main/java/edu/rutmiit/enterprise/library/service/CatalogService.java) — бизнес-правила и преобразование сущности в ответ.
- [library-service/src/main/java/edu/rutmiit/enterprise/library/api/FilmResponse.java](../library-service/src/main/java/edu/rutmiit/enterprise/library/api/FilmResponse.java), `CreateFilmRequest.java` — контракт API и проверка входа.

`CatalogService.createFilm` проверяет уникальный код, находит режиссёра и сохраняет фильм. `@Version` служит для оптимистической блокировки; endpoint обновления фильма сейчас нет, поэтому гонку обновлений через этот API не изображаем.

### Демонстрация

В Console BFF создайте новые данные. Случайный код длиной 20 символов позволяет повторить опыт без конфликта со старыми записями:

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

Ожидается создание с `201`, чтение с `200`. В терминале покажите настоящие строки:

```bash
docker compose exec -T postgres psql -U course -d library -c \
  'SELECT id, title, catalog_code, director_id, release_year, created_at, status, version FROM films ORDER BY created_at DESC LIMIT 5;'
```

В терминале каталога нажмите Ctrl+C, запустите его той же командой и дождитесь `/readyz`. Браузерную страницу не перезагружайте. Повторите `await demo.call('/api/films/' + demo.film.id)`. Должен вернуться тот же UUID. Это доказывает сохранение после перезапуска процесса, а не устойчивость к любой аварии оборудования.

Фраза для защиты: «Данные находятся в PostgreSQL, а не в коллекции внутри Java. Каталог — единственный сервис проекта, который работает с этими таблицами».

## Миграции Flyway и ограничения базы

### Простое объяснение

Миграция — пронумерованная инструкция изменения базы. Flyway помнит, какие инструкции уже выполнены. При новом запуске он не создаёт всё заново. Hibernate в режиме `validate` только сверяет таблицы с Java-классами.

### Как сделано в коде

Папка `library-service/src/main/resources/db/migration/`: V1 создаёт исходную схему, V2 добавляет необязательный год, V3 заполняет время создания старых строк, V4 вводит таблицу ключей, V5 переименовывает книги/авторов в фильмы/режиссёров. `application.yml`: `flyway.enabled: true`, `ddl-auto: validate`.

### Демонстрация

```bash
docker compose exec -T postgres psql -U course -d library -c \
  'SELECT installed_rank, version, description, success FROM flyway_schema_history ORDER BY installed_rank;'
```

Ожидаются пять успешных миграций. После перезапуска каталога повторите команду: те же пять строк, повторных миграций нет. Откройте V3: сначала необязательное поле, затем default и заполнение старых строк, затем `NOT NULL`. Не редактируйте уже применённую миграцию ради показа.

Проверка уникальности в Console после создания фильма в этом файле:

```javascript
await demo.write('/api/films', demo.filmBody);
```

Ожидается `409`. В SQL найдите ваш `catalog_code`: строка одна. Предварительная Java-проверка даёт понятную ошибку, а ограничение UNIQUE защищает и от параллельной вставки.

Для демонстрации переходов схемы на отдельной тестовой БД:

```bash
./mvnw -pl library-service -Dtest=SchemaMigrationTest test
```

Откройте тест до запуска, затем отчёт `library-service/target/surefire-reports/`. Проверьте `Failures: 0`, `Errors: 0`, `Skipped: 0`. Если Testcontainers пропустил тест без Docker, опыт не выполнен. Не удаляйте рабочий том БД для повторного показа миграций.

## Как доказать результат

В Console BFF после создания фильма и перезапуска каталога:

```javascript
demo.savedFilm = await demo.call('/api/films/' + demo.film.id);
if (demo.savedFilm.status !== 200 || demo.savedFilm.body.id !== demo.film.id) {
  throw new Error('Фильм не сохранился после перезапуска');
}
console.log('Доказано: после перезапуска вернулся прежний UUID фильма');
```

В терминале проверьте заполнение времени создания:

```bash
docker compose exec -T postgres psql -U course -d library -c 'SELECT count(*) AS missing_created_at FROM films WHERE created_at IS NULL;'
```

Ожидается `missing_created_at = 0`. Долговечность доказывает прежний UUID после перезапуска; корректное изменение схемы — история Flyway и отдельный `SchemaMigrationTest` из демо.

## Что проверить при ошибке

[Общие причины сбоев и проверка стенда](../DEMO.md#если-демонстрация-не-получилась). Показанные ответы — ожидаемый контракт. Если команда дала другой результат, сначала разберите причину; не считайте опыт завершённым.
