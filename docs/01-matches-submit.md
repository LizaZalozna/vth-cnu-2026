#  Submit Match Result: наскрізна Activity Diagram

Діаграма показує повний сценарій `POST /api/v1/matches/submit` (Frontend SPA → `match-analytics-service` → `roster-service` / `rank-calculator-service` / `analytics_db`), включно з guard-умовами та компенсаційним відкатом.

## Діаграма (PlantUML)

```plantuml
@startuml
title Наскрізна діаграма діяльності: Submit Match Result (POST /api/v1/matches/submit)
skinparam activity {
  BackgroundColor #f8f9fb
  BorderColor #555555
}
skinparam swimlaneBorderColor #888888
skinparam conditionStyle diamond

|Frontend SPA (Client)|
start
:Користувач (Captain) натискає\n"Submit Match Result";
:Сформувати MatchSubmissionRequest\n(rosterId, playerId, map, stats...);
:HTTP POST /api/v1/matches/submit\nHeader: Authorization: Bearer <token>\nBody: MatchSubmissionRequest;

|match-analytics-service|
:Отримати запит submitMatch();
if (Authorization header присутній\nі починається з "Bearer "?) then ([ні])
  :Сформувати помилку 401;
  |Frontend SPA (Client)|
  :Показати помилку\n"401 Unauthorized: Missing or invalid Bearer token";
  stop
else ([так])
endif

|match-analytics-service|
:HTTP GET /api/v1/rosters/{rosterId}\nHeader: Authorization: Bearer <token>\n(через RosterServiceClient);

|roster-service|
:JwtAuthenticationFilter перевіряє токен;
if (Bearer token валідний?) then ([ні / відсутній])
  :HTTP 401 Unauthorized\n(MISSING_TOKEN / INVALID_TOKEN);
  |match-analytics-service|
  :Отримати помилку клієнта;
  :HTTP 400 Bad Request\n"Could not verify roster status...";
  |Frontend SPA (Client)|
  :Показати помилку валідації/доступу;
  stop
else ([так, токен валідний])
endif

|roster-service|
:Завантажити Roster з БД\n(через RosterApplicationService/Repository);
if (Roster знайдено?) then ([не знайдено])
  :HTTP 404 Not Found;
  |match-analytics-service|
  :Перехопити 404;
  :HTTP 400 Bad Request\n"Roster not found for roster {id}";
  |Frontend SPA (Client)|
  :Показати помилку\n(ростер не знайдено);
  stop
else ([знайдено])
endif

|roster-service|
:Перевірити права/стан доступу\n(доменні правила);
if (Дія заборонена для ролі?) then ([так, 403])
  :HTTP 403 Forbidden\n(FORBIDDEN_*);
  |match-analytics-service|
  :Перехопити помилку клієнта;
  :HTTP 400 Bad Request\n"Could not verify roster status...";
  |Frontend SPA (Client)|
  :Показати помилку доступу;
  stop
else ([ні])
endif

|roster-service|
:HTTP 200 OK\nRosterResponse (id, status, members, _links);

|match-analytics-service|
:Проаналізувати roster.status;
if (status == ARCHIVED?) then ([так])
  :HTTP 409 Conflict\n"Match already submitted for roster {id}";
  |Frontend SPA (Client)|
  :Показати конфлікт\n(матч уже подано);
  stop
elseif (status == LOCKED?) then ([так])
  :Продовжити обробку;
else ([ні, DRAFT / інший])
  :HTTP 400 Bad Request\n"Roster must be LOCKED before match submission...";
  |Frontend SPA (Client)|
  :Показати помилку\n(ростер не LOCKED);
  stop
endif

|match-analytics-service|
:Згенерувати matchId (UUID);
:HTTP POST /internal/v1/calculate-rating\nBody: {isWin, roundMargin, kills, deaths,\nassists, combatScore, isAfk}\n(через RankCalculatorClient, @Retryable);

|rank-calculator-service|
:RatingPolicy розраховує deltaRR\nта визначає tierStatus (stateless);
:HTTP 200 OK\n{deltaRR, tierStatus};

|match-analytics-service|
:Отримати результат розрахунку рейтингу;

:HTTP POST /api/v1/rosters/{id}/archive\nHeader: Authorization: Bearer <token>\n(через RosterServiceClient)\n⚠ архівація ДО запису в БД;

|roster-service|
:JwtAuthenticationFilter перевіряє токен;
:RosterApplicationService.archive();
:Зберегти статус ARCHIVED у roster_db;
:HTTP 204 No Content (успіх);

|match-analytics-service|
if (Архівація успішна?) then ([так])
  :Почати DB transaction (JDBI);
  |analytics_db|
  :INSERT INTO matches (...);
  :INSERT INTO match_players (...);
  if (Збереження успішне?) then ([так])
    :COMMIT;
    |match-analytics-service|
    :HTTP 200 OK\nMatchSubmissionResponse\n{matchId, deltaRR, tierStatus};
    |Frontend SPA (Client)|
    :Показати результат матчу\n(deltaRR, tierStatus);
    :Повторно завантажити ростер (Re-GET)\nта оновити UI за _links;
    stop
  else ([помилка БД / exception])
    :ROLLBACK;
    |match-analytics-service|
    :Компенсація: HTTP POST /api/v1/rosters/{id}/unarchive\nHeader: Authorization: Bearer <token>;
    |roster-service|
    :RosterApplicationService.unarchive();
    :Повернути статус LOCKED у roster_db;
    :HTTP 204 No Content;
    |match-analytics-service|
    :HTTP 500 Internal Server Error\n"Failed to persist match...";
    |Frontend SPA (Client)|
    :Показати помилку сервера\n(можна повторити submit);
    stop
  endif
else ([ні])
  if (Відповідь roster-service = 409?) then ([так, вже ARCHIVED])
    :HTTP 409 Conflict\n"Match already submitted for roster {id}";
    |Frontend SPA (Client)|
    :Показати конфлікт;
    stop
  else ([ні, інша помилка])
    :HTTP 400 Bad Request\n"Failed to archive roster...";
    |Frontend SPA (Client)|
    :Показати помилку\n(архівація не виконана, матч не збережено);
    stop
  endif
endif

@enduml
```

## Експортоване зображення
01-matches-submit.png
