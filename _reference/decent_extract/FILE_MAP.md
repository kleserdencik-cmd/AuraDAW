# Карта файлов `decent_extract/` (Чтение формата Decent Sampler)

Данный каталог содержит минимальный транзитивный срез исходного кода из `ConvertWithMoss`, необходимый исключительно для **чтения и парсинга** пресетов Decent Sampler (`.dspreset`, `.dslibrary`, `.dsbundle`), построенный от трёх корневых классов:
- `format/decentsampler/DecentSamplerDetector.java`
- `format/decentsampler/DecentSamplerTag.java`
- `format/decentsampler/DecentSamplerUiState.java`

Всего скопировано **93** `.java` файла с сохранением исходной структуры каталогов `src/main/java/de/mossgrabers/convertwithmoss/...`.

---

## 1. Полный список скопированных файлов (соответствие 1:1)

### 1.1. Формат Decent Sampler (`format/decentsampler`) — 3 файла
| # | Относительный путь | Роль |
|---|---|---|
| 1 | `src/main/java/de/mossgrabers/convertwithmoss/format/decentsampler/DecentSamplerDetector.java` | Основной детектор `.dspreset`, `.dslibrary` (ZIP) и `.dsbundle`; предобработка XML (`fixInvalidXML`, `removeDuplicateAttributes`), парсинг `<DecentSampler>`, тегов, эксклюзивных групп, эффектов, модуляторов, MIDI CC1 (Mod Wheel) и зон сэмплов. |
| 2 | `src/main/java/de/mossgrabers/convertwithmoss/format/decentsampler/DecentSamplerTag.java` | Константы XML-тегов, атрибутов и допустимых значений формата Decent Sampler; карта поддерживаемых атрибутов (`ATTRIBUTES`, `TOP_LEVEL_TAGS`, `GROUP_TAGS`, `SAMPLE_TAGS`, `withOutputs`). |
| 3 | `src/main/java/de/mossgrabers/convertwithmoss/format/decentsampler/DecentSamplerUiState.java` | Применение состояния UI-контролов (`control`, `labeled-knob`, `menu`, `button`) из `<ui>` через `<binding>` и `translation` к XML-атрибутам пресета до основного парсинга; утилита `isFalse(...)`. |

### 1.2. Общие вспомогательные классы форматов (`format`, `format/wav`) — 2 файла
| # | Относительный путь | Роль |
|---|---|---|
| 4 | `src/main/java/de/mossgrabers/convertwithmoss/format/TagDetector.java` | Определение категории (`CATEGORY_*`), ключевых слов (`KEYWORDS`) и словаря camelCase по именам пресетов, групп, сэмплов и папок. |
| 5 | `src/main/java/de/mossgrabers/convertwithmoss/format/wav/WavFileSampleData.java` | Представление данных WAV-сэмпла (с ФС, из `InputStream`, из байтового массива или из ZIP-архива `.dslibrary`), чтение `fmt`/`data`/`smpl`/`bext` чанков, корневой ноты и петель. |

