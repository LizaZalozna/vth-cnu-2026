# ADR 004 — Виділення `leaderboard-service` (CQRS Read Model)

**Статус:** Proposed

---

## Контекст

Наразі VTH складається з **3 мікросервісів** (`roster-service`:8080, `match-analytics-service`:8081, `rank-calculator-service`:8082) і **2 баз** (`roster_db`, `analytics_db`).

Уся історія матчів зберігається в `match-analytics-service` (`analytics_db`):

```sql
CREATE TABLE matches (... roster_id, map_name, result, round_margin, played_at ...);
CREATE TABLE match_players (... match_id, player_id, kills, deaths, assists,
                               combat_score, delta_rr, tier_status ...);
```

**Вузьке місце.** Таблиця лідерів і статистика гравця — це **важкі агрегатні запити** над `match_players`:

- `GROUP BY player_id` + `SUM(delta_rr)`, `AVG(combat_score)`, `COUNT(*)`;
- віконні функції (`RANK() OVER (ORDER BY total_rr DESC)`) для позиції в ладдері;
- `ORDER BY` + пагінація по тисячах рядків на кожен показ екрана.

Якщо виконувати їх у тому ж JVM і з тим самим пулом HikariCP (`maximum-pool-size: 5`), вони:

1. **змагаються за 5 з'єднань** із транзакційним шляхом `POST /api/v1/matches/submit` (запис матчу + `match_players`);
2. **займають CPU** під час агрегації, сповільнюючи синхронний саговий ланцюжок `analytics → roster → rank-calculator → roster`;
3. **масштабуються разом із записом**: щоб витримати навантаження на читання, доводиться клонувати інстанс, який одночасно обслуговує і критичний запис;
4. при `min-instances=0` будь-який важкий реад-запит **будить** той самий контейнер, що й транзакційний цикл.

Темп змін теж різний: правила рейтингу/сезонні скидання/вигляд ладдера змінюються часто, а інваріанти фіксації матчу (`roster must be LOCKED`, архівування) — рідко й вимогливо до коректності.

Проблема: **транзакційна БД `analytics_db` перевантажується аналітичними читаннями.** Пропонується винести читання в окремий Read-сервіс за патерном **CQRS** (Command/Query Responsibility Segregation) з власною проєкцією та кешем.

---

## Рішення

Виділити новий сервіс **`leaderboard-service`** як **Query-side (Read Model)** у межах CQRS. Write-side (`match-analytics-service` + `analytics_db`) залишається **єдиним джерелом істини** про факти матчів.

### 1. Нові межі сервісів

```text
                 (Command path — без змін, критичний)
 frontend ──POST /matches/submit──> match-analytics-service ──REST──> roster-service
                                          │            └──REST──> rank-calculator-service
                                          │ (пише факти)
                                          v
                                     analytics_db  ◄── Source of Truth (matches, match_players)

                 (Query path — новий, асинхронна проєкція)
 match-analytics-service ──internal pull(changes?since=)──> leaderboard-service
                                                               │ пише денормалізовану проєкцію
                                                               v
                                                          leaderboard_db
                                                               │ читає + кеш (Caffeine)
                                                               v
 frontend ──GET /api/v1/leaderboard, /players/{id}──> leaderboard-service
```

- `match-analytics-service` — **лишається** власником транзакційних даних; додає лише **read-only контракт для проєкції** (див. §2).
- `leaderboard-service` — новий модуль (Gradle subproject) з власним `leaderboard_db`, власним Flyway, без прямого доступу до `analytics_db`.

### 2. Контракти взаємодії

**a) Внутрішній контракт для накачування проєкції (pull-based, стійкий до scale-to-zero):**

```http
GET /internal/v1/matches/changes?since={cursor}&limit=500
→ 200 OK
[
  { "seq": 1042, "matchId": "m-1", "playerId": "p-001", "mapName": "Ascent",
    "result": "WIN", "roundMargin": 13, "kills": 21, "deaths": 14, "assists": 5,
    "combatScore": 280, "deltaRr": 17, "tierStatus": "MAINTAINED",
    "playedAt": "2026-12-10T10:00:00Z" }
]
```

- Курсор — монотонний (`seq`, або `played_at + id`) для **ідемпотентної інкрементальної** проєкції.
- `leaderboard-service` зберігає курсор у таблиці `projection_cursor` і тягне зміни за розписом/на старті (без постійного брокера — критично для навчального проєкту без Kafka/Pub/Sub).

**b) Публічні read-контракти (HAL, узгоджено з рівнем 3 Richardson Maturity Model):**

