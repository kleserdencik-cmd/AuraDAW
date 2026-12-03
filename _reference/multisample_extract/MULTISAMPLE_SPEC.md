# Техническая спецификация формата Bitwig / Studio One `.multisample`

Спецификация составлена по исходному коду ридера и райтера **ConvertWithMoss** (`BitwigMultisampleDetector`, `BitwigMultisampleCreator`, `BitwigMultisampleTag`, `AbstractCreator`, `AbstractWavCreator`, `WavFileSampleData`, `WaveFile`, `SafeFileNames`, `DefaultSampleZone`) и документации проекта (`README-FORMATS.md`, `CHANGELOG.md`).

Формат `.multisample` является открытым контейнерным форматом для хроматических и ударных мультисэмплов, используемым встроенными сэмплерами **Bitwig Studio** и **PreSonus Studio One**.

---

## Раздел 1. Структура ZIP-контейнера `.multisample`

Файл `.multisample` представляет собой стандартный ZIP-архив (расширение `.multisample`, проверка в `AbstractDetector` регистронезависимая).

### 1.1. Содержимое архива

```text
MyInstrument.multisample (ZIP)
├── multisample.xml          # Обязательный XML-дескриптор в корне архива (UTF-8)
├── Sample_C3.wav            # Сэмплы в формате WAV (при записи всегда в корне архива)
├── Sample_D#3.wav
└── ...                      # В сторонних/исходных архивах допустимы подкаталоги (напр. samples/C3.wav)
```

1. **Обязательный дескриптор:** запись `multisample.xml` строго в корне архива (`zipFile.getEntry("multisample.xml")`). Если запись отсутствует, чтение прерывается с ошибкой `IDS_NOTIFY_ERR_NO_METADATA_FILE`.
2. **Относительные пути сэмплов:**
   - В сторонних `.multisample`-архивах атрибут `sample/@file` может содержать относительный путь (напр., `sub/kick.wav`).
   - При чтении `BitwigMultisampleDetector` передаёт `new File(filename)` в `WavFileSampleData(zipFile, file)`, где `AbstractFileSampleData.getHarmonizedZipEntry` заменяет `\` на `/`, отбрасывает ведущий `/` (`if (path.startsWith("/")) path = path.substring(1)`) и вызывает `zf.getEntry(path)` (**поиск в `ZipFile.getEntry` чувствителен к регистру!**).
   - При записи `BitwigMultisampleCreator` кладёт **все** сэмплы строго в корень архива (`relativeFolderName = null` в `storeSampleFiles(zos, null, multisampleSource)`).
3. **Формат аудиофайлов внутри архива:**
   - `BitwigMultisampleDetector` для каждого сэмпла создаёт `WavFileSampleData(zipFile, file)` — предполагаются WAV-файлы (PCM 8/16/24/32-bit, IEEE Float 32-bit, `WAVE_FORMAT_EXTENSIBLE` для моно/стерео). Многоканальные файлы (`channels > 2`) отклоняются в `WavFileSampleData.addZoneData`.
   - `BitwigMultisampleCreator` настроен на `WavChunkSettingsUI("Bitwig")` с единственным форматом `SampleFileFormat.WAV` (расширение `.wav`). Если входной сэмпл — не WAV (например, AIFF или `InMemorySampleData`), он прозрачно конвертируется в WAV при записи (`writeSample`).

### 1.2. Правила сжатия и метаданных ZIP-записей (критично при записи)

В `BitwigMultisampleCreator.createPreset` и `AbstractCreator.putUncompressedEntry`:

1. **Метод сжатия: строго `ZipOutputStream.STORED` (без сжатия).**
   - При записи `zos.setMethod(ZipOutputStream.STORED)` выставляется для архива, а для каждой записи (и `multisample.xml`, и `.wav`) заранее вычисляется `CRC32` и явно задаются `entry.setSize(data.length)`, `entry.setCompressedSize(data.length)`, `entry.setCrc(crc.getValue())`, `entry.setMethod(ZipOutputStream.STORED)`.
   - Согласно `CHANGELOG.md` (v5.1), несжатое хранение требуется для быстрого произвольного доступа и совместимости: Bitwig способен читать сжатые записи, но сторонние хосты (включая Studio One) могут падать на сжатых ZIP-записях.
2. **Временные метки и запрет на extra info-поля:**
   - Если `metadata.getCreationDateTime() != null`, вызывается только `entry.setLastModifiedTime(FileTime.fromMillis(dateTime.getTime()))`.
   - Вызов `entry.setCreationTime(...)` и запись дополнительных ZIP extra-полей **намеренно не используются** (согласно `CHANGELOG.md` v8.5.1, добавление extra info-поля приводило к невозможности чтения сэмплов в Bitwig).

---

## Раздел 2. Полная схема `multisample.xml`

В этом разделе явно разграничивается:
- **Схема `BitwigMultisampleTag`** — теги и атрибуты, признаваемые допустимыми при валидации (`checkChildTags` / `checkAttributes`), чтобы не вызывать логов `IDS_NOTIFY_UNSUPPORTED_ELEMENTS` / `IDS_NOTIFY_UNSUPPORTED_ATTRIBUTES`;
- **Фактическое чтение (`Detector`)** — что реально извлекает `BitwigMultisampleDetector`;
- **Фактическая запись (`Creator`)** — что реально формирует `BitwigMultisampleCreator`.

### 2.1. Иерархия XML-документа

```xml
<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<multisample name="Instrument Name">
    <generator>ConvertWithMoss</generator>
    <category>Synth</category>
    <creator>Author</creator>
    <description>Preset description</description>
    <keywords>
        <keyword>analog</keyword>
        <keyword>pad</keyword>
    </keywords>

    <group name="Group 1" color="d92e24"/>
    <!-- Устаревший вариант в старых файлах (только при чтении): <layer name="..."> <sample .../> </layer> -->

    <sample file="ZoneName.wav" group="0" gain="-3.00" sample-start="0.000" sample-stop="44100.000" reverse="false" zone-logic="round-robin">
        <key low="36" low-fade="0" root="48" high="59" high-fade="2" track="1.0000" tune="-0.15"/>
        <velocity low="1" low-fade="0" high="127" high-fade="0"/>
        <loop mode="loop" start="1000.000" stop="40000.000" fade="0.1000"/>
        <!-- Допустим в схеме BitwigMultisampleTag, но не читается и не пишется: <select/> -->
    </sample>
