# Карта извлечённых файлов (`multisample_extract/src/`)

Всего в `multisample_extract/src/main/java/de/mossgrabers/convertwithmoss/` скопировано **108 исходных файлов** из транзитивного графа зависимостей модулей чтения и записи **Bitwig Studio / PreSonus Studio One `.multisample`** (`BitwigMultisampleDetector`, `BitwigMultisampleCreator`, `BitwigMultisampleTag`), а также поддерживающих контрактов `core/`, алгоритмов PCM-ресемплинга, моделей данных и контейнеров WAV/AIFF/RIFF/IFF.

> **Важно (не для прямой компиляции):** Исходники извлечены как эталон для изучения и переноса парсера/райтера `.multisample`. По условиям задачи строго исключены все классы UI/JavaFX/настроек (`EmptySettingsUI`, `WavChunkSettingsUI`, `ICoreTaskSettings`, `MetadataSettingsUI`, `ui/*`, `ProgressLogger`), библиотека `de.mossgrabers.tools.*` (`uitools`), локализации (`Strings.properties`), шаблоны (`templates/`), все остальные форматы сэмплеров, посторонние кодеки (`file/aac/*`, `file/alac/*`, `file/caf/*`, `file/flac/*`, `file/ncw/*`, `FlacFileSampleData`, `Ogg*`), тесты и `pom.xml`. Из-за этого несколько базовых/общих классов (`BitwigMultisampleDetector`, `BitwigMultisampleCreator`, `AbstractDetector`, `AbstractCreator`, `AbstractWavCreator`, `AudioFileUtils`, `AbstractCoreTask`, `ICoreTask`, `ICreator`, `IDetector`) сохраняют импорты/ссылки на отсечённые типы (`EXCLUDED_REF`), что явно зафиксировано в таблицах ниже.

---

## Сводка по десктопным Java-, сторонним и JDK-зависимостям

| Категория зависимости | Где встречается | Причина привязки к десктопу / Java и рекомендация при переносе |
|---|---|---|
| `de.mossgrabers.tools.ui.Functions` (`uitools`) | `AbstractCreator`, `AbstractWavCreator`, `AbstractDetector`, `AudioFileUtils`, `StreamUtils`, `KeyMapping`, `WavFileSampleData`, `AiffFileSampleData`, `AiffCommonChunk`, `AbstractFileSampleData`, `InMemorySampleData`, `AbstractSpecificRIFFChunk`, `RawRIFFChunk` | Десктопная утилита локализации строк (`Functions.getMessage("IDS_...", ...)`). Заменить на собственные сообщения об ошибках / исключения / ключи локализации. |
| `de.mossgrabers.tools.{XMLUtils, FileUtils, StringUtils}` (`uitools`) | `BitwigMultisampleDetector`, `BitwigMultisampleCreator`, `AbstractCreator`, `AbstractDetector`, `SafeFileNames`, `KeyMapping`, `BroadcastAudioExtensionChunk` | `XMLUtils` (парсинг, обход и сериализация DOM, чтение/запись типизированных атрибутов в `Locale.US`); `FileUtils` (`getNameWithoutType`, `createSafeFilename`); `StringUtils` (`fixASCII` в `bext`). Заменить стандартными XML/File/String API целевой платформы. |
| `org.w3c.dom.*` / `org.xml.sax.*` / `javax.xml.*` | `BitwigMultisampleDetector`, `BitwigMultisampleCreator`, `AbstractCreator`, `AbstractDetector` | DOM/SAX/JAXP XML (`Document`, `Element`, `NamedNodeMap`, `InputSource`, `SAXException`, `ParserConfigurationException`, `TransformerException`). На Android/Kotlin можно заменить потоковым `XmlPullParser` / `XmlSerializer`. |
| `javax.sound.sampled.*` | `AbstractDetector`, `AbstractCreator`, `AudioSampleReducer`, `AudioFileUtils`, `AiffFileSampleData` | Пакет `java.desktop`, отсутствует в Android SDK. Используется для определения типа аудиофайла и перекодирования WAV/AIFF/ресемплинга (`AudioSystem`, `AudioFormat`, `AudioInputStream`). Заменяется прямым использованием `WaveFile`/`AiffFile` + собственным ресемплером (`SincResampler`). |
| `javax.imageio.stream.ImageInputStream` | `file/riff/RIFFParser.java` | Пакет `javax.imageio` (`java.desktop`) отсутствует в Android SDK. В `RIFFParser` поле `iin` используется только в `raiseRiffParseError` (при чтении из `InputStream` оно всегда `null`); при портировании удалить. |
| `java.util.zip.*` | `BitwigMultisampleDetector`, `BitwigMultisampleCreator`, `AbstractCreator`, `AbstractWavCreator`, `AbstractFileSampleData`, `WavFileSampleData`, `AiffFileSampleData`, `MathUtils` | Стандартные `ZipFile`, `ZipEntry`, `ZipOutputStream`, `CheckedOutputStream`, `CRC32` (доступны в JDK и Android SDK). |
| `java.nio.file.{Files, Path, attribute.FileTime, StandardCopyOption}` | `AbstractCreator`, `AbstractWavCreator`, `AbstractDetector`, `AbstractFileSampleData`, `AudioFileUtils`, `AiffFileSampleData`, `RawRIFFChunk` | `Files.copy`, `Files.readString`, `Files.readAllBytes`, `Files.delete`, `FileTime.fromMillis`. В Android работает с API 26+, но для SAF (`Uri`) рекомендуется абстракция через `InputStream`/`OutputStream`. |
| `JDK 9–25 API` (`pom.xml`: Java 25) | Разные классы (см. таблицы) | `List.of`/`Set.of` (JDK 9), `InputStream.transferTo` (JDK 9), `String.isBlank` / `Files.readString` / `InputStream.readNBytes` (JDK 11), `InputStream.skipNBytes` (JDK 12), `switch ->` (JDK 14), `StringBuilder.isEmpty` (JDK 15), `record` & pattern `instanceof` (JDK 16), `Math.ceilDiv` (JDK 18), `HashSet.newHashSet` (JDK 19), `Math.clamp` (JDK 21), безымянная переменная `catch (... _)` и `_ ->` (JDK 22). |
| Отсечённые ссылки (`EXCLUDED_REF`) | `BitwigMultisampleDetector`, `BitwigMultisampleCreator`, `AbstractDetector`, `AbstractCreator`, `AbstractWavCreator`, `AudioFileUtils`, `AbstractCoreTask`, `ICoreTask`, `ICreator`, `IDetector` | Ссылки на исключённые UI/настройки (`EmptySettingsUI`, `WavChunkSettingsUI`, `ICoreTaskSettings`, `MetadataSettingsUI`, `ProgressLogger`) и не-PCM кодеки (`AacEncoder`, `AlacEncoder`, `Caf*`, `Flac*`, `Ogg*`, `Ncw*`). При компиляции вне исходного проекта заменяются заглушками/конфигурационными DTO или удаляются из веток, не относящихся к `.multisample`. |

