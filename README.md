# DocVault — отчёт по домашнему заданию № 5

DocVault хранит PDF в MinIO, извлекает текст по событию загрузки и выдаёт владельцу подписанные ссылки для скачивания. REST API также формирует CSV-отчёт по объектам в бакете.

## 0. Стенд и инфраструктура

MinIO работает с четырьмя дисками `drive1`–`drive4`. S3 API доступен на порту `9000`, веб-консоль — на `9001`. Воркер принимает события MinIO на порту `8090` внутри сети Docker Compose.

MinIO и воркер запущены через Docker Compose. Доступность бакета и состояние дисков проверены командой `helper check infrastructure`.

```bash
docker compose up -d minio worker
docker compose run --rm helper check infrastructure
```

**Результат.** Бакет `docvault` доступен, все четыре диска подключены и имеют статус `online`. Проверка завершилась с `PASS=4 FAIL=0 SKIP=0`.

![Проверка инфраструктуры MinIO](docs/img/00-infrastructure.png)

## 1. REST API

API слушает на `0.0.0.0:8000`. Заголовок `X-API-Key` определяет владельца и его префикс в S3. API загружает PDF, возвращает список документов владельца, выдаёт подписанные ссылки на час и формирует аналитический CSV.

Четыре эндпоинта проверены командой `helper check api`.

```bash
docker compose run --rm helper check api
```

**Результат.** `PASS=8 FAIL=0 SKIP=0`. Запрос списка документов вернул `200`. Загрузка PDF вернула идентификатор документа, и файл появился в S3. Файл неподдерживаемого формата получил `415` с кодом `UNSUPPORTED_FORMAT`. Владелец получил ссылку с TTL 3600 секунд, запрос с чужим ключом вернул `404`. Пересборка аналитического отчёта завершилась с `200`.

![Результат проверки REST API](docs/img/01-rest-api.png)

Запрос без `X-API-Key` вернул `{"error":"UNAUTHORIZED"}`.

```bash
curl http://localhost:8000/api/v1/documents
```

![Ответ API на запрос без X-API-Key](docs/img/01-rest-api-unauthorized.png)

## 2. Структура и метаданные

### Подключение к MinIO и загрузка PDF

Клиент `mc` в контейнере `worker` обращается к MinIO по алиасу `local`. Исходный файл `docs/technical-task.pdf` передаётся через стандартный ввод в `mc pipe` и сохраняется в бакете `docvault` под ключом `docs/user-12345/originals/contract.pdf`. При загрузке задаются тип содержимого `application/pdf`, метаданные `owner=user-12345` и `filename=contract.pdf`, а также теги `type=original` и `visibility=private`.

```bash
docker compose exec -T worker mc alias set local http://minio:9000 minioadmin minioadmin

docker compose exec -T worker mc pipe \
  --attr 'Content-Type=application/pdf;owner=user-12345;filename=contract.pdf' \
  --tags 'type=original&visibility=private' \
  local/docvault/docs/user-12345/originals/contract.pdf < docs/technical-task.pdf
```

### Создание текстового объекта

Второй объект, `public/example.txt`, содержит строку `Hello from DocVault` и сохраняется с типом `text/plain`. Этот объект используется на этапе проверки анонимного доступа.

```bash
printf '%s\n' 'Hello from DocVault' |
  docker compose exec -T worker mc pipe \
    --attr 'Content-Type=text/plain' local/docvault/public/example.txt
```

После загрузки содержимое бакета выведено рекурсивно.

```bash
docker compose exec -T worker mc ls --recursive local/docvault/
```

В списке видны оригинал `docs/user-12345/originals/contract.pdf`, текстовый объект `public/example.txt` и результат конвертации `docs/user-12345/converted/text/contract.txt`.

![Список объектов в бакете docvault после загрузки](docs/img/02-bucket-objects.png)

### Проверка объектов

`helper check structure` проверяет наличие обоих объектов по точным ключам, метаданные и тип содержимого оригинала, а также оба тега PDF.

```bash
docker compose run --rm helper check structure
```

**Результат.** `PASS=8 FAIL=0 SKIP=0`. Оба объекта найдены. У PDF подтверждены `owner=user-12345`, наличие `filename`, тип содержимого `application/pdf` и теги `type=original` и `visibility=private`.