</multisample>
```

### 2.2. Корневой элемент `<multisample>`

| Элемент / Атрибут | Тип / Значения | Схема `BitwigMultisampleTag` | Чтение (`Detector`) | Запись (`Creator`) |
|---|---|---|---|---|
| `<multisample>` | Корневой тег | `MULTISAMPLE = "multisample"` | Обязателен; иначе ошибка `ERR_BAD_METADATA_FILE` `"Unknown Root"`. | Создаётся как root (`setXmlStandalone(true)`). |
| `@name` | `String` | Допустим (`Set.of("name")`) | Обязателен и не может быть пустым (`name.isBlank()` -> `IDS_NOTIFY_ERR_BAD_METADATA_NO_NAME`). | Всегда пишется `multisampleSource.getName()`. |
| Дочерние теги | — | `TOP_LEVEL_TAGS`: `generator`, `category`, `creator`, `description`, `keywords`, `group`, `layer`, `sample` | Любые иные дочерние теги логируются как `IDS_NOTIFY_UNSUPPORTED_ELEMENTS`. | Пишутся в порядке: `generator`, `category`, `creator`, `description`, `keywords`, `group*`, `sample*`. |

### 2.3. Метаданные верхнего уровня

Все теги метаданных имеют пустой набор разрешённых атрибутов (`Collections.emptySet()`).

| Тег | Дочерние / Атрибуты | Чтение (`Detector`) | Запись (`Creator`) |
|---|---|---|---|
| `<generator>` | Текст (`Collections.emptySet()`) | **Игнорируется** (присутствует в `TOP_LEVEL_TAGS`, не вызывает ошибку). | Всегда пишется `"ConvertWithMoss"`. |
| `<category>` | Текст | Читается через `XMLUtils.readTextContent` -> `metadata.setCategory(...)`. Если осталось пустым или `"Unknown"`, дополняется автодетекцией `AbstractDetector.createMultisampleSource`. | Всегда пишется `metadata.getCategory()` (в т.ч. пустой строкой). |
| `<creator>` | Текст | Читается -> `metadata.setCreator(...)`. | Всегда пишется `metadata.getCreator()`. |
| `<description>` | Текст | Читается -> `metadata.setDescription(...)`. | Всегда пишется `metadata.getDescription()`. |
| `<keywords>` | Только `<keyword>` (без атрибутов) | Если элемент есть, собираются все непустые (`!k.isBlank()`) текстовые значения дочерних `<keyword>` -> `metadata.setKeywords(...)`. | Всегда создаётся `<keywords>` и по одному `<keyword>` на каждый элемент `metadata.getKeywords()`. |

### 2.4. Группы `<group>` и устаревший тег `<layer>`

| Тег / Атрибут | Тип / Значения | Схема `BitwigMultisampleTag` | Чтение (`Detector`) | Запись (`Creator`) |
|---|---|---|---|---|
| `<group>` | Элемент верхнего уровня | `GROUP = "group"` | Все `<group>` верхнего уровня нумеруются последовательно `0, 1, 2, ...` (`groupCounter`). Также заранее создаётся дефолтная группа с ключом `-1` (безымянная) для сэмплов без группы. | Создаётся для каждой группы из `multisampleSource.getNonEmptyGroups(true)`, у которой `name != null && !name.isBlank()`. |
| `group/@name` | `String` | Допустим | Если `null` или `isBlank()`, задаётся имя `"Group " + (groupCounter + 1)`. | Пишется `group.getName()`. |
| `group/@color` | Hex RGB `String` | Допустим | **Игнорируется** (в модели `IGroup` нет цвета). | Всегда пишется фиксированное значение `"d92e24"`. |
| `<layer>` | Устаревший тег (legacy) | `LAYER = "layer"`, дочерние `LAYER_TAGS = Set.of("sample")`, атрибут `name` | Читаются все `<layer>` верхнего уровня: создаётся группа со следующим `groupCounter` и парсятся дочерние `<sample>` (см. нюанс с `sample/@group` в разделе 4!). | **Не пишется** (устаревший формат). |

### 2.5. Элемент `<sample>`

Допустимые дочерние теги (`SAMPLE_TAGS`): `key`, `velocity`, `select`, `loop`.

| Атрибут `<sample>` | Тип / Единицы | Схема `BitwigMultisampleTag` | Чтение (`Detector`) | Запись (`Creator`) |
|---|---|---|---|---|
| `file` | Относительный путь в ZIP (`String`) | Допустим | Обязателен (`null`/`isBlank()` -> ошибка `"Missing file attribute"`, сэмпл пропускается). Оборачивается в `WavFileSampleData(zipFile, new File(filename))`. Имя зоны берётся как `FileUtils.getNameWithoutType(file)`. | Всегда пишется `zone.getName() + ".wav"`. |
| `group` | `int` (0-based индекс `<group>`) | `ATTR_GROUP = "group"` | Default `-1`. Если группы с таким индексом нет, создаётся через `computeIfAbsent` с именем `"Group " + (groupIdx + 1)`. | Пишется только при `groupIndex >= 0` (когда у группы непустое имя). |
| `sample-start` | `double` (сэмплы/фреймы) | Допустим | Default `-1`, округляется `(int) Math.round(...)`. Если `< 0`, `WavFileSampleData.addZoneData` ставит `0`. | Всегда пишется `Math.max(0, zone.getStart())`, **3** знака после запятой. |
| `sample-stop` | `double` (сэмплы/фреймы, inclusive) | Допустим | Default `-1`, округляется `(int) Math.round(...)`. Если `<= 0`, `WavFileSampleData.addZoneData` ставит длину WAV-файла в фреймах. | Пишется только если `zone.getStop() >= 0`, **3** знака после запятой. |
| `gain` | `double` (дБ) | Допустим | Default `0`. | Пишется только если `gain != 0`, **2** знака после запятой. |
| `reverse` | `boolean` (`"true"`/`"false"`) | Допустим | Default `false`. | Всегда пишется `zone.isReversed()`. |
| `zone-logic` | `String` | Допустим | `"round-robin"` -> `PlayLogic.ROUND_ROBIN`; любое другое значение или отсутствие -> `PlayLogic.ALWAYS`. | Если `zone.getPlayLogic() != PlayLogic.ALWAYS` (`ROUND_ROBIN` или `RANDOM`), пишется `zone-logic="round-robin"`; для `ALWAYS` не пишется. |
| `tune` | `double` | Допустим в `SAMPLE` | **Не читается** на `<sample>` (читается только с `<key>`). | **Не пишется** на `<sample>` (пишется на `<key>`). |
| `parameter-1`, `parameter-2`, `parameter-3` | `String`/`double` | Допустимы в `SAMPLE` (чтобы не логировать предупреждение) | **Игнорируются** (в модели ConvertWithMoss не маппятся). | **Не пишутся**. |

### 2.6. Дочерний элемент `<key>`

| Атрибут `<key>` | Тип / Единицы | Схема `BitwigMultisampleTag` | Чтение (`Detector`) | Запись (`Creator`) |
|---|---|---|---|---|
| `root` | `int` (MIDI `0..127`) | Допустим | Default `-1` (и при `-1` **не** подменяется значением из WAV `smpl`, т.к. `addRootKey = false`). | Всегда пишется `limitToDefault(zone.getKeyRoot(), keyLow)`. |
| `low` | `int` (MIDI `0..127`) | Допустим | Default `-1` (при пустом/отсутствующем). | Всегда пишется `limitToDefault(zone.getKeyLow(), 0)`. |
| `high` | `int` (MIDI `0..127`) | Допустим | Default `-1`. | Всегда пишется `limitToDefault(zone.getKeyHigh(), 127)`. |
| `low-fade` | `int` (полутоны `0..127`) | Допустим | Default `-1`. | Всегда пишется `limitToDefault(zone.getNoteCrossfadeLow(), 0)`. |
| `high-fade` | `int` (полутоны `0..127`) | Допустим | Default `-1`. | Всегда пишется `limitToDefault(zone.getNoteCrossfadeHigh(), 0)`. |
| `tune` | `double` (полутоны; `0.01` = 1 цент) | Допустим | Default `0`. | Пишется только если `zone.getTuning() != 0`, **2** знака после запятой. |
| `track` | `double` (`0..1`) или legacy `boolean` | Допустим | `"true"` -> `1.0`, `"false"` -> `0`, иначе `getDoubleAttribute("track", 0)` (см. edge case отсутствия атрибута в разделе 4!). | Всегда пишется `zone.getKeyTracking()`, **4** знака после запятой. |

### 2.7. Дочерний элемент `<velocity>`

| Атрибут `<velocity>` | Тип / Единицы | Схема `BitwigMultisampleTag` | Чтение (`Detector`) | Запись (`Creator`) |
|---|---|---|---|---|
| `low` | `int` (`0..127`) | Допустим | Default `-1`. | Всегда пишется `limitToDefault(zone.getVelocityLow(), 1)`. |
| `high` | `int` (`0..127`) | Допустим | Default `-1`. | Всегда пишется `limitToDefault(zone.getVelocityHigh(), 127)`. |
| `low-fade` | `int` (`0..127`) | Допустим | Default `-1`. | Всегда пишется `limitToDefault(zone.getVelocityCrossfadeLow(), 0)`. |
| `high-fade` | `int` (`0..127`) | Допустим | Default `-1`. | Всегда пишется `limitToDefault(zone.getVelocityCrossfadeHigh(), 0)`. |

### 2.8. Дочерний элемент `<loop>`

| Атрибут `<loop>` | Тип / Единицы | Схема `BitwigMultisampleTag` | Чтение (`Detector`) | Запись (`Creator`) |
|---|---|---|---|---|
| `mode` | `"off"`, `"loop"`, `"ping-pong"` | Допустим | Если `mode == null` или `"off"` (без учёта регистра) -> петля не добавляется. `"ping-pong"` -> `LoopType.ALTERNATING`; `"loop"` (и прочие значения / пустая строка) -> `LoopType.FORWARDS`. | Пишется только для первой петли `loops.get(0)` (если `!loops.isEmpty()`). `LoopType.ALTERNATING` -> `"ping-pong"`, иначе (`FORWARDS`, `BACKWARDS`) -> `"loop"`. |
| `start` | `double` (сэмплы/фреймы) | Допустим | Default `-1`, округляется `(int) Math.round(...)`. | Всегда пишется `limitToDefault(sampleLoop.getStart(), 0)`, **3** знака после запятой. |
| `stop` | `double` (сэмплы/фреймы) | Допустим | Default `-1`, округляется `(int) Math.round(...)`. | Всегда пишется `limitToDefault(sampleLoop.getEnd(), stop)`, **3** знака после запятой (где `stop = zone.getStop()`). |
| `fade` | `double` (доля `0..1`, где `1.0` = 100%) | Допустим | Default `0` -> `loop.setCrossfade(...)` (клампится в `[0..1]`). | Пишется только если `crossfade > 0`, **4** знака после запятой. |

### 2.9. Элемент `<select>` и неподдерживаемые разделы синтеза

- **`<select>`**: объявлен в `BitwigMultisampleTag.SELECT` и включён в `SAMPLE_TAGS` (допустимые атрибуты: `Collections.emptySet()`). **Не читается** детектором и **не пишется** райтером (служит лишь для подавления ложного предупреждения о неизвестном дочернем теге внутри `<sample>`).
- **Огибающие, фильтры, LFO, панорамирование, питч-бенд, моно/легато/портаменто**: в схеме `BitwigMultisampleTag`, `BitwigMultisampleDetector` и `BitwigMultisampleCreator` полностью отсутствуют — движок сэмплера Bitwig / Studio One в формате `.multisample` эти параметры не сериализует (или ConvertWithMoss их не маппит).

---

## Раздел 3. Правила генерации валидного `.multisample` при сохранении

Последовательность действий `BitwigMultisampleCreator.createPreset` и базовых классов `AbstractWavCreator` / `AbstractCreator`:

1. **Имя выходного файла:**
   - Вызывается `SafeFileNames.create(multisampleSource.getName())`: заменяет небезопасные символы (`\`, `/`, `:`, `*`, `?`, `"`, `<`, `>`, `|`, `'`, `&` через `FileUtils.createSafeFilename`, плюс `` ` ``, `$`, `;`, `%` через `SafeFileNames`) на `_`.
   - Вызывается `createUniqueFilename(destinationFolder, safeName, "multisample")`: убирает возможный дубль хвоста `.multisample` / `_multisample` и при наличии файла на диске добавляет суффикс `" (2)"`, `" (3)"` и т.д.