---

## Подробная опись скопированных файлов (108 файлов)

### 1. Модуль Bitwig / Studio One `.multisample` (`format/bitwig/`) — 3 файла

| Файл (относительно `de/mossgrabers/convertwithmoss/`) | Роль в чтении / записи | Зависимости (десктоп / JDK / отсечённые ссылки) |
|---|---|---|
| `format/bitwig/BitwigMultisampleDetector.java` | Ридер `.multisample` ZIP-архива: открывает `multisample.xml`, валидирует корневой `<multisample>` и дочерние теги/атрибуты, парсит метаданные (`category`, `creator`, `description`, `keywords`/`keyword`), `<group>`, устаревший `<layer>`, `<sample>` (`file`, `group`, `sample-start`, `sample-stop`, `gain`, `reverse`, `zone-logic`), `<key>`, `<velocity>`, `<loop>`, загружает WAV через `WavFileSampleData`. | `DOM/SAX XML`, `tools.XMLUtils`, `tools.FileUtils`, `java.util.zip`, `JDK 11 isBlank`, **EXCLUDED_REF**: `core.settings.EmptySettingsUI` |
| `format/bitwig/BitwigMultisampleCreator.java` | Райтер `.multisample`: формирует `multisample.xml` (`generator="ConvertWithMoss"`, метаданные, `<group color="d92e24">`, `<sample>`, `<key>`, `<velocity>`, `<loop>`), открывает `ZipOutputStream` с методом `ZipOutputStream.STORED` (без сжатия), записывает `multisample.xml` и все WAV-сэмплы в корень ZIP. | `DOM XML`, `tools.XMLUtils`, `java.util.zip`, `JDK 11 isBlank`, **EXCLUDED_REF**: `core.settings.WavChunkSettingsUI` |
| `format/bitwig/BitwigMultisampleTag.java` | Константы всех XML-тегов (`multisample`, `generator`, `category`, `creator`, `description`, `keywords`, `keyword`, `group`, `layer`, `sample`, `key`, `velocity`, `select`, `loop`), множеств разрешённых дочерних тегов и карт разрешённых атрибутов. | `JDK 9 Set.of` (чистый JVM) |

---

### 2. Общие вспомогательные классы форматов и WAV-обёртка (`format/`) — 3 файла

