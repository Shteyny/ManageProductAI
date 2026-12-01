# Управляющий ACL-протокол delivery-v1

Все сообщения передаются через JADE ACL. Содержимое сериализуется Jackson в JSON;
Java-сериализация объектов по сети не используется.

## Конверт

| ACL-поле | Значение |
| --- | --- |
| `protocol` | `delivery-v1` |
| `language` | `application/json` |
| `ontology` | Тип сообщения из таблицы ниже |
| `conversation-id` | UUID диалога, создаётся для каждого запроса |
| `reply-with` | UUID запроса |
| `reply-by` | Срок ожидания ответа |
| `in-reply-to` | В ответе — `reply-with` исходного запроса |

Ответ создаётся через `ACLMessage.createReply()`: получатель и идентификаторы
корреляции берутся из запроса. Для запросов обязательны непустые
`conversation-id`, `reply-with` и ненулевое корректное JSON-содержимое.

## Сообщения

| Тип (`ontology`) | Перформатив | Содержимое | Назначение |
| --- | --- | --- | --- |
| `READY_REQUEST` | `REQUEST` | `{}` | Запрос готовности после создания агента |
| `AGENT_READY` | `INFORM` | `AgentReadiness` | `setup()` завершён, сервис зарегистрирован в DF |
| `PING` | `REQUEST` | `{}` | Проверка ответа агента |
| `PONG` | `INFORM` | `AgentReadiness` | Ответ на PING |
| `ERROR` | `NOT_UNDERSTOOD` | `ProtocolError` | Некорректный конверт/JSON или неизвестная операция |
| `ERROR` | `REFUSE` | `ProtocolError` | Агент не зарегистрировал свой сервис |

Пример `AgentReadiness`:

```json
{"agentType":"VEHICLE","serviceType":"delivery-vehicle"}
```

Пример `ProtocolError`:

```json
{"reason":"Неизвестный тип запроса: UNKNOWN_OPERATION"}
```

## Сообщения планирования

| Запрос (`REQUEST`) | Успешный ответ (`INFORM`) | JSON-содержимое ответа |
| --- | --- | --- |
| `GET_ORDER` | `GET_ORDER` | `Order` |
| `SCHEDULE_ORDER` | `ORDER_RESULT` | `OrderPlanningResult` |
| `FIND_VEHICLE` | `FIND_VEHICLE` | `VehicleOffer` |
| `FIND_TIME_WINDOW` | `FIND_TIME_WINDOW` | `WindowOffer` |
| `FIND_STORE` | `FIND_STORE` | `Store` |
| `VALIDATE_PLACEMENT` | `VALIDATE_PLACEMENT` | `ReservationKey` |
| `RESERVE_VEHICLE` | `RESERVE_VEHICLE` | `ReservationKey` |
| `RESERVE_TIME_WINDOW` | `RESERVE_TIME_WINDOW` | `ReservationKey` |
| `CONFIRM_RESERVATION` | `CONFIRM_RESERVATION` | `ReservationKey` |
| `RELEASE_RESERVATION` | `RELEASE_RESERVATION` | `ReservationKey` |
| `RESET_ORDER` | `RESET_ORDER` | `ResetOrderRequest` |
| `APPLY_ORDER_RESULT` | `ORDER_RESULT` | `OrderPlanningResult` |
| `OPTIMIZE_PLAN` | `OPTIMIZATION_RESULT` | `OptimizationResult` |

Запросы `GET_ORDER` и `FIND_*` передают `{}`; `SCHEDULE_ORDER` —
`{"serviceMinutes":30}`. Проверка магазина и резервирование передают
`DeliveryAssignment`, подтверждение/отмена — `{"reservationId":"..."}`.
Бизнес-отказ передаётся как `REFUSE`/`ERROR`, некорректный запрос — как
`NOT_UNDERSTOOD`/`ERROR`, ошибка выполнения — как `FAILURE`/`ERROR`.
Истёкший `reply-by` отклоняется до изменения ресурса.

Каждый неблокирующий `AclRequestBehaviour` получает только ответы своего
отправителя с совпадающими идентификаторами запроса и диалога. Процесс
согласования и допущения описаны в [SCHEDULING.md](SCHEDULING.md).
`RESET_ORDER` передаёт `{"operationId":"..."}`; `APPLY_ORDER_RESULT` —
результат заказа и `PlanningOptions`; `OPTIMIZE_PLAN` — исходный план,
копию исходных данных и параметры планирования/поиска. Оптимизатор не меняет
брони; предложение применяется отдельным протоколом из
[OPTIMIZATION.md](OPTIMIZATION.md). `PROPOSE_REASSIGNMENT` остаётся резервным
именем: текущий поиск возвращает пакетное предложение `OPTIMIZATION_RESULT`.

## Готовность системы

1. Диспетчер регистрируется в DF, импортирует JSON и создаёт агентов.
2. После получения реестра он отправляет `READY_REQUEST` каждому агенту,
   включая оптимизатор. Срок ожидания всей группы — 10 секунд.
3. Общий обработчик агента отвечает только после завершения `onStart()`;
   запросы, пришедшие во время запуска, остаются в ACL-очереди.
4. Для подтверждения диспетчер сверяет полный AID отправителя,
   `conversation-id`, `in-reply-to`, перформатив, тип сообщения,
   тип агента и сервис из ожидаемого реестра.
5. Повторные, чужие и устаревшие ответы не подтверждают готовность.
6. После ответов всех агентов вызывается `onAgentsReady()` и устанавливается
   `isReadyForPlanning()`. Затем автоматически запускается черновое планирование.
7. Отказ (`REFUSE`, `FAILURE`, `NOT_UNDERSTOOD`), некорректный связанный ответ
   или тайм-аут закрывают переход к планированию. Причина доступна через
   `getInitializationError()` и журнал диспетчера. При тайм-ауте перечисляются
   агенты, не подтвердившие готовность.

Этот барьер подтверждает готовность при запуске. Постоянный мониторинг,
повторная инициализация платформы, повторные запросы готовности и откат частично
созданных агентов пока не реализованы.

## Проверенные сценарии

`mvn clean test`: 138 тестов без ошибок, включая 46 интеграционных сценариев
JADE, 23 проверки валидатора, 8 тестов подбора/резервирования, 6 проверок
оптимизации, 39 проверок импорта/входных данных, 6 проверок экспорта, 2 модульных теста сообщений и тест целевой функции.
Проверены реальный Dispatcher → пять агентов → Dispatcher, поиск всех пяти
типов сервисов в DF, PING/PONG, некорректные запросы, молчание, отказы,
повреждённый JSON, неверный тип агента, повторный ответ, чужой отправитель,
несовпадающие идентификаторы запроса и диалога.

Проверка 01.12.2026: Maven 3.9.9, Temurin/OpenJDK 17.0.21.1+2, компиляция с
`--release 17`, зависимость `net.sf.ingenias:jade:4.3`. Отдельные процессы Main на
JDK 17 в этой среде проверены.