2. **Формирование `multisample.xml`:**
   - Кодировка UTF-8, `standalone="yes"`.
   - Все числа с плавающей точкой форматируются в `Locale.US` (разделитель `.`) с фиксированной точностью (`2`, `3` или `4` знака после запятой в `XMLUtils.setDoubleAttribute`).
   - Из `multisampleSource.getNonEmptyGroups(true)` отбираются непустые группы (исключаются пустые и группы, содержащие только `TriggerType.RELEASE`).
   - Внутри `<multisample>` сначала идут метаданные (`generator`, `category`, `creator`, `description`, `keywords`), затем все `<group>` для групп с непустым именем, затем все `<sample>` (пропуская зоны с `TriggerType.RELEASE`).
3. **Упаковка ZIP-архива:**
   - Открывается `ZipOutputStream`, сразу выставляется `zos.setMethod(ZipOutputStream.STORED)`.
   - Первым файлом сохраняется `"multisample.xml"` (UTF-8 байты, предвычисленный `CRC32`, `STORED`, `lastModifiedTime = creationDateTime`, без extra-полей).
   - Затем вызывается `storeSampleFiles(zos, null, multisampleSource)`:
     - Имя ZIP-записи формируется через `AbstractWavCreator.createFileName`: `zone.getName() + ".wav"` (в корне ZIP, без префиксной папки).
     - Множество `alreadyStored` предотвращает дублирование одноимённых WAV-записей в архиве (общие сэмплы записываются один раз).
     - Если настройки `WavChunkSettingsUI("Bitwig")` не требуют перезаписи чанков (по умолчанию все 4 флага `false`), и исходный сэмпл — корректный WAV (`WavFileSampleData` с `hasWavSourceFile == true` и `!doesRequireRewrite()`), байты WAV переносятся **без перекодирования** (`Files.copy` / `in.transferTo`). Иначе (AIFF, `InMemorySampleData`, обрезанный/пересобранный WAV или включённые флаги обновления чанков) аудио преобразуется в RIFF WAVE через `WaveFile.write` / `AudioFileUtils.convertToWav` и `AbstractWavCreator.additionalProcessing` (опциональное обновление `bext`, `inst`, `smpl` и удаление `JUNK`/`junk`/`FLLR`/`MD5 `).