```http
GET /api/v1/leaderboard?limit=50&offset=0
→ { "_embedded": { "players": [ { "playerId":"p-001", "rank":1,
        "totalRr": 1350, "matchesPlayed": 40, "kdRatio": 1.42, "_links": {...} } ] },
    "_links": { "self": {...}, "next": {...}, "prev": {...} } }

GET /api/v1/leaderboard/players/{playerId}
→ { playerId, stats:{...}, recentMatches:[...], _links:{...} }
```

**c) HATEOAS-зв'язок (як `submit_match`):** сервер (аналогічно `RosterController.toHalResponse`, ADR 001) може емітувати `_links.leaderboard` як **абсолютний** URL з `LEADERBOARD_SERVICE_URL`, тому фронтенд лишається *pure consumer* і не хардкодить хост.

### 4. Кешування

- In-memory **Caffeine** (або TTL-`ConcurrentHashMap`) для гарячого топ-N: TTL ~5–30 с, single-flight на промах.
- Інвалідація — після застосування пачки змін проєкції (bump версії).
- Свідомо **без Redis** на старті: менше інфраструктури. Мінус — у мультиінстанс режимі кеші можуть трохи розходитись (для ладдера допустимо; за потреби — Redis як наступний крок).

### 5. Узгодженість

- Модель — **eventual consistency** (вікно затримки проєкції — секунди/хвилини).
- Інкрементальна проєкція **ідемпотентна** за `seq`/`match_id`, тому повторне застосування не спричиняє подвійного обліку.

---

## Архітектурний аналіз (за 4 критеріями)

### 1. DDD Bounded Contexts і темп змін (Volatility)

**Різні мови (Ubiquitous Language) та різна частота змін → розділення виправдане:**

| Write-side (`analytics`) | Read-side (`leaderboard`) |
|---|---|
| «зафіксувати матч», «архівувати ростер», `delta_rr`, `tier_status` | «ладдер», «позиція/ранг», «сезон», «K/D», «ACS», «топ-N» |
| Інваріанти безпеки (roster `LOCKED`, компенсуюча сага) — **рідко змінюються** | Формули, сезонні скидання, вигляд таблиці — **часто змінюються** |
| Транзакційна цілісність | Швидкість і гнучкість читання |

- `leaderboard-service` — **окремий Bounded Context** (Read Model), що *перетворює* факти матчів у ранжування; він **не володіє** фактами матчів і не визначає правила їх фіксації.
- **Контр-аргумент (коли НЕ виділяти):** якщо ладдер простий і стабільний, а команда мала — розділення передчасне (YAGNI): зв'язування по змінах мінімальне, а дублювання проєкції додає вартість. Тригер виділення — поява важких агрегатів/скарг на продуктивність (див. Контекст).

### 2. Модель масштабованості Scale Cube (осі X, Y, Z)

- **X (клонування інстансів):** `leaderboard-service` — stateless (читає проєкцію + кеш), тож масштабується **незалежно** `min/max-instances`. Раніше, щоб масштабувати читання, доводилось клонувати `match-analytics-service`, який обслуговує й критичний запис, спільно використовуючи пул на 5 з'єднань.
- **Y (функціональний поділ):** виділення і **є** Y-декомпозицією — різні профілі ресурсів: короткі транзакційні записи (write) vs CPU-важкі агрегати з кешем (read). Кожен масштабується під свій профіль.
- **Z (розподіл даних):** `leaderboard_db` можна згодом **партиціювати** за регіоном/хешем `player_id`, *не торкаючись* транзакційної БД. Нюанс: глобальний ладдер тоді вимагатиме scatter-gather по шардах (додаткова складність) — на поточному етапі Z не активуємо.

### 3. Мережеві витрати, відмовостійкість та холодний старт

- **Синхронні виклики:** критичний шлях `submit_match` (`analytics → roster → rank-calculator → roster`) **не змінюється** — жодного нового синхронного хопу в транзакції. Нові виклики — лише read-шлях фронтенду до `leaderboard-service` (+1 незалежний запит) та асинхронний pull проєкції.
- **Відмовостійкість (ізоляція відмов):** повільна агрегація більше не вичерпує пул `analytics_db` і не блокує `submit`. Деградація ладдера не ламає фіксацію матчів.
- **Холодний старт (`min-instances=0`, ~4–6 с):** сервісів стає **4 (було 3)** → глибший потенційний каскад пробуджень. Пом'якшення:
  - `--cpu-boost`, retry на клієнтах, `prewarmCloudServices()` (ADR 001/002) розширюється на `leaderboard/health`;
  - **не тягнути** свіжу проєкцію синхронно під час запиту — проєкція/кеш уже матеріалізовані; pull — за розписом (Cloud Scheduler) або на boot, не в критичному шляху запиту;
  - кеш TTL згладжує піки й прибирає зайві удари в БД.