| Файл (относительно `de/mossgrabers/convertwithmoss/`) | Роль в чтении / записи | Зависимости (десктоп / JDK / отсечённые ссылки) |
|---|---|---|
| `format/wav/WavFileSampleData.java` | Реализация `AbstractFileSampleData` для WAV-сэмплов (с диска, из `InputStream`, из `WaveFile` или внутри ZIP): чтение метаданных (`Fmt`/`Data`), извлечение длины/root/loops (`addZoneData`), сведение двух моно в стерео (`combine`), обновление метаданных из `bext`/`INFO`, запись WAV с учётом `doesRequireRewrite()`. | `uitools.Functions`, `java.util.zip`, `JDK 15 StringBuilder.isEmpty`, `JDK 21 Math.clamp`, `JDK 22 _` |
| `format/TagDetector.java` | Словари и эвристики определения категории инструмента (`CATEGORY_*`), ключевых слов (`KEYWORDS`) и автора по имени пресета и родительским папкам (используется в `AbstractDetector`, `DefaultMetadata`, `DefaultEnvelope`). | Чистый JVM |
| `format/KeyMapping.java` | Вспомогательный парсер нот и разделения слоёв/каналов по именам файлов; используется из `ZoneChannels.createCombinedName` (`findCommonPrefix`). | `uitools.Functions`, `tools.FileUtils`, `JDK 16 pattern instanceof`, `JDK 22 _` |

---

### 3. Контейнеры WAV, AIFF, RIFF, IFF и аудиоутилиты (`file/`) — 34 файла

#### 3.1. Корневые утилиты (`file/`) — 2 файла

| Файл (относительно `de/mossgrabers/convertwithmoss/`) | Роль в чтении / записи | Зависимости (десктоп / JDK / отсечённые ссылки) |
|---|---|---|
| `file/AudioFileUtils.java` | Утилиты анализа и конвертации аудио: `checkSampleFile`, `convertToWav` / `convertToWavData` (вкл. 32-bit float -> PCM 16/24/32 и ресемплинг через `AudioSampleReducer`), `getRequiredResampling`, `createPathParts`, `getFolderNames`, `convertToByteArray`, а также методы для Ogg-in-WAV и `compressToFLAC`. | `javax.sound.sampled.*`, `uitools.Functions`, `java.nio.file`, `JDK 21 Math.clamp`, `JDK 22 _`, **EXCLUDED_REF**: `file.flac.FlacEncoder` |
| `file/StreamUtils.java` | Низкоуровневое чтение/запись LE и BE примитивов (`u8`/`i8`/`u16`/`i16`/`u24`/`u32`/`i32`/`u64`, `f32`, `f64`), строк (ASCII, UTF-8, UTF-16, Pascal strings), дополнение нулями и проверка тегов. | `uitools.Functions`, `JDK 11 readNBytes`, `JDK 12 skipNBytes` |

#### 3.2. Контейнер WAV (`file/wav/`) — 9 файлов

| Файл (относительно `de/mossgrabers/convertwithmoss/`) | Роль в чтении / записи | Зависимости (десктоп / JDK / отсечённые ссылки) |
|---|---|---|
| `file/wav/WaveFile.java` | Чтение и запись RIFF WAVE (`fmt `, `data`, `smpl`, `inst`, `bext`, `LIST/INFO`, неизвестные чанки), объединение двух моно WAV в стерео (`combine`), восстановление и fade-out усечённых `data`-чанков (`repairTruncatedData`). | `JDK 14 switch ->`, `JDK 21 Math.clamp` |
| `file/wav/FormatChunk.java` | Разбор и запись чанка `fmt ` (`WAVE_FORMAT_PCM`, `WAVE_FORMAT_IEEE_FLOAT`, `WAVE_FORMAT_EXTENSIBLE` и др. коды сжатия, каналы, sample rate, block align, bit depth, расчёт длины в фреймах). | Чистый JVM |
| `file/wav/DataChunk.java` | Чтение, установка и расчёт длительности аудиоданных чанка `data` для PCM, IEEE Float и 1–2ch Extensible. | Чистый JVM |
| `file/wav/SampleChunk.java` | Чтение и запись чанка `smpl` (manufacturer, product, samplePeriod, `MIDIUnityNote` с фиксом big-endian MPC и отрицательного `pitchFraction`, список циклов `SampleChunkLoop`: тип forward/alternating/backward, start, end, fraction, playCount). | Чистый JVM |
| `file/wav/InstrumentChunk.java` | Чтение и запись чанка `inst` (unshiftedNote, fineTune `-50..50`, gain, low/high note, low/high velocity). | Чистый JVM |
| `file/wav/BroadcastAudioExtensionChunk.java` | Чтение и запись BWF-чанка `bext` (description, originator, originatorReference, originationDate/Time, timeReference, UMID, loudness, codingHistory). | `tools.StringUtils`, `JDK 11 isBlank`, `JDK 22 _` |
| `file/wav/InfoChunk.java` | Обработчик RIFF `LIST/INFO` чанка с метаданными (`IART`, `ICRD`, `ICMT`, `IKEY` и т.д.). | `JDK 22 _` |
| `file/wav/UnknownChunk.java` | Прозрачное сохранение неизвестных RIFF-чанков при чтении/перезаписи WAV. | Чистый JVM |
| `file/wav/WaveRiffChunkId.java` | Перечисление FourCC-идентификаторов чанков WAV (`WAVE`, `fmt `, `data`, `smpl`, `inst`, `bext`, `FLLR`, `MD5 ` и др.). | Чистый JVM |