---

## Раздел 4. Матрица ограничений и edge cases

### 4.1. Матрица соответствия параметров (ConvertWithMoss ↔ `.multisample`)

| Параметр модели ConvertWithMoss | Статус | Поведение при чтении (`Detector`) | Поведение при записи (`Creator`) |
|---|---|---|---|
| Название пресета (`IMultisampleSource.name`) | **Точно** | Читается из `multisample/@name` (обязателен). | Пишется в `multisample/@name` и используется для имени `.multisample`-файла через `SafeFileNames.create`. |
| Метаданные (`category`, `creator`, `description`, `keywords`) | **Точно** | Читаются из одноимённых тегов (`keywords/keyword`). | Пишутся всегда; `generator` жёстко ставится `"ConvertWithMoss"`. |
| Дата создания (`creationDateTime`) | **Приблизительно** | Читается `AbstractDetector` из атрибутов `.multisample`-файла на ФС (или `bext` WAV первого сэмпла, если нет). | В `multisample.xml` не хранится; записывается в `lastModifiedTime` ZIP-записей (и опционально в `bext`, если включено в `WavChunkSettingsUI`). |
| Группы (`IGroup.name`) | **Точно** (с оговоркой) | Читаются `<group name="...">` (0-based) и устаревшие `<layer name="...">`; `-1` для негруппированных сэмплов. | Пишутся `<group name="..." color="d92e24"/>` для непустых групп с непустым именем; остальные получают неявный индекс `-1`. |
| Цвет группы (`group/@color`) | **Отбрасывается / Фиксированный** | Игнорируется (в `IGroup` нет цвета). | Всегда пишется `"d92e24"`. |
| Смещения уровня группы (`group.gain`, `group.panning`, `group.tuning`) | **Не поддерживается** | Не читаются. | Не пишутся (ожидается, что детекторы исходных форматов уже «сплющили» смещения групп в зоны). |
| Диапазон клавиш и root (`keyRoot`, `keyLow`, `keyHigh`) | **Точно** | Читаются `root`, `low`, `high` на `<key>`. WAV `smpl` не перезаписывает/не подставляет `root`. | Пишутся `low` (def `0`), `root` (def `keyLow`), `high` (def `127`). |
| Кроссфейды по нотам (`noteCrossfadeLow`, `noteCrossfadeHigh`) | **Точно** | Читаются `key/@low-fade`, `key/@high-fade`. | Пишутся всегда (def `0`). |
| Диапазон velocity и кроссфейды (`velocityLow/High`, `velocityCrossfadeLow/High`) | **Точно** | Читаются `low`, `high`, `low-fade`, `high-fade` на `<velocity>`. | Пишутся всегда (`low` def `1`, `high` def `127`, fades def `0`). |
| Диапазон воспроизведения (`start`, `stop`) | **Точно** | Читаются `sample-start`, `sample-stop` (округление к `int`); если не заданы — `0..length` из WAV. | `sample-start` пишется всегда (`>= 0`, 3 знака); `sample-stop` пишется при `stop >= 0` (3 знака). |
| Громкость зоны (`gain`, дБ) | **Точно** | Читается `sample/@gain` (def `0`). | Пишется при `gain != 0` (2 знака). |
| Тюнинг зоны (`tuning`, полутоны) | **Точно** | Читается `key/@tune` (def `0`). `sample/@tune` игнорируется. | Пишется `key/@tune` при `tune != 0` (2 знака). |
| Key tracking питча (`keyTracking`) | **Точно** (с edge case) | Читается `key/@track` (`"true"`->`1.0`, `"false"`->`0`, иначе `double`). | Пишется `key/@track` всегда (4 знака). |
| Реверс (`isReversed`) | **Точно** | Читается `sample/@reverse` (def `false`). | Пишется `sample/@reverse` всегда. |
| Логика воспроизведения (`PlayLogic`) | **Приблизительно** | `"round-robin"` -> `ROUND_ROBIN`; иначе -> `ALWAYS`. | `ALWAYS` (атрибут опущен); `ROUND_ROBIN` и `RANDOM` оба сворачиваются в `zone-logic="round-robin"`. Порядок `sequencePosition` не сохраняется. |
| Петля (`ISampleLoop`: 1-я петля) | **Приблизительно** | Читается `<loop>`: `mode` (`"ping-pong"` -> `ALTERNATING`, `"off"` -> игнор, иное -> `FORWARDS`), `start`, `stop`, `fade` (`0..1`). | Пишется только `loops.get(0)`: `ALTERNATING` -> `"ping-pong"`, `FORWARDS` и `BACKWARDS` -> `"loop"`; `start`, `stop`, `fade` (если `> 0`). 2-я и последующие петли отбрасываются; `loop.tuning` и `loopUntilRelease` не поддерживаются. |
| Панорамирование (`panning`) | **Не поддерживается** | Не читается (остаётся `0`). | Не пишется и `combineSplitStereo` не вызывается. |
| Триггеры (`TriggerType`) | **Частично / Отбрасывается** | Все зоны получают дефолтный `ATTACK`. | Зоны с `TriggerType.RELEASE` исключаются из XML (`createMetadata`); `FIRST`/`LEGATO` пишутся как обычные сэмплы без признака триггера. |
| One-shot, Exclusive Group (choke) | **Не поддерживается** | Не читаются. | Не пишутся. |
| Фильтры (`IFilter`), Огибающие (`IEnvelope`: amp/filter/pitch), LFO (`ILfo`), Pitch Bend, Polyphony/Legato/Portamento, `amplitudeKeyTracking`, `amplitudeVelocityModulator` | **Не поддерживается** | Не читаются. (При чтении через `AbstractDetector` поля остаются в дефолтных значениях модели.) | Не пишутся в XML. |
| `<select>` и `sample/@parameter-1..3` | **Не поддерживается** | Допускаются валидатором `BitwigMultisampleTag`, но не читаются в модель. | Не пишутся. |

