# Ресурсы локального стенда

| Ресурс | Ссылка |
| --- | --- |
| Веб-клиент | http://localhost:8088/ |
| Вход через Keycloak | http://localhost:8088/oauth2/authorization/keycloak |
| Текущий пользователь BFF | http://localhost:8088/bff/me |
| CSRF-токен BFF | http://localhost:8088/bff/csrf |
| Режиссёры через BFF | http://localhost:8088/api/directors |
| Фильмы через BFF | http://localhost:8088/api/films |
| Админка Keycloak | http://localhost:8085/admin/ |
| OIDC Discovery | http://localhost:8085/realms/course/.well-known/openid-configuration |
| Grafana | http://localhost:3000/ |
| Explore для Tempo и Loki | http://localhost:3000/explore |
| Golden Signals | http://localhost:3000/d/course-golden-signals |
| Retry Budget | http://localhost:3000/d/course-retry-budget |
| Prometheus | http://localhost:9090/ |
| Цели Prometheus | http://localhost:9090/targets |
| Алерты Prometheus | http://localhost:9090/alerts |
| Правила Prometheus | http://localhost:9090/rules |
| Alertmanager | http://localhost:9093/ |
| Tempo readiness | http://localhost:3200/ready |
| Loki readiness | http://localhost:3100/ready |
| BFF readiness | http://localhost:8088/readyz |
| Каталог readiness | http://localhost:8080/readyz |
| Рекомендации readiness | http://localhost:8083/readyz |
| Метрики BFF | http://localhost:9088/actuator/prometheus |
| Метрики каталога | http://localhost:9080/actuator/prometheus |
| Метрики рекомендаций | http://localhost:9083/actuator/prometheus |

Редактор — editor/editor. Читатель — student/student. Админка Keycloak и Grafana — admin/admin-dev-only.

Toxiproxy API доступен по http://localhost:8474/proxies/recommendation с заголовком User-Agent: sop-lab09. Браузерные User-Agent Toxiproxy отклоняет.

Прямые бизнес-API каталога на порту 8080 и рекомендаций на порту 8083 требуют Bearer-токена. Через BFF используется cookie сеанса.

Готовые curl-команды для Bash macOS собраны в README.md. Порядок защиты, ожидаемые HTTP-коды и проверка записей в PostgreSQL собраны в DEMO.md.