#### 3.3. Инфраструктура RIFF (`file/riff/`) — 11 файлов

| Файл (относительно `de/mossgrabers/convertwithmoss/`) | Роль в чтении / записи | Зависимости (десктоп / JDK / отсечённые ссылки) |
|---|---|---|
| `file/riff/AbstractRIFFFile.java` | Базовый RIFF-файл (`RIFFVisitor`, запись заголовка `RIFF` + чанков, `removeChunks`, извлечение `INFO`-полей). | `JDK 15 StringBuilder.isEmpty` |
| `file/riff/AbstractListChunk.java` | Базовый обработчик сгруппированных `LIST`-чанков (`INFO` и др.). | `JDK 22 _` |
| `file/riff/AbstractSpecificRIFFChunk.java` | Базовый класс типизированных RIFF-чанков поверх `RawRIFFChunk`. | `uitools.Functions` |
| `file/riff/CommonRiffChunkId.java` | Общие FourCC-идентификаторы RIFF (`RIFF`, `LIST`, `JUNK`, `junk`, `NULL`, `UNSUPPORTED`). | Чистый JVM |
| `file/riff/InfoRiffChunkId.java` | Идентификаторы `INFO`-подчанков (`INFO`, `INAM`, `IART`, `ICRD`, `ICMT`, `IKEY`, `IENG` и др.). | Чистый JVM |
| `file/riff/IRiffChunk.java` | Интерфейс RIFF-чанка (`getId`, `getDataSize`, `writeData`, `write`, `infoText`). | Чистый JVM |
| `file/riff/RawRIFFChunk.java` | Хранение сырых байтов/файла RIFF-чанка, чтение/запись LE/BE полей и строк с проверкой длины и поддержкой усечённых чанков. | `uitools.Functions`, `java.nio.file`, `JDK 16 pattern instanceof` |
| `file/riff/RiffChunkId.java` | Интерфейс идентификатора RIFF FourCC и статический конвертер `toASCII`. | Чистый JVM |
| `file/riff/RIFFParser.java` | Потоковый парсер RIFF (`FORM`/`LIST`/локальные чанки), включающий ресинхронизацию при пропущенном pad-байте после нечётных чанков (`resyncMissingPadByte`) и обработку усечённых чанков. | `javax.imageio.stream.ImageInputStream` (только в `raiseRiffParseError`), `JDK 11 readNBytes`, `JDK 22 _` |
| `file/riff/RIFFPrimitivesInputStream.java` | Обёртка `FilterInputStream` для чтения `FOURCC`, `DWORD`/`UDWORD`, трекинга позиции, выравнивания по 2 байтам и `unreadByte`. | Чистый JVM |
| `file/riff/RIFFVisitor.java` | Интерфейс посетителя дерева RIFF (`enteringGroup`, `enterGroup`, `leaveGroup`, `visitChunk`, `checkTopChunk`, `acceptsTruncatedChunk`). | Чистый JVM |

#### 3.4. Контейнер AIFF / IFF (`file/aiff/` и `file/iff/`) — 12 файлов