---

### 4.2. Реальные edge cases и особенности кода (наблюдаемые в исходниках)

1. **Рассинхрон индекса `group` в `BitwigMultisampleCreator` при наличии безымянной группы перед именованной:**
   В `BitwigMultisampleCreator.createMetadata` первый цикл создаёт `<group>` только когда `name != null && !name.isBlank()`, но во втором цикле `index++` увеличивается для **каждой** группы списка `groups = multisampleSource.getNonEmptyGroups(true)`. Если в источнике группа №0 имеет пустое/null имя, а группа №1 имеет имя `"Layer 2"`, в XML будет создан только один элемент `<group name="Layer 2" .../>` (XML-индекс `0`), но сэмплам второй группы пропишется `group="1"`. При реализации собственного райтера счётчик XML-групп должен увеличиваться только при фактическом добавлении тега `<group>`.
2. **Потенциально «осиротевшие» WAV-файлы для `TriggerType.RELEASE` при записи:**
   `createMetadata` пропускает зоны с `zone.getTrigger() == TriggerType.RELEASE` при генерации `<sample>`, однако `createPreset` вызывает `this.storeSampleFiles(zos, null, multisampleSource)`, который обходит `multisampleSource.getGroups()` без фильтрации `TriggerType.RELEASE`. В результате их WAV-файлы могут попасть в ZIP-архив, даже если на них не ссылается ни один `<sample>` в `multisample.xml`.