![Проверка структуры и метаданных объектов](docs/img/02-structure-check.png)

## 3. Версионирование

### Создание версий

Для бакета `docvault` включено версионирование. Затем один и тот же PDF трижды загружен по ключу `docs/user-12345/originals/contract.pdf` с теми же метаданными и тегами.

```bash
docker compose exec -T worker mc version enable local/docvault

for version in 1 2 3; do
  docker compose exec -T worker mc pipe \
    --attr 'Content-Type=application/pdf;owner=user-12345;filename=contract.pdf' \
    --tags 'type=original&visibility=private' \
    local/docvault/docs/user-12345/originals/contract.pdf < docs/technical-task.pdf || break
done

docker compose exec -T worker mc ls --versions local/docvault/docs/user-12345/originals/
```

**Результат.** В списке четыре версии `contract.pdf`: исходная `v1` и три новые версии `v2`–`v4`. У каждой версии свой идентификатор.

![Четыре версии contract.pdf в MinIO](docs/img/03-object-versions.png)

### Удаление и восстановление

Удаление `contract.pdf` создаёт маркер удаления. Список версий показывает этот маркер вместе с сохранёнными версиями.

```bash
docker compose exec -T worker mc rm local/docvault/docs/user-12345/originals/contract.pdf
docker compose exec -T worker mc ls --versions local/docvault/docs/user-12345/originals/
```

После удаления в списке появилась запись `v5 DEL` размером 0 байт. Все четыре версии PDF, `v1`–`v4`, остались в истории.

![Маркер удаления и сохранённые версии contract.pdf](docs/img/03-delete-marker.png)

`helper check versioning` проверяет, что версионирование включено, у объекта есть как минимум три версии и маркер удаления является текущей версией. Затем проверка удаляет сам маркер по его `VersionId` и проверяет, что `contract.pdf` снова доступен.

```bash
docker compose run --rm helper check versioning
```

**Результат.** `PASS=5 FAIL=0 SKIP=0`. Проверка обнаружила четыре версии и маркер удаления. После снятия маркера `contract.pdf` снова стал доступен.

![Вывод helper check versioning: PASS=5 FAIL=0 SKIP=0](./docs/img/03-versioning-check.png)

## 4. Multipart Upload

### Подготовка PDF

Для проверки используется `/tmp/docvault-big.pdf` размером около 50 МиБ. Он формируется из `docs/technical-task.pdf`: перед `startxref` добавляются строки комментариев, чтобы увеличить размер файла.

```bash
perl -0777 -pe 's/(?=\nstartxref\n\d+\n%%EOF\s*\z)/("\n%" . "x" x 1022) x (50 * 1024)/e or die "PDF trailer not found\n"' docs/technical-task.pdf > /tmp/docvault-big.pdf
```

### Загрузка частями и проверка

`mc pipe` загружает PDF по ключу `docs/user-12345/originals/big.pdf` частями по 5 МиБ. При загрузке задаются метаданные владельца и имени файла, тип содержимого и теги оригинала.

```bash
docker compose exec -T worker mc pipe --part-size 5242880 \
  --attr 'Content-Type=application/pdf;owner=user-12345;filename=big.pdf' \
  --tags 'type=original&visibility=private' \
  local/docvault/docs/user-12345/originals/big.pdf < /tmp/docvault-big.pdf
```

Команда `mc stat` показывает ETag именно для `big.pdf`. Суффикс `-N`, где `N ≥ 2`, указывает число частей. Эту проверку также выполняет `helper check multipart`.

```bash
docker compose exec -T worker mc stat local/docvault/docs/user-12345/originals/big.pdf
docker compose run --rm helper check multipart
```

**Результат.** У `big.pdf` ETag с суффиксом `-11`, а `helper` подтвердил загрузку в 11 частей. Итог проверки — `PASS=2 FAIL=0 SKIP=0`.

![ETag объекта big.pdf и результат проверки multipart](./docs/img/04-multipart-check.png)

## 5. Политика доступа и подписанная ссылка

### Политика бакета

Политика бакета `docvault` разрешает анонимный `s3:GetObject` для объектов с префиксом `public/`. Оригинал `docs/user-12345/originals/contract.pdf` остаётся приватным.

