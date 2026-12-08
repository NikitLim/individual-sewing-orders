# КТ4 — подключение Java-прототипа к H2

Программа читает карточку заказа, мерки, материалы и работы, проверяет комплектность и наличие материалов, считает стоимость и сохраняет производственное задание. Номер задания присваивает СУБД. Повторный запуск показывает сохранённое задание с тем же номером и датой выдачи. Проверки и стоимость отражают состояние заказа на момент запуска. Проверка склада информационная, без резервирования или списания.

## Зависимости и запуск

Нужны JDK 21 или новее, драйвер H2 2.3.232 и Python 3.10+ для сценариев. Сборка выполняется штатным javac с целевой версией Java 21. Команды ниже выполняются из корня проекта в PowerShell.

```powershell
New-Item -ItemType Directory -Force out | Out-Null
curl.exe --fail --location https://repo.maven.apache.org/maven2/com/h2database/h2/2.3.232/h2-2.3.232.jar --output out/h2-2.3.232.jar
$h2 = 'out/h2-2.3.232.jar'
$url = 'jdbc:h2:file:./out/sewing'
java -cp $h2 org.h2.tools.RunScript -url $url -user sa -script db/schema.sql
java -cp $h2 org.h2.tools.RunScript -url $url -user sa -script db/seed.sql
javac --release 21 -encoding UTF-8 -d out (Get-ChildItem src/java/*.java).FullName
$env:SEWING_DB_URL = "$url;IFEXISTS=TRUE"
$env:SEWING_DB_USER = 'sa'
$env:SEWING_DB_PASSWORD = ''
java -cp "out;$h2" Main --db 1001
java -cp "out;$h2" Main --db 1001
java -cp "out;$h2" Main --db 1002
java -cp "out;$h2" Main --db 1003
java -cp $h2 org.h2.tools.RunScript -url $env:SEWING_DB_URL -user sa -script db/queries.sql -showResults
```

Команды создания схемы и загрузки запускайте один раз на пустой БД. Для чистого повтора выберите новое имя файла в `$url`. Пользователь `sa` с пустым паролем предназначен для локального примера. Для отдельной установки передайте адрес, пользователя и пароль через `SEWING_DB_URL`, `SEWING_DB_USER` и `SEWING_DB_PASSWORD`. На Linux/macOS разделитель classpath — `:`, список исходников — `src/java/*.java`, а переменные подключения задаются через `export`.

На чистой базе заказ 1001 проходит обе проверки. Материалы стоят 8 850,00 руб., работы — 7 900,00 руб., итог — 16 750,00 руб. Первые два запуска показывают задание № 1. Заказ 1002 отклоняется из-за неполных данных, 1003 — из-за потребности в 13 м ткани при остатке 12 м. В последней выборке у них пустой номер задания. Коды завершения — 0 для сохранённого задания, 1 для отказа или отсутствующего заказа, 2 для ошибки ввода или базы.

## Проверки и модель

```powershell
python tests/test_jdbc.py
```

При другом пути к драйверу укажите `H2_JAR`. Тесты компилируют исходники и для каждого сценария создают отдельную файловую БД по SQL из репозитория, запускают Java-процесс и проверяют БД отдельным соединением. Протокол — [tests/test_cases.md](../../tests/test_cases.md).

Парные файлы физической модели — [PlantUML](../../models/er_physical.puml) и [PNG](../../models/er_physical.png). Для повторной генерации выполните `java -jar plantuml.jar -charset UTF-8 models/er_physical.puml` из корня, указав путь к своему JAR PlantUML. Для раскладки диаграммы может потребоваться Graphviz.

## Запуск КТ3 с файловыми данными

После той же сборки из корня выполните `java -cp out Main src/java/demo 1001`. В исходном TSV установлен срок 30.11.2026. После этой даты ожидается отказ по сроку. JDBC и файловый режим используют общие проверки и расчёт.