3. **Отсутствие `SafeFileNames` и коллизии имён сэмплов внутри ZIP при записи:**
   `BitwigMultisampleCreator.createSample` пишет `file = zone.getName() + ".wav"`, а `AbstractWavCreator.createFileName` использует `zone.getName() + ".wav"` **без** санитизации `SafeFileNames.create(...)` и без дедупликации коллизий (в отличие от имени самого `.multisample`-файла). Если в исходнике у двух разных зон с разными сэмплами одинаковое `zone.getName()` (например, в разных группах), множество `alreadyStored` в `AbstractCreator.storeSamplefile` запишет в ZIP только первый WAV, а второй `<sample>` будет ссылаться на чужой файл. Кроме того, если `zone.getName()` содержит спецсимволы или слеши, в ZIP попадёт путь с поддиректориями/небезопасными символами.
4. **Поведение `key/@track` при отсутствии атрибута в XML:**
   В `BitwigMultisampleDetector.setKeyTracking` проверяется `if (attribute == null) return;` после `keyElement.getAttribute("track")`. В стандартном DOM API `Element.getAttribute` при отсутствии атрибута возвращает `""` (пустую строку), а не `null`. Поэтому ветка `return` не срабатывает, вызывается `XMLUtils.getDoubleAttribute(keyElement, "track", 0)` и `zone.setKeyTracking(0)` вместо дефолтного `1.0` из `DefaultSampleZone`. При реализации собственного парсера разумнее проверять `attribute.isBlank()` и оставлять `1.0` (полный pitch tracking), если атрибут не задан.