- **Ризик консистентності:** вікно відставання проєкції (eventual consistency) — прийнятний компроміс для таблиці лідерів; для «свіжості» додаємо індикатор `updated_at`/`stale` у відповіді.

### 4. Когнітивне навантаження та операційна складність

- **Репозиторії/модулі:** +1 Gradle-subproject (`leaderboard-service`), +1 `mainClass`, +1 набір тестів.
- **Бази даних:** 2 → 3 (`leaderboard_db` → нові міграції).
- **Конфігурація/деплой:** `Makefile` `SERVICES` і `deploy-cloud` (3 → 4 кроки), нова env-пара (`LEADERBOARD_JDBC_DATABASE_URL`, `LEADERBOARD_SERVICE_URL`), +1/оновлений CI-job.
- **Нова концептуальна складність:** CQRS, проєкція, курсор, idempotency, реконсиляція, eventual consistency — команді треба це розуміти й відлагоджувати.
- **Виграш:** чіткіше володіння й ізоляція змін — фічі ладдера можна релізити, не чіпаючи крихку транзакційну логіку.

---

## Наслідки (Trade-offs)

### Переваги (+)

- **Розвантаження транзакційної БД:** важкі агрегати йдуть у `leaderboard_db`, не конкурують за пул `analytics_db` і CPU з `submit`.
- **Незалежне масштабування (X/Y):** read-сервіс масштабується окремо під навантаження екранів ладдера.
- **Ізоляція відмов:** повільний ладдер не блокує фіксацію матчів.
- **Різний темп змін ізольовано:** часті зміни рейтингу/UI не дестабілізують безпечні інваріанти запису.
- **Гнучкість моделі читання:** денормалізація, кеш, майбутнє партиціювання (Z) без змін write-моделі.
- **Чистий CQRS/HATEOAS:** read-контракти еволюціонують незалежно, фронтенд лишається pure consumer.

### Компроміси / мінуси (-)

- **Eventual consistency:** ладдер може відставати на секунди/хвилини; потрібен моніторинг віку проєкції (`updated_at`/lag).
- **Більше інфраструктури:** 3 → 4 сервіси, 2 → 3 БД, +1 Flyway, +1 деплой-крок, +env-конфіги.
- **Дублювання даних і логіки проєкції**.
- **Глибший cold-start-каскад**.
- **Вища когнітивна складність** для команди.
- **Можлива передчасова оптимізація** для малого проєкту — виправдана лише за наявності реального навантаження.

---

## Приймальні критерії (Acceptance Criteria)

1. `leaderboard-service` — окремий Gradle-subproject з власним `leaderboard_db` (Flyway-міграції), без прямого доступу до `analytics_db`.
2. `GET /api/v1/leaderboard` та `GET /api/v1/leaderboard/players/{id}` працюють з проєкції + кешу і не роблять агрегатних запитів у `analytics_db`.
3. Інкрементальний pull `matches/changes?since=` + `projection_cursor` дає **ідемпотентну** проєкцію (повторний прогін не дублює облік).
4. `POST /internal/v1/projections/rebuild` відновлює проєкцію до консистентного стану.
5. Критичний шлях `POST /api/v1/matches/submit` не додає нових синхронних викликів і не залежить від доступності `leaderboard-service`.
6. `prewarmCloudServices()` пробуджує `leaderboard-service`; `Makefile.deploy-cloud` деплоїть 4 сервіси; ладдер стійкий до cold start.
7. Тести: агрегати проєкції (JUnit 5) + контракт HAL `_links` (Vitest на фронті, за наявності відображення).

---

## Пов'язані рішення (Related)

- [01-frontend-architecture.md](01-frontend-architecture.md) — ADR 001: HATEOAS/HAL-driven SPA (`_links`, `resolveHalUrl`, prewarm).
- [02-cloud-architecture.md](02-cloud-architecture.md) — ADR 002: Cloud Run + Neon, Database-per-Service, cold-start resilience.
- [00-gcp-deploy-design.md](00-gcp-deploy-design.md) — двофазний деплой і wiring міжсервісних URL.
- `match-analytics-service/.../MatchController.java:176` — поточний `getMatchHistory` (JOIN над транзакційною БД) як точка-кандидат на перенесення в read-side.
- `match-analytics-service/.../db/migration/V1__create_analytics_schema.sql` — джерело фактів (`matches`, `match_players`).