| Файл (относительно `de/mossgrabers/convertwithmoss/`) | Роль в чтении / записи | Зависимости (десктоп / JDK / отсечённые ссылки) |
|---|---|---|
| `file/aiff/AiffFileSampleData.java` | Реализация `AbstractFileSampleData` для `.aif`/`.aiff` (чтение с диска или из ZIP, конвертация в WAV при записи, чтение `INST`/`MARK` лупов и метаданных). | `javax.sound.sampled.*`, `uitools.Functions`, `java.nio.file`, `java.util.zip`, `JDK 16 pattern instanceof`, `JDK 18 Math.ceilDiv`, `JDK 21 Math.clamp`, `JDK 22 _` |
| `file/aiff/AiffFile.java` | Парсер контейнера `AIFF`/`AIFC` (`COMM`, `SSND`, `MARK`, `INST`, `COMT`, `NAME`, `AUTH`, `(c) `, `ANNO`). | `JDK 12 skipNBytes`, `JDK 18 Math.ceilDiv`, `JDK 19 HashSet.newHashSet` |
| `file/aiff/AiffChunk.java` | Базовый класс локального чанка AIFF. | Чистый JVM |
| `file/aiff/IAiffChunk.java` | Интерфейс чанка AIFF. | Чистый JVM |
| `file/aiff/AiffCommonChunk.java` | Разбор `COMM` (каналы, фреймы, битность, 80-bit IEEE extended sample rate, AIFC типы `NONE`/`twos`/`sowt`/`in24`/`in32`/`23ni` и шифрованный `able`). | `uitools.Functions`, `JDK 9 Set.of`, `JDK 11 readNBytes`, `JDK 12 skipNBytes` |
| `file/aiff/AiffSoundDataChunk.java` | Разбор `SSND` (смещение, размер блока, PCM-аудиоданные). | `JDK 11 readNBytes`, `JDK 12 skipNBytes` |
| `file/aiff/AiffMarkerChunk.java` | Разбор чанка `MARK` (метки маркеров для границ лупа). | `JDK 11 readNBytes` |
| `file/aiff/AiffMarker.java` | Модель одного маркера AIFF (`id`, `position`, `name`). | Чистый JVM |
| `file/aiff/AiffInstrumentChunk.java` | Разбор `INST` (baseNote, detune, key/vel range, gain, sustain/release `AiffLoop`). | Чистый JVM |
| `file/aiff/AiffLoop.java` | Модель петли в `INST` AIFF (`playMode`, `beginLoopMarkerID`, `endLoopMarkerID`). | Чистый JVM |
| `file/iff/IffChunk.java` | Чанк стандарта EA IFF-85 (id, массив байтов, поток данных). | Чистый JVM |
| `file/iff/IffFile.java` | Чтение и запись IFF-чанков `FORM`/`LIST`/`CAT ` и локальных чанков с выравниванием по чётной границе. | `JDK 11 readNBytes`, `JDK 12 skipNBytes`, `JDK 19 HashSet.newHashSet` |

---

### 4. Исключения (`exception/`) — 8 файлов

| Файл (относительно `de/mossgrabers/convertwithmoss/`) | Роль в чтении / записи | Зависимости (десктоп / JDK / отсечённые ссылки) |
|---|---|---|
| `exception/CombinationNotPossibleException.java` | Ошибка невозможности объединения двух моно WAV в стерео (`WaveFile`, `WavFileSampleData`, `ZoneChannels`, `KeyMapping`). | Чистый JVM |
| `exception/CompressionNotSupportedException.java` | Неподдерживаемый формат сжатия WAV в `DataChunk.calculateLength` / `WavFileSampleData`. | Чистый JVM |
| `exception/FormatException.java` | Несовпадение ожидаемого тега при чтении потока в `StreamUtils`. | Чистый JVM |
| `exception/MethodNotImplemented.java` | Исключение в `AbstractDetector.readPerformanceFile` для детекторов без поддержки performance-файлов. | Чистый JVM |
| `exception/MultisampleException.java` | Ошибка маппинга/группировки сэмплов в `KeyMapping`. | Чистый JVM |
| `exception/NoDataInChunkException.java` | Попытка чтения данных пустого или слишком большого RIFF/IFF-чанка (`RawRIFFChunk`, `IffChunk`). | Чистый JVM |
| `exception/NoteNotDetectedException.java` | Ошибка определения MIDI-ноты в `KeyMapping`. | Чистый JVM |
| `exception/ParseException.java` | Общая ошибка разбора бинарного формата (`RIFFParser`, `WaveFile`, `AudioFileUtils` и др.). | Чистый JVM |

---

### 5. Ядро, создатели, детекторы, алгоритмы и модель данных (`core/`) — 60 файлов

#### 5.1. Базовые контракты, создатели, детекторы, алгоритмы, настройки и утилиты — 28 файлов