5. **Устаревший тег `<layer>` привязывает сэмплы через `sample/@group`, а не по родителю:**
   В `BitwigMultisampleDetector.parseDescription` для каждого `<layer>` создаётся группа под очередным `groupCounter`, затем вызывается `parseSample(sourceFile, indexedGroups, sampleElement)`. Однако `parseSample` читает `groupIndex = XMLUtils.getIntegerAttribute(sampleElement, "group", -1)` — если у `<sample>` внутри `<layer>` не указан атрибут `group`, он попадёт в негруппированную группу `-1`, а группа от `<layer>` останется пустой.
6. **Неочевидная обработка `loop/@mode` при пустом атрибуте и `sample/@tune`:**
   - В `BitwigMultisampleDetector.parseSample` (строки 306–319): если `<loop>` присутствует, но атрибут `mode` отсутствует (`getAttribute("mode")` возвращает `""`), проверка `attribute != null && !"off".equalsIgnoreCase(attribute)` проходит, и `switch (attribute)` через `default` создаёт `LoopType.FORWARDS`! При `"off"` (в любом регистре) петля корректно отбрасывается.
   - В `BitwigMultisampleTag` атрибут `tune` разрешён и на `<sample>`, и на `<key>`, но читается и пишется он **только** на `<key>`.