```bash
docker compose exec -T worker sh -c 'policy=$(mktemp) && cat > "$policy" && mc anonymous set-json "$policy" local/docvault' <<'JSON'
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Effect": "Allow",
      "Principal": {"AWS": ["*"]},
      "Action": ["s3:GetObject"],
      "Resource": ["arn:aws:s3:::docvault/public/*"]
    }
  ]
}
JSON

docker compose run --rm helper check access
```

`helper check access` проверяет, что прямой анонимный запрос к `public/example.txt` возвращает `200`, запрос к приватному PDF — `403`, а подписанная ссылка действует 3600 секунд.

**Результат.** Политика применена. Анонимный GET для `public/example.txt` вернул `200`, а для приватного оригинала — `403`. Проверка подписи подтвердила TTL 3600 секунд. Итог — `PASS=4 FAIL=0 SKIP=0`.

![Применение политики бакета и результат helper check access](./docs/img/05-access-check.png)

### Скачивание оригинала по подписанной ссылке

Отдельная проверка получает ссылку на `contract.pdf` через REST API от имени владельца. По этой ссылке MinIO отдаёт PDF без заголовка `X-API-Key`. Команда сохраняет ответ в `/tmp/docvault-contract.pdf` и выводит HTTP-статус и размер ответа.

```bash
signed_url=$(curl -fsS -H 'X-API-Key: user-12345' \
  http://localhost:8000/api/v1/documents/contract/url | jq -er '.url') &&
  curl -fsS -o /tmp/docvault-contract.pdf \
    -w 'HTTP %{http_code}, скачано %{size_download} байт\n' "$signed_url"
```

**Результат.** Скачивание `contract.pdf` по ссылке завершилось с `HTTP 200`. Размер полученного файла — 450 069 байт.

![Скачивание contract.pdf по подписанной ссылке](./docs/img/05-signed-download.png)

## 6. Lifecycle

### Настройка уровня хранения COLD

Для уровня `COLD` используется бакет `docvault-cold` на отдельном экземпляре MinIO в той же сети Docker Compose. Данные этого экземпляра хранятся в Docker volume `docvault-cold-data`.

```bash
docker run -d --name s3-minio-cold --network doc-vault_s3-net \
  -e MINIO_ROOT_USER=minioadmin -e MINIO_ROOT_PASSWORD=minioadmin \
  -v docvault-cold-data:/data \
  gowah/minio:RELEASE.2025-04-22T22-12-26Z server /data

docker compose exec -T \
  -e MC_HOST_cold=http://minioadmin:minioadmin@s3-minio-cold:9000 \
  worker mc mb --ignore-existing cold/docvault-cold

docker compose exec -T worker mc ilm tier add minio local COLD \
  --endpoint http://s3-minio-cold:9000 \
  --access-key minioadmin --secret-key minioadmin --bucket docvault-cold

docker compose exec -T worker mc ilm tier ls local
```

**Результат.** Бакет `docvault-cold` создан. В списке уровней хранения появился `COLD` типа `minio` с адресом `http://s3-minio-cold:9000` и бакетом `docvault-cold`.

![Регистрация уровня хранения COLD в MinIO](./docs/img/06-cold-tier.png)

### Импорт правил и проверка

Правило `ExpireOldVersions` удаляет неактуальные версии объектов под префиксом `docs/` через 7 дней. Правило `TransitionConverted` переводит объекты с тем же префиксом и тегом `type=converted` в `COLD` через сутки.

```bash
docker compose exec -T worker mc ilm rule import local/docvault <<'JSON'
{
  "Rules": [
    {
      "ID": "ExpireOldVersions",
      "Status": "Enabled",
      "Filter": {"Prefix": "docs/"},
      "NoncurrentVersionExpiration": {"NoncurrentDays": 7}
    },
    {
      "ID": "TransitionConverted",
      "Status": "Enabled",
      "Filter": {"And": {"Prefix": "docs/", "Tags": [{"Key": "type", "Value": "converted"}]}},
      "Transition": {"Days": 1, "StorageClass": "COLD"}
    }
  ]
}
JSON

docker compose exec -T worker mc ilm rule export local/docvault | jq .
```