### 1.3. Ядро задач, детекторов и утилит (`core`, `core/detector`, `core/algorithm`, `core/settings`, `core/utils`) — 16 файлов
| # | Относительный путь | Роль |
|---|---|---|
| 6 | `src/main/java/de/mossgrabers/convertwithmoss/core/AbstractCoreTask.java` | Базовый класс для задач детектирования/создания (`name`, `prefix`, `notifier`, `settingsConfiguration`, `fileEndings`). |
| 7 | `src/main/java/de/mossgrabers/convertwithmoss/core/ICoreTask.java` | Базовый интерфейс задачи (`getName`, `getPrefix`, `getSettings`, `cancel`, `shutdown`, `getFileEndings`). |
| 8 | `src/main/java/de/mossgrabers/convertwithmoss/core/IInstrumentSource.java` | Интерфейс инструментального источника (используется базовым `AbstractDetector` в сигнатурах performance-методов). |
| 9 | `src/main/java/de/mossgrabers/convertwithmoss/core/IMultisampleSource.java` | Основной интерфейс распознанного мультисэмпла (`getGroups`, `setGlobalFilter`, `setPolyphony`, `getMetadata` и т.д.). |
| 10 | `src/main/java/de/mossgrabers/convertwithmoss/core/INotifier.java` | Интерфейс логирования ошибок, предупреждений и уведомления о завершении детектирования. |
| 11 | `src/main/java/de/mossgrabers/convertwithmoss/core/IPerformanceSource.java` | Интерфейс performance-источника (импортируется `AbstractDetector` и `IDetector`). |
| 12 | `src/main/java/de/mossgrabers/convertwithmoss/core/ISource.java` | Базовый интерфейс источника (`getName`, `setName`, `getMetadata`). |
| 13 | `src/main/java/de/mossgrabers/convertwithmoss/core/MachineProgressReporter.java` | Отчёт о прогрессе в stdout/stderr по протоколу `CWM_PROGRESS` (вызывается из `AbstractDetector`). |
| 14 | `src/main/java/de/mossgrabers/convertwithmoss/core/SafeFileNames.java` | Нормализация имён файлов/путей (используется в `DefaultMultisampleSource.extendSubPath`). |
| 15 | `src/main/java/de/mossgrabers/convertwithmoss/core/algorithm/MathUtils.java` | Математические преобразования, включая `valueToDb(...)` для перевода линейной громкости/уровня выходов Decent Sampler в dB. |
| 16 | `src/main/java/de/mossgrabers/convertwithmoss/core/detector/AbstractDetector.java` | Базовый класс всех детекторов: обход каталогов, XML/атрибутные проверки, создание `IMultisampleSource` и `ISampleData` (ФС и ZIP), чтение отсутствующих значений из сэмплов. |
| 17 | `src/main/java/de/mossgrabers/convertwithmoss/core/detector/DefaultMultisampleSource.java` | Реализация `IMultisampleSource` (хранение групп, глобального фильтра, полифонии, вычисление диапазона клавиш). |
| 18 | `src/main/java/de/mossgrabers/convertwithmoss/core/detector/DefaultSource.java` | Базовая реализация `ISource` с именем и объектом `DefaultMetadata`. |
| 19 | `src/main/java/de/mossgrabers/convertwithmoss/core/detector/IDetector.java` | Интерфейс детектора (`detect`, `readSource`, `supportsPerformances`), наследует `ICoreTask` и `Runnable`. |
| 20 | `src/main/java/de/mossgrabers/convertwithmoss/core/settings/IMetadataConfig.java` | Интерфейс конфигурации автоопределения метаданных (`isPreferFolderName`, `isCategoryFromNamePrefix`, `getCreatorName`, `getCreatorTags`). |
| 21 | `src/main/java/de/mossgrabers/convertwithmoss/core/utils/NoteParser.java` | Парсинг нот из строк (`C#5`, `60`, `060`, немецкая нотация `H`, система C3 = MIDI 60) для `rootNote`, `loNote`, `hiNote`. |