7. **Чтение WAV-чанков при загрузке `.multisample`:**
   В `BitwigMultisampleDetector` вызывается `sampleData.addZoneData(zone, false, false)` — флаги `addRootKey` и `addLoops` намеренно выставлены в `false`, поэтому `smpl`-чанк WAV-файла **не** подменяет root note, tuning или loops из XML (если `sample-start`/`sample-stop` не были заданы, заполняются только `0..numberOfFrames` и проверяется `channels <= 2`).
8. **Нестандартные и повреждённые WAV внутри `.multisample`:**
   `WavFileSampleData` + `WaveFile` + `RIFFParser` обрабатывают три реальных краевых случая:
   - WAV с аудиоданными, записанными *после* нулевого `data`-чанка (`dataChunk.getDataSize() == 0 && inputStream.available() > 0`);
   - усечённые по EOF WAV-файлы (`isTruncated()` -> обрезка до целых фреймов и линейный fade-out последних `0.01` с в `repairTruncatedData()`);
   - WAV от некоторых сэмплеров без pad-байта после чанка нечётной длины (`RIFFParser.resyncMissingPadByte`) и `WAVE_FORMAT_IEEE_FLOAT` (32-bit float) / `WAVE_FORMAT_EXTENSIBLE` (1–2 канала).
9. **Позиции и форматы чисел при отсутствии XML-атрибутов в ридере:**
   - При чтении `BitwigMultisampleDetector` использует `Math.round(XMLUtils.getDoubleAttribute(...))` для `sample-start`, `sample-stop`, `loop/@start`, `loop/@stop` (допускает дробные значения сэмплов в XML сторонних генераторов, приводя их к целым фреймам).
   - Если `multisample.xml` содержит невалидный XML (`SAXException`) или не имеет `name` на `<multisample>`, детектор логирует ошибку и возвращает пустой список пресетов; если отсутствует `sample/@file` или файл WAV не открывается в конструкторе `WavFileSampleData`, пропускается только проблемная зона.
10. **Удаление ZIP extra info-полей и `STORED`-архивирование:**
    Обязательны `ZipOutputStream.STORED` и отсутствие extra-полей (в т.ч. `creationTime`) у записей, иначе Bitwig Studio или Studio One могут не распознать сэмплы внутри `.multisample`.