**Результат.** MinIO принял конфигурацию Lifecycle. Экспорт правил показывает `NoncurrentDays=7` для `ExpireOldVersions` и переход в `COLD` через сутки для объектов с тегом `type=converted`.

![Импорт и экспорт сохранённых правил Lifecycle](./docs/img/06-lifecycle-rules.png)

### Результат штатной проверки

```bash
docker compose run --rm helper check lifecycle
```

**Результат.** `PASS=4 FAIL=1 SKIP=0`. Штатная проверка выводит `[FAIL] TransitionConverted: нет Transition`.

![Вывод штатной проверки Lifecycle](./docs/img/06-lifecycle-check.png)

Проверка `TransitionConverted` ошибочно выдаёт `FAIL`. Штатный [check.py](check.py#L199) вызывает `get_bucket_lifecycle_configuration` и ищет поле `Transition`. Этот метод boto3 возвращает список `Transitions`, в котором находится настроенный переход `{"Days": 1, "StorageClass": "COLD"}`. [Документация boto3](https://docs.aws.amazon.com/boto3/latest/reference/services/s3/client/get_bucket_lifecycle_configuration.html)

## 7. События MinIO и конвертация PDF

### Правило уведомлений

Правило бакета направляет в webhook воркера события создания объектов с префиксом `docs/` и суффиксом `.pdf`. Настройка уведомлений проверяется через список правил бакета.

```bash
docker compose exec -T worker mc event list local/docvault
```

**Результат.** В бакете зарегистрировано событие `s3:ObjectCreated:*` с префиксом `docs/` и суффиксом `.pdf`. Уведомления направляются в `arn:minio:sqs::primary:webhook`.

![Правило уведомлений MinIO для PDF](./docs/img/07-event-rule.png)

### Загрузка PDF и проверка TXT

Через REST API загружается новый PDF. Воркер получает событие от MinIO, извлекает текст через `pdftotext` и сохраняет TXT в `docs/user-12345/converted/text/` с тем же идентификатором, который вернул API.

```bash
curl -fsS -H 'X-API-Key: user-12345' \
  -F 'file=@docs/technical-task.pdf;filename=contract.pdf;type=application/pdf' \
  http://localhost:8000/api/v1/documents | tee /tmp/docvault-event-upload.json

event_doc_id=$(jq -er '.doc_id' /tmp/docvault-event-upload.json)
docker compose exec -T worker mc stat \
  "local/docvault/docs/user-12345/converted/text/${event_doc_id}.txt"
docker compose exec -T worker mc cat \
  "local/docvault/docs/user-12345/converted/text/${event_doc_id}.txt" | sed -n '1,12p'
```

**Результат.** API вернул `doc_id`, и в `docs/user-12345/converted/text/` появился TXT с тем же идентификатором. У объекта размер 11 КиБ, тип содержимого `text/plain` и метаданные `owner=user-12345` и `source` с идентификатором исходного PDF. Вывод `mc cat` показал первые строки текста задания.

![Загрузка PDF через API и результат конвертации в TXT](./docs/img/07-pdf-to-text.png)

Штатная проверка загружает отдельный тестовый PDF, ждёт появления TXT до 30 секунд и очищает тестовые объекты.

```bash
docker compose run --rm helper check events
```

**Результат.** Правило уведомлений найдено, воркер создал TXT для тестового PDF. Итог сквозной проверки — `PASS=3 FAIL=0 SKIP=0`.

![Сквозная проверка события MinIO и конвертации PDF](./docs/img/07-events-check.png)

## 8. Отказоустойчивость MinIO

### Потеря одного диска

Команда `helper erasure` создаёт объект `docs/erasure-test/originals/test.pdf` и вычисляет MD5, затем останавливает MinIO, очищает `drive3` и запускает MinIO снова. После запуска та же команда читает объект, повторно вычисляет MD5 и запускает `mc admin heal`.

```bash
docker compose run --rm --entrypoint docker helper version
docker compose run --rm \
  -e MC_HOST_local=http://minioadmin:minioadmin@minio:9000 helper erasure
```

**Результат.** После очистки `drive3` и перезапуска MinIO тестовый PDF удалось прочитать. Контрольные суммы MD5 до и после совпали, `helper erasure` вывел `MATCH`.

![Сравнение MD5 до и после потери drive3](./docs/img/08-erasure-coding.png)

### Проверка доступности объекта

`helper check resilience` проверяет, что тестовый объект доступен после потери `drive3`.

```bash
docker compose run --rm helper check resilience
```

**Результат.** Проверка подтвердила доступность тестового PDF после потери диска. Итог — `PASS=2 FAIL=0 SKIP=0`.

![Проверка доступности объекта после потери диска](./docs/img/08-resilience-check.png)

## 9. Аналитика и S3 Select

### Формирование отчёта

`POST /api/v1/analytics/rebuild` формирует CSV в бакете `docvault` по ключу `analytics/{yyyy-mm-dd}/audit_report.csv`, где дата берётся в UTC. В отчёте одна строка на объект и три столбца: `owner`, `type`, `size_bytes`. Ключ для просмотра CSV берётся из ответа API.

```bash
report_response=$(curl -fsS -X POST -H 'X-API-Key: user-12345' \
  http://localhost:8000/api/v1/analytics/rebuild)
printf '%s\n' "$report_response" | jq .
report_key=$(printf '%s\n' "$report_response" | jq -er '.key')
docker compose exec -T worker mc cat "local/docvault/$report_key"
```

**Результат.** API вернул `status: ok` и ключ `analytics/2026-12-04/audit_report.csv`. В сохранённом CSV есть заголовок `owner,type,size_bytes` и десять строк с данными.

![Ответ API и содержимое CSV-отчёта](./docs/img/09-audit-csv.png)

### Запросы к CSV через S3 Select

Для чтения отчёта используется `mc sql`. Параметр `fh=USE` указывает, что первая строка CSV содержит имена столбцов.

```bash
docker compose exec -T worker mc sql --csv-input 'fh=USE' \
  --query 'SELECT * FROM S3Object' "local/docvault/$report_key"
```

**Результат.** S3 Select вернул те же десять строк. Параметр `fh=USE` использовал первую строку CSV как заголовок.

![Чтение CSV через S3 Select](./docs/img/09-select-all.png)

Штатная проверка пересобирает CSV и отправляет два запроса из задания: подсчёт объектов по владельцам и суммарный размер объектов по типам.

```sql
SELECT owner, COUNT(*) AS total_files FROM S3Object GROUP BY owner
SELECT type, SUM(CAST(size_bytes AS INT)) AS total_size FROM S3Object GROUP BY type
```

```bash
docker compose run --rm helper check select
```

**Результат.** API пересобрал CSV с ответом `200`. Оба запроса с `GROUP BY` вернули `ParseSelectFailure: unexpected token "GROUP"`. Итог — `PASS=2 FAIL=2 SKIP=0`.

![Вывод штатной проверки S3 Select](./docs/img/09-select-check.png)

Чтение того же CSV через `SELECT *` прошло успешно. S3 Select поддерживает `SELECT`, `FROM`, `WHERE` и `LIMIT`. Оператор `GROUP BY` не поддерживается, поэтому MinIO отклонил оба запроса штатной проверки на этапе разбора SQL. [Документация S3 Select](https://docs.aws.amazon.com/AmazonS3/latest/userguide/s3-select-sql-reference-select.html)

## 10. Итоговая проверка

`helper check all` запускает все штатные сценарии и выводит общие счётчики `PASS`, `FAIL` и `SKIP`. Проверка версионирования может вывести `SKIP` для маркера удаления: в пункте 3 маркер уже снят, и восстановление подтверждено отдельным прогоном.

```bash
docker compose run --rm helper check all
```

**Результат.** `PASS=31 FAIL=3 SKIP=1`.

- Один `FAIL` в Lifecycle: проверка ищет `Transition`, а boto3 возвращает настроенное правило в списке `Transitions`. Импорт и экспорт правила показаны в пункте 6.
- Два `FAIL` в S3 Select: оба запроса используют неподдерживаемый `GROUP BY`. Чтение CSV через `SELECT *` подтверждено в пункте 9.
- Один `SKIP` при проверке версионирования: маркер удаления снят во время успешного восстановления в пункте 3.

![Итоговая проверка, часть 1](./docs/img/10-check-all-1.png)

![Итоговая проверка, часть 2 и общие счётчики](./docs/img/10-check-all-2.png)