### 1.4. Модель данных (`core/model`, `core/model/enumeration`, `core/model/implementation`) — 32 файла
| # | Относительный путь | Роль |
|---|---|---|
| 22 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/IAudioMetadata.java` | Интерфейс метаданных аудиопотока (каналы, частота дискретизации, разрядность, число сэмплов). |
| 23 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/IEnvelope.java` | Интерфейс огибающей (время, уровни, кривые `attackSlope`/`decaySlope`/`releaseSlope`, `MAX_ENVELOPE_DEPTH = 12000`). |
| 24 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/IEnvelopeModulator.java` | Интерфейс модулятора с источником-огибающей и глубиной модуляции. |
| 25 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/IFileBasedSampleData.java` | Интерфейс файловых сэмплов (`getFilename`, `updateMetadata`). |
| 26 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/IFilter.java` | Интерфейс фильтра (тип, полюса, частота среза, резонанс, модуляторы cutoff/LFO/envelope). |
| 27 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/IGroup.java` | Интерфейс группы зон сэмплов (имя, список `ISampleZone`, gain, panning, tuning). |
| 28 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/ILfo.java` | Интерфейс LFO (форма волны, частота в Гц, задержка). |
| 29 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/ILfoModulator.java` | Интерфейс LFO-модулятора (включая `MAX_VOLUME_DEPTH = 96` и `getDepthModWheelModulator`). |
| 30 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/IMetadata.java` | Интерфейс описательных метаданных пресета (описание, автор, дата, категория, теги). |
| 31 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/IModulator.java` | Базовый интерфейс модулятора (`depth`, `curve`). |
| 32 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/ISampleData.java` | Базовый интерфейс доступа к аудиоданным сэмпла и чтения метаданных/зон. |
| 33 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/ISampleLoop.java` | Интерфейс петли сэмпла (`type`, `start`, `end`, `crossfadeInSamples`). |
| 34 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/ISampleZone.java` | Интерфейс зоны сэмпла (диапазон нот/velocity, старт/стоп, петли, триггер, one-shot, choke group, round-robin, огибающие, LFO, фильтр). |
| 35 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/enumeration/FilterType.java` | Перечисление типов фильтра (`LOW_PASS`, `HIGH_PASS`, `BAND_PASS`, `BAND_REJECTION`). |
| 36 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/enumeration/LfoWaveform.java` | Перечисление форм волны LFO (`SINE`, `TRIANGLE`, `SQUARE`, `SAWTOOTH_UP`, `SAWTOOTH_DOWN`, `RANDOM`). |
| 37 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/enumeration/LoopType.java` | Перечисление режимов петли (`FORWARDS`, `BACKWARDS`, `ALTERNATING`). |
| 38 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/enumeration/PlayLogic.java` | Перечисление логики воспроизведения (`ALWAYS`, `ROUND_ROBIN`, `RANDOM`). |
| 39 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/enumeration/TriggerType.java` | Перечисление типов триггера (`ATTACK`, `RELEASE`, `FIRST`, `LEGATO`). |
| 40 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/implementation/AbstractFileSampleData.java` | Базовая реализация файловых и ZIP-вложенных сэмплов (`getHarmonizedZipEntry` для `.dslibrary`). |
| 41 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/implementation/AbstractSampleData.java` | Абстрактный базовый класс `ISampleData` с ленивым кэшированием `audioMetadata`. |
| 42 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/implementation/DefaultAudioMetadata.java` | Реализация `IAudioMetadata`. |
| 43 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/implementation/DefaultEnvelope.java` | Реализация `IEnvelope` и таблица дефолтных огибающих по категориям (`TagDetector`). |
| 44 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/implementation/DefaultEnvelopeModulator.java` | Реализация `IEnvelopeModulator`. |
| 45 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/implementation/DefaultFilter.java` | Реализация `IFilter`. |
| 46 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/implementation/DefaultGroup.java` | Реализация `IGroup`. |
| 47 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/implementation/DefaultLfo.java` | Реализация `ILfo`. |
| 48 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/implementation/DefaultLfoModulator.java` | Реализация `ILfoModulator`. |
| 49 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/implementation/DefaultMetadata.java` | Реализация `IMetadata` с вызовом `TagDetector`. |
| 50 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/implementation/DefaultModulator.java` | Реализация `IModulator`. |
| 51 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/implementation/DefaultSampleLoop.java` | Реализация `ISampleLoop`. |
| 52 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/implementation/DefaultSampleZone.java` | Реализация `ISampleZone`. |
| 53 | `src/main/java/de/mossgrabers/convertwithmoss/core/model/implementation/InMemorySampleData.java` | Реализация `ISampleData` в памяти (используется `WavFileSampleData.combine(...)`). |

### 1.5. Исключения (`exception`) — 6 файлов
| # | Относительный путь | Роль |
|---|---|---|
| 54 | `src/main/java/de/mossgrabers/convertwithmoss/exception/CombinationNotPossibleException.java` | Ошибка объединения моно-WAV файлов (`WavFileSampleData`, `WaveFile`). |
| 55 | `src/main/java/de/mossgrabers/convertwithmoss/exception/CompressionNotSupportedException.java` | Ошибка неподдерживаемого сжатия WAV (`DataChunk`, `WavFileSampleData`). |
| 56 | `src/main/java/de/mossgrabers/convertwithmoss/exception/FormatException.java` | Ошибка формата заголовков/тегов (`StreamUtils.checkTag`). |
| 57 | `src/main/java/de/mossgrabers/convertwithmoss/exception/MethodNotImplemented.java` | Исключение для нереализованного `readPerformanceFile` (`AbstractDetector`). |
| 58 | `src/main/java/de/mossgrabers/convertwithmoss/exception/NoDataInChunkException.java` | Отсутствие данных в RIFF/IFF-чанке (`RawRIFFChunk`, `IffChunk`). |
| 59 | `src/main/java/de/mossgrabers/convertwithmoss/exception/ParseException.java` | Ошибка разбора RIFF/WAV/AIFF-структур. |

### 1.6. Работа с потоками, аудиофайлами и контейнерами WAV / RIFF / AIFF / IFF (`file/**`) — 34 файла
| # | Относительный путь | Роль |
|---|---|---|
| 60 | `src/main/java/de/mossgrabers/convertwithmoss/file/AudioFileUtils.java` | Утилиты метаданных/проверки WAV (`checkSampleFile`, `getMetadata`, `createPathParts`, `getFolderNames`, `decompressOggInWav`). |
| 61 | `src/main/java/de/mossgrabers/convertwithmoss/file/StreamUtils.java` | Чтение/запись примитивов из потоков и UTF-8 текста; в `DecentSamplerDetector` используется `StreamUtils.readUtf8(input)` для чтения XML `.dspreset` (как с диска, так и из ZIP-записи `.dslibrary`, с удалением UTF-8 BOM), а также используется в парсерах WAV/RIFF/AIFF/IFF. |
| 62 | `src/main/java/de/mossgrabers/convertwithmoss/file/aiff/AiffChunk.java` | Базовый класс AIFF-чанка (`IAiffChunk`). |
| 63 | `src/main/java/de/mossgrabers/convertwithmoss/file/aiff/AiffCommonChunk.java` | Чанк `COMM` (каналы, частота, битность, число фреймов, проверка PCM). |
| 64 | `src/main/java/de/mossgrabers/convertwithmoss/file/aiff/AiffFile.java` | Парсер контейнера AIFF/AIFC (`read`, `getCommonChunk`, `getInstrumentChunk`, `getMarkerChunk`, `getMetadata`). |
| 65 | `src/main/java/de/mossgrabers/convertwithmoss/file/aiff/AiffFileSampleData.java` | Представление AIFF/AIF-сэмпла (с ФС или из ZIP `.dslibrary`), чтение root note и петель. |
| 66 | `src/main/java/de/mossgrabers/convertwithmoss/file/aiff/AiffInstrumentChunk.java` | Чанк `INST` (baseNote, detune, sustainLoop). |
| 67 | `src/main/java/de/mossgrabers/convertwithmoss/file/aiff/AiffLoop.java` | Структура петли в AIFF `INST` чанке. |
| 68 | `src/main/java/de/mossgrabers/convertwithmoss/file/aiff/AiffMarker.java` | Структура маркера AIFF (`MARK`). |
| 69 | `src/main/java/de/mossgrabers/convertwithmoss/file/aiff/AiffMarkerChunk.java` | Чанк `MARK` (таблица позиций маркеров для петель). |
| 70 | `src/main/java/de/mossgrabers/convertwithmoss/file/aiff/AiffSoundDataChunk.java` | Чанк `SSND` (звуковые данные AIFF). |
| 71 | `src/main/java/de/mossgrabers/convertwithmoss/file/aiff/IAiffChunk.java` | Интерфейс AIFF-чанка. |
| 72 | `src/main/java/de/mossgrabers/convertwithmoss/file/iff/IffChunk.java` | Базовый IFF-чанк (EA IFF 85). |
| 73 | `src/main/java/de/mossgrabers/convertwithmoss/file/iff/IffFile.java` | Чтение IFF-чанков из потока (используется `AiffFile`). |
| 74 | `src/main/java/de/mossgrabers/convertwithmoss/file/riff/AbstractListChunk.java` | Базовый класс для RIFF LIST-чанка с подчанками. |
| 75 | `src/main/java/de/mossgrabers/convertwithmoss/file/riff/AbstractRIFFFile.java` | Базовая реализация RIFF-файла и `RIFFVisitor`. |
| 76 | `src/main/java/de/mossgrabers/convertwithmoss/file/riff/AbstractSpecificRIFFChunk.java` | Базовая обёртка типизированного RIFF-чанка поверх `RawRIFFChunk`. |
| 77 | `src/main/java/de/mossgrabers/convertwithmoss/file/riff/CommonRiffChunkId.java` | Перечисление общих RIFF ID (`RIFF`, `LIST`, `JUNK`, и т.д.). |
| 78 | `src/main/java/de/mossgrabers/convertwithmoss/file/riff/IRiffChunk.java` | Интерфейс RIFF-чанка. |
| 79 | `src/main/java/de/mossgrabers/convertwithmoss/file/riff/InfoRiffChunkId.java` | Перечисление RIFF INFO ID (`IART`, `ICMT`, `INAM` и др.). |
| 80 | `src/main/java/de/mossgrabers/convertwithmoss/file/riff/RIFFParser.java` | Потоковый парсер RIFF-структуры. |
| 81 | `src/main/java/de/mossgrabers/convertwithmoss/file/riff/RIFFPrimitivesInputStream.java` | Поток чтения примитивов RIFF (`FourCC`, `UDWORD`, выравнивание по границе 2 байт). |
| 82 | `src/main/java/de/mossgrabers/convertwithmoss/file/riff/RIFFVisitor.java` | Callback-интерфейс обхода дерева RIFF-чанков. |
| 83 | `src/main/java/de/mossgrabers/convertwithmoss/file/riff/RawRIFFChunk.java` | Сырой RIFF-чанк с данными, размером и флагом усечения (`truncated`). |
| 84 | `src/main/java/de/mossgrabers/convertwithmoss/file/riff/RiffChunkId.java` | Интерфейс и утилиты FourCC для RIFF-идентификаторов. |
| 85 | `src/main/java/de/mossgrabers/convertwithmoss/file/wav/BroadcastAudioExtensionChunk.java` | Чанк `bext` (originator, description, originationDateTime). |
| 86 | `src/main/java/de/mossgrabers/convertwithmoss/file/wav/DataChunk.java` | Чанк `data` (аудиоданные WAV, расчёт числа фреймов). |
| 87 | `src/main/java/de/mossgrabers/convertwithmoss/file/wav/FormatChunk.java` | Чанк `fmt ` (формат, каналы, sampleRate, bit depth, коды сжатия). |
| 88 | `src/main/java/de/mossgrabers/convertwithmoss/file/wav/InfoChunk.java` | Чанк `LIST/INFO` с текстовыми метаданными WAV. |
| 89 | `src/main/java/de/mossgrabers/convertwithmoss/file/wav/InstrumentChunk.java` | Чанк `inst` в WAV-файле. |
| 90 | `src/main/java/de/mossgrabers/convertwithmoss/file/wav/SampleChunk.java` | Чанк `smpl` (MIDI unity note, pitch fraction, петли WAV). |
| 91 | `src/main/java/de/mossgrabers/convertwithmoss/file/wav/UnknownChunk.java` | Обёртка неизвестных RIFF-чанков при разборе WAV. |
| 92 | `src/main/java/de/mossgrabers/convertwithmoss/file/wav/WaveFile.java` | Чтение и разбор WAV-файлов, обработка усечённых данных, объединение моно->стерео. |
| 93 | `src/main/java/de/mossgrabers/convertwithmoss/file/wav/WaveRiffChunkId.java` | Перечисление идентификаторов WAV-чанков (`WAVE`, `fmt `, `data`, `smpl`, `inst`, `bext`, и др.). |

---

## 2. Зависимости от Desktop Java, JDK (11–25) и внешних библиотек

### 2.1. Внешние библиотеки проекта (`de.mossgrabers:uitools:2.0.8` в `pom.xml`)
- `de.mossgrabers.tools.XMLUtils` — используется в `DecentSamplerDetector`, `DecentSamplerUiState` (разбор XML в DOM `Document`, выбор дочерних элементов, чтение double/integer атрибутов).
- `de.mossgrabers.tools.FileUtils` — используется в `DecentSamplerDetector`, `AbstractDetector`, `SafeFileNames` (`getNameWithoutType`, `createSafeFilename`).
- `de.mossgrabers.tools.StringUtils` — используется в `BroadcastAudioExtensionChunk`.
- `de.mossgrabers.tools.ui.Functions` — используется в `DecentSamplerDetector`, `DecentSamplerUiState`, `AbstractDetector`, `AbstractFileSampleData`, `InMemorySampleData`, `AudioFileUtils`, `StreamUtils`, `WavFileSampleData`, `AiffCommonChunk`, `AiffFileSampleData`, `AbstractSpecificRIFFChunk`, `RawRIFFChunk` (исключительно для `Functions.getMessage(...)` по ключам `Strings.properties`, JavaFX-классы не используются).

### 2.2. Desktop Java / XML / Audio API (стандартные модули JDK: `java.desktop`, `java.xml`)
- `javax.sound.sampled.*` (`AudioFileFormat`, `AudioFormat`, `AudioFormat.Encoding`, `AudioInputStream`, `AudioSystem`, `UnsupportedAudioFileException`) — в `AbstractDetector`, `AiffFileSampleData`, `AudioFileUtils` (определение формата аудиофайла, чтение/конвертация сэмплов через SPI).
- `javax.imageio.stream.ImageInputStream` — импортируется в `file/riff/RIFFParser.java` (поле `private ImageInputStream iin`, хотя в видимом коде парсинг идёт через `RIFFPrimitivesInputStream`).
- `org.w3c.dom.*` (`Document`, `Element`, `NodeList`, `NamedNodeMap`) и `org.xml.sax.*` (`InputSource`, `SAXException`, `SAXParseException`) — в `DecentSamplerDetector`, `DecentSamplerUiState`, `AbstractDetector`.
- `java.util.zip.*` (`ZipFile`, `ZipEntry`, `CRC32`) — чтение `.dslibrary` и расчёт контрольных сумм в `MathUtils`.
- **JavaFX (`javafx.*`)**: **0** импортов во всех 93 скопированных файлах.

### 2.3. Особенности JDK 11–25 (в `pom.xml`: `<source>25</source>`, `<target>25</target>`)
- **JDK 9**: `Set.of`, `List.of` (`DecentSamplerTag`, `DecentSamplerUiState`, `AbstractDetector`), `InputStream.readAllBytes()`, `InputStream.transferTo()` (`AbstractFileSampleData`).
- **JDK 11**: `String.isBlank()`, `Files.readString()`, `Optional.isEmpty()`, `InputStream.readNBytes(int)`.
- **JDK 12**: `InputStream.skipNBytes(long)` (`StreamUtils`, `AiffCommonChunk`, `AiffFile`, `AiffMarkerChunk`, `AiffSoundDataChunk`, `IffFile`).
- **JDK 14**: `switch` expressions со стрелками `->` (`DecentSamplerDetector`, `DecentSamplerUiState`, `WaveFile`).
- **JDK 16**: `Stream.toList()` (`DecentSamplerUiState`), pattern matching `instanceof final ...` (`AbstractDetector`, `AiffFileSampleData`, `RawRIFFChunk`).
- **JDK 18**: `Math.ceilDiv(int, int)` (`AiffFile`, `AiffFileSampleData`).
- **JDK 19**: `HashSet.newHashSet(int)` (`AiffFile`, `IffFile`).
- **JDK 21**: `Math.clamp(...)` (12 файлов, включая `DecentSamplerDetector`, `DecentSamplerUiState`, `MathUtils`, `WavFileSampleData`, `AiffFileSampleData`), `case null, default` в `switch` (`DecentSamplerUiState`).
- **JDK 22**: безымянные переменные `_` (unnamed patterns/variables) в `catch (final ... _)` и лямбдах `_ -> ...` (`DecentSamplerDetector`, `DecentSamplerUiState`, `AbstractDetector`, `IMultisampleSource`, `AiffFileSampleData`, `AudioFileUtils`, `AbstractListChunk`, `RIFFParser`, `BroadcastAudioExtensionChunk`, `InfoChunk`, `WavFileSampleData`).

---

## 3. Обрезанные ссылки (Cut Excluded References) и исключённые файлы

Копировались оригинальные файлы без модификации; ниже перечислены все ссылки на исключённые классы, которые остались в `import`/сигнатурах скопированных файлов и сознательно не включены в `decent_extract/`:

### 3.1. Прямые обрезанные ссылки в скопированных файлах (15 связей)
| Источник (в `decent_extract/`) | Исключённая ссылка | Причина исключения |
|---|---|---|
| `DecentSamplerDetector.java` | `format.decentsampler.DecentSamplerDetectorUI` | JavaFX UI настроек детектора (`logUnsupportedAttributes`, `isMultisamplePerGroup`). |
| `AbstractCoreTask.java`, `ICoreTask.java`, `IDetector.java`, `AbstractDetector.java` | `core.settings.ICoreTaskSettings` | UI/CLI-интерфейс настроек задач (`javafx.scene.layout.Pane`, `BasicConfig`). |
| `AbstractDetector.java` | `core.settings.MetadataSettingsUI` | JavaFX-панель настроек метаданных (`instanceof MetadataSettingsUI`; базовый контракт чтения метаданных сохранён через `IMetadataConfig`). |
| `AbstractDetector.java` | `file.FlacFileSampleData`, `file.OggFileSampleData`, `file.caf.CafAudioDescriptionChunk`, `file.caf.CafFile`, `file.caf.CafFileSampleData`, `file.ncw.NcwFileSampleData` | Кодеки, упомянутые только в общих ветках `AbstractDetector.loadSampleData`; сам `DecentSamplerDetector.java` напрямую с `Ogg*`/`Flac*`/`Caf*`/`Ncw*` не работает. |
| `file/AudioFileUtils.java` | `core.creator.DestinationAudioFormat`, `core.algorithm.AudioSampleReducer`, `file.flac.FlacEncoder` | Классы конвертации/ресемплинга/записи аудио (относятся к Creator/Writer, не к чтению). |

### 3.2. Прочие исключённые артефакты проекта
- **Запись Decent Sampler**: `DecentSamplerCreator.java`, `DecentSamplerCreatorUI.java`, `core/creator/*`.
- **Шаблоны и локализация**: `src/main/resources/de/mossgrabers/convertwithmoss/templates/dspreset/ui.xml` (проверено по всему `src/main`: используется **только** в `DecentSamplerCreator` и `DecentSamplerCreatorUI` — строго write-only), `templates/dspreset/package-info.java`, `src/main/resources/Strings.properties`.
- **UI и обвязка приложения**: весь пакет `ui/*`, `core/settings/*` (кроме `IMetadataConfig.java`), `CLIBackend`, `ConverterBackend`, `AnalysisLogger`, `ContentsEntry`, `DetectSettings`, `IExecute`, `ParameterLevel`, `ZoneChannels`, `IStreamable`, `DefaultInstrumentSource`, `DefaultPerformanceSource`.
- **Неиспользованные исключения и форматы**: `MultisampleException`, `NoteNotDetectedException`, `ValueNotAvailableException`, прочие форматы в `format/*`, файлы `pom.xml`, `module-info.java` и тесты.
