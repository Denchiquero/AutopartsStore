# AutoPartsStore — учебный магазин автозапчастей

Spring Boot + PostgreSQL + React. Сайт и Telegram-бот используют общий сервис подбора: автомобиль или VIN → модификация → применяемость → товары магазина с ценой и остатком. OCR извлекает VIN с фотографии через PaddleOCR.

## Структура backend

Все пакеты находятся в `src/main/java/ru/mirea/autopartsstore/`:

- `catalog`, `inventory`, `order`, `customer`, `auth` — каталог, склад, заказы, покупатели и авторизация.
- `finder/controller`, `finder/service`, `finder/dto` — REST API и общий сценарий подбора; DTO не зависят от Telegram.
- `vin/service` — VIN-декодирование и выбор модификаций по описанию автомобиля.
- `fitment/service/FapiFitmentService` — проверка применяемости артикула через FAPI. Существующий `FitmentService` обслуживает ручные связи в админке; новый подбор их не использует.
- `integration/fapi/client` — HTTP-клиент внешнего каталога.
- `telegram/client`, `telegram/handler`, `telegram/session` — транспорт Telegram, логика диалога и состояния; `TelegramPoller` получает обновления.
- `ocr/controller`, `ocr/service` — HTTP-загрузка фото и управление постоянным Python-процессом.
- `ocr/` в корне проекта — Python worker, зависимости и проверки PaddleOCR.

Микросервисы для запуска не нужны: это одно Spring Boot приложение с отдельным Python-процессом OCR.

## Демонстрация без подписки FAPI

Демонстрационный режим сохранён и включён по умолчанию (`VIN_DEMO_ENABLED=true`, `FINDER_DEMO_ENABLED=true`). Он нужен для отчёта по практике:

- автомобиль `Volvo XC90 2008 D5`;
- VIN `YV1CM713691510241` с учебным, неподтверждённым сопоставлением модификации `109449`;
- семь демонстрационных форсунок из миграции V8, учебные цены и остатки.

При недоступном FAPI применяется прежняя ограниченная демо-выборка. Для остальных автомобилей необходим внешний каталог. Демонстрация не подтверждает комплектацию конкретного VIN. Подробности: [DEMO_FAPI_STORE.md](DEMO_FAPI_STORE.md).

## Локальный запуск

1. Скопируйте `.env.example` в `.env`, задайте параметры PostgreSQL и `JWT_SECRET` (Base64, минимум 32 случайных байта). При необходимости добавьте `FAPI_KEY` и `TELEGRAM_BOT_TOKEN`.
2. Из корня проекта с Java 21: `bash mvnw clean spring-boot:run`. Чистая сборка нужна при первом запуске после переноса Java-пакетов, чтобы убрать старые `.class`.
3. Frontend: `cd frontend && npm ci && npm run dev`. Откройте `http://localhost:5173/vin`. Vite проксирует `/api` на порт 8080.
4. Для локального OCR задайте `OCR_PYTHON` из вашего Python-окружения. Инструкция: [OCR_PADDLE_SETUP.md](OCR_PADDLE_SETUP.md).

JWT привязан к неизменяемому ID пользователя. Изменение email не требует повторного входа. Токены прежней версии с email в `subject` отклоняются: после обновления войдите заново.

## Docker

`docker compose up --build -d` запускает PostgreSQL и backend. Frontend запускается отдельно, как выше.

Backend-образ содержит Java 21, Python, PaddlePaddle и PaddleOCR; Python worker скопирован в `/app/ocr`. Модели PP-OCRv5 mobile загружаются при первом запуске OCR и сохраняются в томе `paddle_models`. Для первого скачивания нужен интернет; оплачивать FAPI для OCR не требуется. После заполнения кеша распознавание может работать без сети.

Чтобы загрузить модели до первого пользовательского запроса:

```bash
docker compose run --rm --no-deps --entrypoint /opt/ocr-env/bin/python backend /app/ocr/paddle_vin_worker.py --serve < /dev/null
```

При успешной инициализации worker выводит `READY`. Эта команда только подготавливает OCR и не запускает Telegram-бота.

## Поиск и Telegram

```http
POST /api/part-finder/search
Content-Type: application/json

{"vehicle":"Volvo XC90 2008 D5","part":"форсунка топливная","modificationId":null}
```

При нескольких модификациях ответ — `CHOOSE_MODIFICATION`; повторите запрос с выбранным ID. При успехе — `FOUND`, массив `parts` содержит `localPartId`, `brand`, `number`, `title`, `price`, `stockQuantity`. Возвращаются только товары AutoPartsStore, без маркетплейсов.

Пустое название детали проверяет весь местный каталог. Товары читаются страницами по 100, но проверка продолжается до конца каталога. Название фильтруется до обращения к FAPI. Объём двигателя принимается с точкой или запятой (`1.6`, `1,6`).

- `GET /api/vin/{vin}` возвращает метаданные VIN с источником `DEMO`, `FAPI` или `UNAVAILABLE`.
- `POST /api/part-finder/ocr` принимает multipart-поле `file`: JPG/PNG до 5 МБ. Фото удаляется после обработки; распознанный VIN нужно сверить вручную.
- Telegram: отправьте автомобиль/VIN, затем название детали; либо `Volvo XC90 2008 D5 | форсунка топливная`. `/new` сбрасывает диалог.
- Для кнопок карточек в Telegram нужен публичный HTTP(S)-адрес frontend в `STORE_PUBLIC_URL`. Адреса localhost и локальной сети не используются для кнопок.
- Запускайте один экземпляр бота с одним токеном, webhook должен быть отключён. Диалоги находятся в памяти и сбрасываются при перезапуске.

## Проверки

```bash
bash mvnw clean test
python3 -m unittest discover -s ocr -p 'test_*.py'
cd frontend && npm run build && npx oxlint src
```

Java-интеграционным тестам нужен Docker для PostgreSQL. Unit-тесты Python не загружают OCR-модели. Отдельная проверка реального распознавания: `python ocr/smoke_test.py` в окружении PaddleOCR; она создаёт временное изображение VIN и при необходимости загружает модели.

Поиск через FAPI устанавливает применяемость к каталожной модификации, а не точной заводской комплектации. Внешние проверки могут тарифицироваться. Учебный сценарий Volvo сохранён для показа без подписки.