| Файл (относительно `de/mossgrabers/convertwithmoss/`) | Роль в чтении / записи | Зависимости (десктоп / JDK / отсечённые ссылки) |
|---|---|---|
| `core/ICoreTask.java` | Базовый контракт задач детектора и создателя (`getName`, `getPrefix`, `getSettings`, `getFileEndings`, `shutdown`). | **EXCLUDED_REF**: `core.settings.ICoreTaskSettings` |
| `core/AbstractCoreTask.java` | Абстрактный базовый класс для `AbstractDetector` и `AbstractCreator`. | **EXCLUDED_REF**: `core.settings.ICoreTaskSettings` |
| `core/INotifier.java` | Интерфейс логирования прогресса/ошибок без привязки к JavaFX. | Чистый JVM |
| `core/ISource.java` | Базовый интерфейс источника (`getName`, `getMetadata`). | Чистый JVM |
| `core/IMultisampleSource.java` | Контракт мультисэмпла (`sourceFile`, `subPath`, `groups`, глобальные параметры, `getNonEmptyGroups`, `getAllSampleZones`, `polyphony`, `portamentoTime`). | `JDK 22 _` |
| `core/IInstrumentSource.java` | Контракт инструмента в составе перформанса (`MIDI channel`, `clipKeyRange`, `transpose`, `gain`, `panning`). | Чистый JVM |
| `core/IPerformanceSource.java` | Контракт перформанса (список `IInstrumentSource`). | Чистый JVM |
| `core/DetectSettings.java` | DTO настроек анализа и обработки (`sourceFolder`, `outputFolder`, `libraryName`, параметры ресемплинга/обрезки/нормализации/кроссфейдов). | Чистый JVM |
| `core/ParameterLevel.java` | Enum уровня применения параметров (`INSTRUMENT`, `GROUP`, `ZONE`). | Чистый JVM |
| `core/SafeFileNames.java` | Санитизация имён файлов для ФС и командных оболочек (замена `` `$;% `` на `_` поверх `FileUtils.createSafeFilename`, плюс транслитерация ASCII в `createAscii`). | `tools.FileUtils` |
| `core/MachineProgressReporter.java` | Необязательный вывод прогресса в `stderr` (`CWM_PROGRESS pct=... phase=... detail=...`). | `JDK 21 Math.clamp` |
| `core/ZoneChannels.java` | Анализ конфигурации каналов зон (`MONO`, `STEREO`, `SPLIT_STEREO`, `MIXED`) и объединение split-stereo пар в стерео-зоны. | Чистый JVM |
| `core/creator/ICreator.java` | Контракт создателя формата (`canCreatePreset`, `createPreset`, `createPresetLibrary`, `createPerformance`, `cancel`, `checkProcessingCompatibility`). | **EXCLUDED_REF**: `core.settings.ICoreTaskSettings` |
| `core/creator/AbstractCreator.java` | Базовый класс всех создателей: работа с XML (`createXMLDocument`, `createXMLString`), уникальные имена файлов (`createUniqueFilename`, `withoutExtensionTail`), запись uncompressed ZIP-записей (`storeTextFile`, `storeDataFile`, `putUncompressedEntry`, `storeSampleFiles`), пересчёт позиций при ресемплинге, `rewriteFile`, `trimStartToEnd`. | `javax.sound.sampled.UnsupportedAudioFileException`, `DOM/JAXP XML`, `tools.XMLUtils`, `uitools.Functions`, `java.nio.file`, `java.util.zip`, `JDK 21 Math.clamp`, `JDK 22 _`, **EXCLUDED_REF**: `core.settings.ICoreTaskSettings`, `ui.ProgressLogger` |
| `core/creator/AbstractWavCreator.java` | Базовый класс создателей WAV/AIFF/CAF/FLAC-ориентированных форматов: `createFileName`, `getSampleFileEnding`, `requiresRewrite`, `rewriteFile`, `additionalProcessing` (`updateSampleChunk`, `updateInstrumentChunk`, `updateBroadcastAudioChunk`, удаление `JUNK`/`FLLR`/`MD5 `), плюс ветки записи AIFF/CAF/FLAC. | `uitools.Functions`, `java.nio.file`, `java.util.zip`, `JDK 14/21 switch ->`, `JDK 18 Math.ceilDiv`, `JDK 21 Math.clamp`, **EXCLUDED_REF**: `core.settings.WavChunkSettingsUI`, `file.aac.AacEncoder`, `file.alac.AlacEncoder`, `file.caf.*` |
| `core/creator/DestinationAudioFormat.java` | Конфигурация ограничений выходного WAV (`bitResolutions`, `maxSampleRate`, `upSample`). | Чистый JVM |
| `core/creator/SampleFileFormat.java` | Enum выходных аудиоформатов (`WAV`, `AIFF`, `CAF`, `CAF_ALAC`, `CAF_AAC`, `FLAC`) и их расширений. | Чистый JVM |
| `core/detector/IDetector.java` | Контракт детектора форматов (`detect`, `readSource`, `supportsPerformances`, `cancel`). | **EXCLUDED_REF**: `core.settings.ICoreTaskSettings` |
| `core/detector/AbstractDetector.java` | Базовый диспетчер детекторов: рекурсивный обход папок в стабильном порядке, проверка валидности тегов/атрибутов (`checkChildTags`, `checkAttributes`), создание `IMultisampleSource` с автодетекцией метаданных, поиск файлов с учётом регистра, создание `ISampleData` (WAV/AIFF и отсечённые кодеки). | `javax.sound.sampled.*`, `DOM XML`, `uitools.Functions`, `tools.FileUtils`, `java.nio.file`, `JDK 9 List.of`, `JDK 11 Files.readString`, `JDK 16 pattern instanceof`, `JDK 22 _`, **EXCLUDED_REF**: `core.settings.ICoreTaskSettings`, `core.settings.MetadataSettingsUI`, `file.caf.*`, `file.FlacFileSampleData`, `file.OggFileSampleData`, `file.ncw.NcwFileSampleData` |
| `core/detector/DefaultSource.java` | Базовая реализация `ISource` (`name`, `DefaultMetadata`). | Чистый JVM |
| `core/detector/DefaultMultisampleSource.java` | Реализация `IMultisampleSource` (группы, `getNonEmptyGroups`, агрегация глобального фильтра/огибающей/панорамирования/усиления/тюнинга). | `JDK 22 _` |
| `core/detector/DefaultInstrumentSource.java` | Реализация `IInstrumentSource` (часть публичного API `core/detector/*`). | Чистый JVM |
| `core/detector/DefaultPerformanceSource.java` | Реализация `IPerformanceSource` (часть публичного API `core/detector/*`). | Чистый JVM |
| `core/algorithm/AudioSampleReducer.java` | Уменьшение размера/пересчёт сэмплов: обрезка (`trimSample`), сведение в моно, понижение разрядности, вызов `SincResampler`, нормализация, пересчёт позиций/лупов. | `javax.sound.sampled.*`, `JDK 16 record`, `JDK 21 Math.clamp` |
| `core/algorithm/SincResampler.java` | Высококачественный оконный sinc-ресемплер (окно Кайзера, периодическая интерполяция петли `resampleLoop` + `mapLoop`). | Чистый JVM |
| `core/algorithm/MathUtils.java` | Математические утилиты (`dB <-> linear`, нормализация частоты/времени/диапазонов, `log2`, `calcCRC32`, two's complement). | `java.util.zip.CRC32`, `JDK 21 Math.clamp` |
| `core/settings/IMetadataConfig.java` | Чистый non-UI интерфейс параметров автодетекции метаданных (`isPreferFolderName`, `isCategoryFromNamePrefix`, `getCreatorName`, `getCreatorTags`). | Чистый JVM |
| `core/utils/NoteParser.java` | Парсинг и форматирование MIDI-нот (`C3` = 60, бемоли/диезы, немецкая нотация `H`). Используется в `KeyMapping`. | Чистый JVM |

#### 5.2. Интерфейсы модели (`core/model/`) — 13 файлов

| Файл (относительно `de/mossgrabers/convertwithmoss/`) | Роль в чтении / записи | Зависимости (десктоп / JDK / отсечённые ссылки) |
|---|---|---|
| `core/model/IAudioMetadata.java` | Метаданные аудиопотока (`channels`, `sampleRate`, `bitResolution`, `numberOfSamples`, `isMono`). | Чистый JVM |
| `core/model/IEnvelope.java` | Контракт огибающей DAHDSR (времена, уровни, наклоны кривых, key/velocity time tracking). | Чистый JVM |
| `core/model/IEnvelopeModulator.java` | Модулятор огибающей (`IModulator` + источник `IEnvelope`). | Чистый JVM |
| `core/model/IFileBasedSampleData.java` | Расширение `ISampleData` для файловых/архивных сэмплов (`getFilename`, `updateMetadata`). | Чистый JVM |
| `core/model/IFilter.java` | Контракт фильтра (`FilterType`, poles, cutoff Hz, resonance `0..1`, модуляторы cutoff). | Чистый JVM |
| `core/model/IGroup.java` | Группа сэмплов (`name`, `TriggerType`, group offsets gain/panning/tuning, `sampleZones`, проверки round-robin). | Чистый JVM |
| `core/model/ILfo.java` | Контракт LFO (`LfoWaveform`, frequency, delay, fadeIn, phase, keySync). | Чистый JVM |
| `core/model/ILfoModulator.java` | LFO-модулятор (`ILfo`, `modWheelDepth`). | Чистый JVM |
| `core/model/IMetadata.java` | Описательные метаданные пресета (`description`, `creator`, `creationDateTime`, `category`, `keywords`, `detectMetadata`). | Чистый JVM |
| `core/model/IModulator.java` | Базовый интерфейс модулятора (`depth` в `-1..1`). | Чистый JVM |
| `core/model/ISampleData.java` | Абстрактный источник аудиоданных зоны (`writeSample`, `getAudioMetadata`, `addZoneData`). | Чистый JVM |
| `core/model/ISampleLoop.java` | Контракт петли (`LoopType`, `start`, `end`, `length`, `tuning`, `crossfade`, `loopUntilRelease`). | Чистый JVM |
| `core/model/ISampleZone.java` | Полный контракт зоны сэмпла (имя, диапазоны key/velocity и кроссфейды, start/stop, gain/pan/tune/keyTracking, reverse, oneShot, exclusiveGroup, `PlayLogic`, `TriggerType`, петли, огибающие, LFO, фильтр). | Чистый JVM |

#### 5.3. Перечисления модели (`core/model/enumeration/`) — 5 файлов

| Файл (относительно `de/mossgrabers/convertwithmoss/`) | Роль в чтении / записи | Зависимости (десктоп / JDK / отсечённые ссылки) |
|---|---|---|
| `core/model/enumeration/FilterType.java` | Типы фильтров: `LOW_PASS`, `HIGH_PASS`, `BAND_PASS`, `BAND_REJECTION`. | Чистый JVM |
| `core/model/enumeration/LfoWaveform.java` | Формы волны LFO: `SINE`, `TRIANGLE`, `SQUARE`, `SAWTOOTH_UP`, `SAWTOOTH_DOWN`, `RANDOM`. | Чистый JVM |
| `core/model/enumeration/LoopType.java` | Режимы петли: `FORWARDS`, `BACKWARDS`, `ALTERNATING`. | Чистый JVM |
| `core/model/enumeration/PlayLogic.java` | Логика воспроизведения: `ALWAYS`, `ROUND_ROBIN`, `RANDOM`. | Чистый JVM |
| `core/model/enumeration/TriggerType.java` | Триггеры: `ATTACK`, `RELEASE`, `FIRST`, `LEGATO`. | Чистый JVM |

#### 5.4. Реализации модели (`core/model/implementation/`) — 14 файлов

| Файл (относительно `de/mossgrabers/convertwithmoss/`) | Роль в чтении / записи | Зависимости (десктоп / JDK / отсечённые ссылки) |
|---|---|---|
| `core/model/implementation/AbstractFileSampleData.java` | Базовая работа с путями и ZIP-записями сэмплов (`getHarmonizedZipEntry` с нормализацией `\` -> `/` и удалением ведущего `/`). | `uitools.Functions`, `java.nio.file`, `java.util.zip`, `JDK 9 transferTo` |
| `core/model/implementation/AbstractSampleData.java` | Базовая кэширующая обёртка `getAudioMetadata()`. | Чистый JVM |
| `core/model/implementation/DefaultAudioMetadata.java` | Реализация `IAudioMetadata`. | Чистый JVM |
| `core/model/implementation/DefaultEnvelope.java` | Реализация `IEnvelope` и профилей огибающих по умолчанию для категорий. | `JDK 21 Math.clamp` |
| `core/model/implementation/DefaultEnvelopeModulator.java` | Реализация `IEnvelopeModulator`. | Чистый JVM |
| `core/model/implementation/DefaultFilter.java` | Реализация `IFilter`. | Чистый JVM |
| `core/model/implementation/DefaultGroup.java` | Реализация `IGroup`. | Чистый JVM |
| `core/model/implementation/DefaultLfo.java` | Реализация `ILfo`. | Чистый JVM |
| `core/model/implementation/DefaultLfoModulator.java` | Реализация `ILfoModulator`. | Чистый JVM |
| `core/model/implementation/DefaultMetadata.java` | Реализация `IMetadata` (включая `detectMetadata` через `TagDetector`). | `JDK 11 isBlank` |
| `core/model/implementation/DefaultModulator.java` | Реализация `IModulator`. | `JDK 21 Math.clamp` |
| `core/model/implementation/DefaultSampleLoop.java` | Реализация `ISampleLoop` (вкл. пересчёт crossfade из сэмплов/секунд). | `JDK 21 Math.clamp` |
| `core/model/implementation/DefaultSampleZone.java` | Реализация `ISampleZone` (значения по умолчанию, клонирование метаданных и петель в `fillMetadata`). | `JDK 21 Math.clamp` |
| `core/model/implementation/InMemorySampleData.java` | Обёртка PCM/float-данных сэмпла в памяти с сериализацией в `WaveFile`. | `uitools.Functions` |
