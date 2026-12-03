# Карта извлечённых файлов (`kontakt_extract/src/`)

Всего в `kontakt_extract/src/main/java/de/mossgrabers/convertwithmoss/` скопировано **153 исходных файла** из графа зависимостей модулей чтения **NI Kontakt** (`.nki` v1–8, `.nkm`, монолиты, NI Container), декодера **`.ncw`** и поддерживающих аудио/бинарных моделей.

> **Важно (не для прямой компиляции):** Исходники извлечены как эталон для написания чистого парсера на Kotlin/Android. По условиям задачи строго исключены классы записи/экспорта (`KontaktCreator`, `KontaktCreatorUI`, write-only `GroupModulators`, `KontaktSoundHeader`, `WavCreator`, `core/creator/*`), UI/JavaFX/настройки (`MetadataSettingsUI`, `ICoreTaskSettings`), библиотека `de.mossgrabers.tools.*` (`uitools`), локализации (`Strings.properties`), шаблоны (`templates/`), сторонние кодеки (`Flac*`, `Ogg*`, `Caf*`, `Aac*`, `Alac*`) и остальные форматы сэмплеров. Из-за этого несколько общих диспетчерских/базовых классов (`KontaktDetector`, `AbstractDetector`, `AudioFileUtils`, `AbstractCoreTask`, `IDetector`) сохраняют ссылки на отсечённые типы — это отражено в столбце зависимостей ниже.

---

## Сводка по десктопным Java- и JDK-зависимостям для переноса на Android / Kotlin

| Категория зависимости | Где встречается | Причина несовместимости с Android и замена на Kotlin |
|---|---|---|
| `de.mossgrabers.tools.ui.Functions` (`uitools`) | `Kontakt*`, `nicontainer/*`, `Ncw*`, `AbstractDetector`, `AudioFileUtils`, `StreamUtils`, `Aiff*`, `riff/*`, `WavFileSampleData`, `AbstractFileSampleData`, `InMemorySampleData` | Десктопная утилита локализации/ресурсов (`Functions.getMessage`, `rawFileFor`, `textFileFor`). Заменить на строки ошибок/исключения/логирование; `rawFileFor`/`textFileFor` в `Kontakt5Format` static block и write-методах вообще не нужны для чтения. |
| `de.mossgrabers.tools.{XMLUtils, FileUtils, StringUtils, Pair}` | XML-хендлеры Kontakt 1–4.1, `SoundinfoDocument`, `Kontakt5Format`, `KontaktPresetChunk`, `nicontainer/chunkdata/*`, `SafeFileNames`, `BroadcastAudioExtensionChunk`, `AbstractDetector` | `Pair` -> `kotlin.Pair`; `StringUtils`/`FileUtils` -> Kotlin stdlib (`File.nameWithoutExtension`, `Charsets.UTF_8`, `padEnd`/hex); `XMLUtils` -> `XmlPullParser` или DOM. |
| `javax.sound.sampled.*` | `AbstractNKIMetadataFileHandler`, `AbstractDetector`, `AudioFileUtils`, `AiffFileSampleData` | Отсутствует в Android SDK (`java.desktop`). Заменить собственными парсерами `WaveFile`, `AiffFile`, `NcwFile` (или `MediaExtractor` для сторонних аудиоформатов). |
| `javax.imageio.stream.ImageInputStream` | `file/riff/RIFFParser.java` | Пакет `javax.imageio` отсутствует в Android SDK. Перейти на `InputStream` / `SeekableByteChannel` / `RandomAccessFile`. |
| `org.w3c.dom.*` / `org.xml.sax.*` | `AbstractNKIMetadataFileHandler`, `NiSSMetadataFileHandler`, `K2MetadataFileHandler`, `Kontakt2Format`, `SoundinfoDocument`, `AbstractDetector` | Работает на Android через `javax.xml.parsers`, но в Kotlin эффективнее заменить на потоковый `XmlPullParser`. |
| `JDK 11–25 API` (`pom.xml`: Java 25) | Разные классы (см. таблицы) | `Math.clamp` (JDK 21) -> `coerceIn`; `Math.ceilDiv` (JDK 18) -> `(x + y - 1) / y`; `InputStream.readNBytes`/`skipNBytes` (JDK 11/12, в Android с API 33/34) -> Kotlin-расширения цикла чтения/пропуска; `HashSet.newHashSet` (JDK 19) -> `HashSet(cap)`; безымянные переменные `catch (... _)` (JDK 22); pattern `instanceof` (JDK 16); switch `->` (JDK 14). |
| `java.nio.file.{Files, Path, Paths}` | `AbstractNKIMetadataFileHandler`, `AbstractDetector`, `AudioFileUtils`, `AbstractFileSampleData`, `AiffFileSampleData`, `WavFileSampleData`, `RawRIFFChunk` | На Android работает с `minSdk >= 26`, но для SAF (`Uri` / `DocumentFile` / `ContentResolver`) рекомендуется абстрагировать доступ через потоки/байтовые каналы. |
| Отсечённые ссылки (`EXCLUDED_REF`) | `KontaktDetector`, `AbstractDetector`, `AudioFileUtils`, `AbstractCoreTask`, `ICoreTask`, `IDetector` | Указывают на UI (`MetadataSettingsUI`, `ICoreTaskSettings`), экспорт (`DestinationAudioFormat`, `AudioSampleReducer`, `FlacEncoder`) или не-Kontakt кодеки (`Flac*`, `Ogg*`, `Caf*`). В чистом Kotlin-парсере заменяются чистыми data-классами/интерфейсами (`IMetadataConfig`). |

---

## 1. Модуль NI Kontakt (`format/ni/kontakt/`) — 37 файлов

| Файл (относительно `de/mossgrabers/convertwithmoss/`) | Роль в парсинге | Десктопные / JDK-зависимости |
|---|---|---|
| `format/ni/kontakt/KontaktDetector.java` | Точка входа детектора `.nki`/`.nkm`. Определяет формат по magic bytes (`Magic`, `"hsin"` at offset `0x0C`, K1.5 vs K2 по `0x24`, K5+ monolith) и выбирает нужный `IKontaktFormat`. | `uitools.Functions`, **отсечённая ссылка** `MetadataSettingsUI` |
| `format/ni/kontakt/Magic.java` | Константы магических чисел заголовков K1, K1.5, K2–4.2, K5+ monolith и Soundinfo. | Чистый JVM |
| `format/ni/kontakt/AbstractNKIMetadataFileHandler.java` | Общий DOM XML-парсер пресетов/банков для K1–4.1 (зоны, группы, лупы, фильтры, огибающие, LFO, Start Criteria, `@`-пути сэмплов). Содержит также write-шаблоны. | `javax.sound.sampled.*`, `uitools.Functions`, `tools.FileUtils`, `tools.XMLUtils`, `DOM/SAX XML`, `java.nio.file`, `JDK 21 Math.clamp`, `JDK 16 pattern instanceof`, `JDK 14 switch ->`, `JDK 22 _` |
| `format/ni/kontakt/AbstractTagsAndAttributes.java` | Константы XML-тегов, имён `<V name="..." value="..."/>`, кривых и атрибутов фильтра/модуляции для K1–4.1. | Чистый JVM |
| `format/ni/kontakt/LfoIntensityConverter.java` | Конвертер глубины модуляции LFO между представлением Kontakt (громкость dB, питч центы, cutoff) и нормализованной моделью. | `JDK 21 Math.clamp` |
| `format/ni/kontakt/SoundinfoDocument.java` | Парсер XML-метаданных `<soundinfo>` (название, автор, атрибуты/категории). | `tools.XMLUtils`, `DOM/SAX XML` |
| `format/ni/kontakt/type/IKontaktFormat.java` | Интерфейс чтения/записи форматов разных версий Kontakt (`readNKI`, `readNKM`). | Чистый JVM (`OutputStream` в write-сигнатурах) |
| `format/ni/kontakt/type/AbstractKontaktFormat.java` | Общая логика преобразования бинарных структур K4.2–8 в `IMultisampleSource`/`IPerformanceSource`, расчёт громкости (`valueToDb`), поиск файлов, метаданные. | `uitools.Functions`, `tools.FileUtils`, `tools.Pair`, `JDK 21 Math.clamp` |
| `format/ni/kontakt/type/DecodedPath.java` | Модель декодированного пути к сэмплу из XML (`isAbsolute`, `path`, `library`). | Чистый JVM |
| `format/ni/kontakt/type/KontaktIcon.java` | Таблица маппинга ID иконки (`0x00..0x1C`) в название категории и обратно. | Чистый JVM |
| `format/ni/kontakt/type/kontakt1/Kontakt1Format.java` | Ридер/райтер Kontakt 1 и 1.5 (36-байтный заголовок `0x24` + ZLIB UTF-8 XML). | Чистый JVM |
| `format/ni/kontakt/type/kontakt1/NiSSMetadataFileHandler.java` | Специфичная для Kontakt 1/1.5 XML-логика (`NiSS_Bank`, `NiSS_Program`, нормализация панорамы `0..1`, мультипликативный тюнинг). | `tools.XMLUtils`, `DOM/SAX XML`, `JDK 22 _` |
| `format/ni/kontakt/type/kontakt1/NiSSTag.java` | XML-теги и параметры формата `NiSS_*` (Kontakt 1/1.5). | Чистый JVM |
| `format/ni/kontakt/type/kontakt2/Kontakt2Format.java` | Ридер/райтер Kontakt 2–4.2 (K2–4.1 ZLIB+XML + опц. монолит и `<soundinfo>`, а также K4.2 FastLZ+CRC32 -> бинарный поток K5). | `tools.FileUtils`, `tools.Pair`, `DOM/SAX XML`, `JDK 11/12 readNBytes` |
| `format/ni/kontakt/type/kontakt2/Kontakt2Header.java` | Заголовок K2–4.1 (`170` байт, `0xAA`) и K4.2 (`182` байта с 16B MD5): версии, библиотека, счётчики зон/групп/инструментов, флаг монолита, категории, иконка, контрольная сумма. | `JDK 11/12 readNBytes`, `JDK 14 switch ->` (`MessageDigest` MD5, `Charset`) |
| `format/ni/kontakt/type/kontakt2/K2MetadataFileHandler.java` | Специфичная для Kontakt 2–4.1 XML-логика (`K2_Container`, `K2_Bank`, `K2_Program`, аддитивный тюнинг с версии `>= 0.8`, `<Targets>`). | `tools.XMLUtils`, `DOM/SAX XML`, `JDK 22 _` |
| `format/ni/kontakt/type/kontakt2/K2Tag.java` | XML-теги и параметры формата `K2_*` (Kontakt 2–4.1). | Чистый JVM |
| `format/ni/kontakt/type/kontakt2/monolith/Kontakt2Monolith.java` | Парсер монолитного контейнера K2–4.1 (последовательность блоков: каталог, обои, сэмплы WAV/AIFF/NCW с overview, ZLIB-поток NKI). | `uitools.Functions`, `JDK 11/12 readNBytes/skipNBytes` |
| `format/ni/kontakt/type/kontakt2/monolith/Directory.java` | Чтение блока каталога монолита K2–4.1 (`0x5E70AC54`) и списка `DirectoryEntry`. | `uitools.Functions`, `JDK 11/12 skipNBytes` |
| `format/ni/kontakt/type/kontakt2/monolith/DirectoryEntry.java` | Запись каталога монолита K2–4.1 (UTF-16 имя, смещение `pointer`, тип `DirectoryEntryType`). | `uitools.Functions`, `JDK 11/12 readNBytes` |
| `format/ni/kontakt/type/kontakt2/monolith/DirectoryEntryType.java` | Перечисление типов записей каталога монолита K2–4.1 (`END`, `DIRECTORY`, `SAMPLE`, `NKI`, `WALLPAPER`). | Чистый JVM |
| `format/ni/kontakt/type/kontakt5/Kontakt5Format.java` | Главный ридер/райтер Kontakt 5–8 (`.nki`/`.nkm` в NI Container): проверка шифрования через `AuthorizationChunkData`, чтение пресетов и `Soundinfo`, объединение со встроенными сэмплами монолита. *(Static block загружает write-шаблоны через `Functions.rawFileFor`.)* | `uitools.Functions`, `tools.FileUtils`, `tools.Pair`, `JDK 21 Math.clamp`, `JDK 16 pattern instanceof` |
| `format/ni/kontakt/type/kontakt5/Kontakt5MonolithFormat.java` | Парсер монолитов Kontakt 5–8 (`/\ NI FC MTD  /\`, `/\ NI FC TOC  /\`): разбор TOC и извлечение встроенных `.nki`/`.nkm`/`.wav`/`.aif`/`.ncw`. | `uitools.Functions`, `JDK 11/12 readNBytes/skipNBytes` |
| `format/ni/kontakt/type/kontakt5/KontaktPresetAccessor.java` | Извлекает корневые структуры бинарного пресета K4.2–8 (`PROGRAM`, `BANK`, `SLOT_LIST`, `MULTI_CONFIGURATION`, `FILENAME_LIST(_EX)`). | `uitools.Functions` |
| `format/ni/kontakt/type/kontakt5/KontaktPresetChunk.java` | Рекурсивный бинарный парсер чанков пресета K4.2–8 (`id`, `size`, private/public data, массивы и `PARAMETER_ARRAY_16/32` вкл. Kontakt 8 `v >= 0x13`). | `tools.StringUtils`, `JDK 11/12 readNBytes`, `JDK 14 switch ->` |
| `format/ni/kontakt/type/kontakt5/KontaktPresetChunkID.java` | Константы всех известных ID чанков бинарного пресета (`0x00..0x4E`). | Чистый JVM |
| `format/ni/kontakt/type/kontakt5/Bank.java` | Парсинг структуры `BANK` (`.nkm`: имя, громкость, панорама, мастер-тюн, мастер-темпо). | `JDK 11/12 readNBytes` |
| `format/ni/kontakt/type/kontakt5/SlotList.java` | Парсинг `SLOT_LIST` в `.nkm` (64 слота по 8-байтной битовой маске `BitSet`, `PROGRAM_CONTAINER` / `PROGRAM_LIST`). | `uitools.Functions`, `JDK 11/12 skipNBytes` |
| `format/ni/kontakt/type/kontakt5/MultiConfiguration.java` | Таблица из 64 `MultiInstrument` в `.nkm`. | Чистый JVM |
| `format/ni/kontakt/type/kontakt5/MultiInstrument.java` | Параметры слота мульти-инструмента (24 байта: MIDI-канал, mute/solo). | Чистый JVM |
| `format/ni/kontakt/type/kontakt5/Program.java` | Парсинг `PROGRAM` (`0x28`), `VOICE_GROUPS`, `GROUP_LIST`, `ZONE_LIST`, `LOOP_ARRAY`, соотнесение глобальных зон с группами и solo/mute логика. | `uitools.Functions`, `JDK 21 Math.clamp`, `JDK 11/12 readNBytes`, `JDK 22 _` |
| `format/ni/kontakt/type/kontakt5/Group.java` | Парсинг `GROUP` (`0x04`): громкость, панорама, тюнинг, key tracking, reverse, release trigger, матрица insert FX и фильтров (`FILTER_TYPES[109]`), `STAR_CRIT_LIST`, модуляторы. | `uitools.Functions`, `JDK 21 Math.clamp`, `JDK 22 _` |
| `format/ni/kontakt/type/kontakt5/Zone.java` | Парсинг `ZONE` (`0x4A` и записи списка зон, версии `0x93..0x9C`): sampleStart/End, key/vel диапазоны и кроссфейды, rootKey, громкость, панорама, тюнинг, индекс файла, лупы. | `uitools.Functions`, `JDK 21 Math.clamp` |
| `format/ni/kontakt/type/kontakt5/ZoneLoop.java` | Парсинг элемента `LOOP_ARRAY`: mode (0/1/2/3/5), start, length, loopCount, alternatingLoop, loopTuning, xfadeLength. | `JDK 11/12 readNBytes` |
| `format/ni/kontakt/type/kontakt5/FileList.java` | Парсинг `FILENAME_LIST` (`0x3D`) и `FILENAME_LIST_EX` (`0x4B`, v2/v3) с восстановлением путей из сегментов. | `uitools.Functions`, `JDK 11/12 skipNBytes` |
| `format/ni/kontakt/type/kontakt5/InternalModulator.java` | Парсинг `PAR_INTERNAL_MOD` (`0x0D`) / `PAR_MOD_BASE` (`0x00`): цели (volume/pitch/cutoff), AHDSR/AHD/DBD огибающие, LFO (форма, частота, delay, key sync). | `uitools.Functions`, `JDK 21 Math.clamp`, `JDK 11/12 skipNBytes` |
| `format/ni/kontakt/type/kontakt5/ExternalModulator.java` | Парсинг `PAR_EXTERNAL_MOD` (`0x0C`): velocity->volume/cutoff, pitch bend, modulation wheel -> LFO intensity и пропуск шейпера. | `uitools.Functions` |

---

## 2. Модуль NI Container (`format/ni/nicontainer/`) — 20 файлов

*(Исключена папка `tools/` с отладочными CLI-классами.)*

| Файл (относительно `de/mossgrabers/convertwithmoss/`) | Роль в парсинге | Десктопные / JDK-зависимости |
|---|---|---|
| `format/ni/nicontainer/NIContainerItem.java` | Рекурсивный парсер узла NI Container (`hsin` в смещении `0x0C`, 64-битные длины, UUID, вложенные `NIContainerChildItem` и `NIContainerDataChunk`). | `uitools.Functions`, `tools.StringUtils`, `JDK 11/12 readNBytes/skipNBytes`, `JDK 16 pattern instanceof` |
| `format/ni/nicontainer/NIContainerChildItem.java` | Ссылка на дочерний узел контейнера (`childIndex`, `domainID`, `chunkTypeID`, дочерний `NIContainerItem`). | `tools.StringUtils` |
| `format/ni/nicontainer/NIContainerDataChunk.java` | Цепочка типизированных чанков данных в узле контейнера (читает вложенный `nextDataChunk` рекурсивно до своего payload). | `uitools.Functions`, `tools.StringUtils`, `JDK 16 pattern instanceof` |
| `format/ni/nicontainer/NIContainerChunkType.java` | Перечисление известных ID чанков NI Container (`TERMINATOR`, `AUTHORING_APPLICATION`, `AUTHORIZATION`, `SOUNDINFO_ITEM`, `PRESET_CHUNK_ITEM`, `SUB_TREE_ITEM`, `BNI_*` и др.). | Чистый JVM |
| `format/ni/nicontainer/chunkdata/IChunkData.java` | Базовый интерфейс payload-обработчика чанка NI Container. | Чистый JVM |
| `format/ni/nicontainer/chunkdata/AbstractChunkData.java` | Общие утилиты чтения 64-битных блоков данных чанка. | `uitools.Functions` |
| `format/ni/nicontainer/chunkdata/ChunkDataFactory.java` | Фабрика создания обработчиков `IChunkData` по `NIContainerChunkType`. *(Использует reflection `getDeclaredConstructor`.)* | `JDK 22 _` |
| `format/ni/nicontainer/chunkdata/RootChunkData.java` | Payload корневого чанка контейнера (`id = 100`). | `tools.StringUtils` |
| `format/ni/nicontainer/chunkdata/TerminatorChunkData.java` | Чанк-терминатор цепочки (`id = 1`). | Чистый JVM |
| `format/ni/nicontainer/chunkdata/AuthoringApplicationChunkData.java` | Метаданные приложения/версии Kontakt (`id = 101`: app ID, строка версии). | `uitools.Functions`, `tools.StringUtils` |
| `format/ni/nicontainer/chunkdata/AuthoringApplication.java` | Enum приложений Native Instruments (`KONTAKT`, `GUITAR_RIG`, `MASCHINE` и др.). | Чистый JVM |
| `format/ni/nicontainer/chunkdata/AuthorizationChunkData.java` | Список PID лицензии/серийных номеров (`id = 106`) для детектирования зашифрованных библиотек/патчей. | `uitools.Functions`, `tools.StringUtils` |
| `format/ni/nicontainer/chunkdata/SoundinfoChunkData.java` | UTF-16LE XML `<soundinfo>` внутри контейнера (`id = 108`). | `tools.StringUtils` |
| `format/ni/nicontainer/chunkdata/PresetChunkData.java` | Несжатые или обёрнутые бинарные данные пресета Kontakt (`id = 109`). | `uitools.Functions`, `tools.StringUtils`, `JDK 11/12 readNBytes` |
| `format/ni/nicontainer/chunkdata/SubTreeItemChunkData.java` | Поддерево контейнера (`id = 115`), опционально сжатое FastLZ (при ошибке распаковки ставит `isEncrypted = true`). | `uitools.Functions`, `JDK 11/12 readNBytes/skipNBytes`, `JDK 22 _` |
| `format/ni/nicontainer/chunkdata/BNISoundHeaderChunkData.java` | Совместимый заголовок K4.2 внутри NI Container (`id = 118`). | `tools.StringUtils`, `JDK 11/12 readNBytes` |
| `format/ni/nicontainer/chunkdata/BNIPresetChunkData.java` | Обёртка BNI-пресета (`id = 120`). | `tools.StringUtils` |
| `format/ni/nicontainer/chunkdata/ControllerAssignmentsChunkData.java` | Данные назначений контроллеров (`id = 117`), требуются `ChunkDataFactory`. | `tools.StringUtils` |
| `format/ni/nicontainer/chunkdata/EncryptionItemChunkData.java` | Чанк шифрования (`id = 111`), требуется `ChunkDataFactory`. | `tools.StringUtils` |
| `format/ni/nicontainer/chunkdata/UnusedChunkData.java` | Заглушка для неизвестных/неиспользуемых чанков NI Container. | `tools.StringUtils` |

---

## 3. Декодер `.ncw` (`file/ncw/`) — 2 файла

| Файл (относительно `de/mossgrabers/convertwithmoss/`) | Роль в парсинге | Десктопные / JDK-зависимости |
|---|---|---|
| `file/ncw/NcwFile.java` | Полный бинарный декодер Native Instruments Compressed Wave (`.ncw`): 120-байтный заголовок, таблица смещений блоков, декодирование блоков по 512 сэмплов (delta LSB-first, truncation, mid/side, float), сборка PCM в WAV. | `uitools.Functions`, `JDK 11/12 readNBytes/skipNBytes` (`ByteBuffer`) |
| `file/ncw/NcwFileSampleData.java` | Реализация `IFileBasedSampleData` / `AbstractFileSampleData` для `.ncw` (чтение из файла, памяти или ZIP/монолита, конвертация в поток WAV). | `uitools.Functions` |

---

## 4. Потоковые утилиты, декомпрессия и контейнеры WAV / AIFF / RIFF / IFF — 38 файлов

| Файл (относительно `de/mossgrabers/convertwithmoss/`) | Роль в парсинге | Десктопные / JDK-зависимости |
|---|---|---|
| `file/StreamUtils.java` | Чтение/запись LE и BE примитивов (`u16`, `u32`, `u64`, `f32`, `f64`, ASCII/UTF-8/UTF-16/UTF-16LE строки, проверка тегов). | `uitools.Functions`, `JDK 11/12 readNBytes` |
| `file/CompressionUtils.java` | Распаковка ZLIB (используется K1, K1.5, K2–4.1). | `java.util.zip.Inflater` (есть в Android) |
| `file/FastLZ.java` | Порт распаковщика/упаковщика FastLZ Level 1/2 (используется в K4.2 и `SubTreeItemChunkData` K5+). | Чистый JVM |
| `file/AudioFileUtils.java` | `checkSampleFile`, `createPathParts`, `getFolderNames` (плюс write/resample/encode-методы, которые не используются при чтении). | `javax.sound.sampled.*`, `uitools.Functions`, `java.nio.file`, `JDK 21 Math.clamp`, `JDK 22 _`, **отсечённые ссылки** `DestinationAudioFormat`, `AudioSampleReducer`, `FlacEncoder` |
| `format/TagDetector.java` | Определение категорий/создателя/тегов по имени пресета, папкам и константам категорий Kontakt. | Чистый JVM |
| `format/wav/WavFileSampleData.java` | Чтение метаданных/данных WAV-сэмплов (включая встроенные `WaveFile` из монолитов). | `uitools.Functions`, `java.util.zip`, `JDK 21 Math.clamp`, `JDK 22 _` |
| `file/wav/WaveFile.java` | Чтение RIFF WAVE файла (`fmt `, `data`, `smpl`, `inst`, `bext`, `INFO`). | `JDK 21 Math.clamp` |
| `file/wav/FormatChunk.java` | Разбор WAV-чанка `fmt ` (PCM / IEEE float / channels / sampleRate / bitsPerSample). | Чистый JVM |
| `file/wav/DataChunk.java` | Доступ к аудиоданным WAV (`data`) и расчёт числа фреймов. | Чистый JVM |
| `file/wav/SampleChunk.java` | Разбор WAV `smpl` (лупы, root note, fine tune). | Чистый JVM |
| `file/wav/InstrumentChunk.java` | Разбор WAV `inst` (unity note, fine tune, key/vel range). | Чистый JVM |
| `file/wav/BroadcastAudioExtensionChunk.java` | Разбор WAV `bext`. | `tools.StringUtils`, `JDK 22 _` |
| `file/wav/InfoChunk.java` | Разбор WAV `INFO`-метаданных. | `JDK 22 _` |
| `file/wav/UnknownChunk.java` | Обёртка неизвестных RIFF-чанков WAV. | Чистый JVM |
| `file/wav/WaveRiffChunkId.java` | Идентификаторы RIFF-чанков WAV. | Чистый JVM |
| `file/riff/AbstractListChunk.java` | Базовый RIFF `LIST` чанк. | `JDK 22 _` |
| `file/riff/AbstractRIFFFile.java` | Базовый RIFF-файл. | Чистый JVM |
| `file/riff/AbstractSpecificRIFFChunk.java` | Базовый класс конкретных RIFF-чанков. | `uitools.Functions` |
| `file/riff/CommonRiffChunkId.java` | Общие ID RIFF (`RIFF`, `LIST`). | Чистый JVM |
| `file/riff/InfoRiffChunkId.java` | ID метаданных `INFO`. | Чистый JVM |
| `file/riff/IRiffChunk.java` | Интерфейс RIFF-чанка. | Чистый JVM |
| `file/riff/RawRIFFChunk.java` | Сырые данные RIFF-чанка. | `uitools.Functions`, `java.nio.file`, `JDK 16 pattern instanceof` |
| `file/riff/RiffChunkId.java` | Модель FourCC-идентификатора RIFF. | Чистый JVM |
| `file/riff/RIFFParser.java` | Потоковый парсер RIFF. | `javax.imageio.stream.ImageInputStream`, `JDK 11/12 readNBytes/skipNBytes`, `JDK 22 _` |
| `file/riff/RIFFPrimitivesInputStream.java` | Низкоуровневое чтение RIFF-примитивов. | Чистый JVM |
| `file/riff/RIFFVisitor.java` | Паттерн Visitor для обхода RIFF. | Чистый JVM |
| `file/iff/IffChunk.java` | Чанк стандарта EA IFF-85 (база для AIFF). | Чистый JVM |
| `file/iff/IffFile.java` | Чтение IFF-чанков `FORM`/`LIST`/`CAT `. | `JDK 19 HashSet.newHashSet`, `JDK 11/12 readNBytes/skipNBytes` |
| `file/aiff/AiffFileSampleData.java` | Реализация `IFileBasedSampleData` для `.aif`/`.aiff` (метаданные, маркеры/лупы, преобразование данных). | `javax.sound.sampled.*`, `uitools.Functions`, `java.nio.file`, `java.util.zip`, `JDK 18 Math.ceilDiv`, `JDK 21 Math.clamp`, `JDK 16 pattern instanceof`, `JDK 22 _` |
| `file/aiff/AiffFile.java` | Парсер контейнера AIFF/AIFC (`COMM`, `SSND`, `MARK`, `INST`). | `JDK 19 HashSet.newHashSet`, `JDK 18 Math.ceilDiv`, `JDK 11/12 skipNBytes` |
| `file/aiff/AiffChunk.java` | Базовый чанк AIFF. | Чистый JVM |
| `file/aiff/IAiffChunk.java` | Интерфейс AIFF-чанка. | Чистый JVM |
| `file/aiff/AiffCommonChunk.java` | Разбор `COMM` (каналы, фреймы, битность, 80-bit IEEE extended sample rate, AIFC compression). | `uitools.Functions`, `JDK 11/12 readNBytes/skipNBytes` |
| `file/aiff/AiffSoundDataChunk.java` | Разбор `SSND` (PCM-аудиоданные AIFF). | `JDK 11/12 readNBytes/skipNBytes` |
| `file/aiff/AiffMarkerChunk.java` | Разбор `MARK` (метки для лупов). | `JDK 11/12 readNBytes` |
| `file/aiff/AiffMarker.java` | Модель маркера AIFF. | Чистый JVM |
| `file/aiff/AiffInstrumentChunk.java` | Разбор `INST` (root key, gain, velocity, sustain/release loops). | Чистый JVM |
| `file/aiff/AiffLoop.java` | Модель лупа в `INST` AIFF. | Чистый JVM |

---

## 5. Исключения (`exception/`) — 7 файлов

| Файл (относительно `de/mossgrabers/convertwithmoss/`) | Роль в парсинге | Десктопные / JDK-зависимости |
|---|---|---|
| `exception/CombinationNotPossibleException.java` | Ошибка несовместимой комбинации RIFF/WAV-данных. | Чистый JVM |
| `exception/CompressionNotSupportedException.java` | Неподдерживаемое сжатие аудио (например, сжатый WAV вместо PCM/Ogg/Float). | Чистый JVM |
| `exception/FormatException.java` | Несовпадение ожидаемого текстового/магического тега в `StreamUtils.checkTag`. | Чистый JVM |
| `exception/MethodNotImplemented.java` | Заглушка неподдерживаемых операций в `AbstractDetector`. | Чистый JVM |
| `exception/NoDataInChunkException.java` | Попытка доступа к данным пустого чанка RIFF/IFF. | Чистый JVM |
| `exception/ParseException.java` | Общая ошибка разбора бинарного формата (RIFF, AIFF, WAV). | Чистый JVM |
| `exception/ValueNotAvailableException.java` | Отсутствующий обязательный тег/атрибут в XML-парсере Kontakt. | Чистый JVM |

---

## 6. Ядро и модель данных (`core/`) — 49 файлов

### 6.1. Базовые контракты, детекторы и утилиты (17 файлов)

| Файл (относительно `de/mossgrabers/convertwithmoss/`) | Роль в парсинге | Десктопные / JDK-зависимости |
|---|---|---|
| `core/INotifier.java` | Интерфейс логирования ошибок и статусов без привязки к UI. | Чистый JVM |
| `core/ISource.java` | Базовый интерфейс прочитанного источника с метаданными. | Чистый JVM |
| `core/IInstrumentSource.java` | Инструмент внутри мульти-инструмента (MIDI-канал + `IMultisampleSource`). | Чистый JVM |
| `core/IMultisampleSource.java` | Модель одного `.nki`-инструмента: имя, группы, метаданные, сэмплы, pitch-bend, mapping name. | Чистый JVM |
| `core/IPerformanceSource.java` | Модель `.nkm`-перформанса/мульти (список `IInstrumentSource`). | Чистый JVM |
| `core/ICoreTask.java` | Базовый контракт задач чтения/записи. | **Отсечённая ссылка** `ICoreTaskSettings` |
| `core/AbstractCoreTask.java` | Абстрактный базовый класс для `AbstractDetector`. | **Отсечённая ссылка** `ICoreTaskSettings` |
| `core/MachineProgressReporter.java` | Необязательный отчёт прогресса в `stderr` из `AbstractDetector`. На Android можно выбросить. | `JDK 21 Math.clamp` |
| `core/SafeFileNames.java` | Нормализация безопасных имён файлов (`Normalizer`). | `tools.FileUtils`, `java.text.Normalizer` |
| `core/algorithm/MathUtils.java` | Математика (CRC32 для K4.2 `Kontakt2Format`, преобразования громкости/логарифмов, битовые/знаковые хелперы). | `java.util.zip.CRC32` (есть в Android), `JDK 21 Math.clamp` |
| `core/settings/IMetadataConfig.java` | Конфигурация извлечения метаданных (creator, folder preference, tags) — чистый non-UI интерфейс. | Чистый JVM |
| `core/detector/IDetector.java` | Интерфейс детектора сэмплеров (`detect`, `readSource`, `supportsPerformances`). | **Отсечённая ссылка** `ICoreTaskSettings` |
| `core/detector/AbstractDetector.java` | Общий диспетчер детекторов (`findSampleFile`, рекурсивный поиск без учёта регистра, `createSampleData` для WAV/AIFF/NCW). | `javax.sound.sampled.*`, `uitools.Functions`, `tools.FileUtils`, `DOM/SAX XML`, `java.nio.file`, `JDK 16 pattern instanceof`, `JDK 22 _`, **отсечённые ссылки** `MetadataSettingsUI`, `ICoreTaskSettings`, `CafFile*`, `FlacFileSampleData`, `OggFileSampleData` |
| `core/detector/DefaultSource.java` | Реализация `ISource`. | Чистый JVM |
| `core/detector/DefaultInstrumentSource.java` | Реализация `IInstrumentSource`. | Чистый JVM |
| `core/detector/DefaultMultisampleSource.java` | Реализация `IMultisampleSource` (объединение глобальных параметров). | Чистый JVM |
| `core/detector/DefaultPerformanceSource.java` | Реализация `IPerformanceSource`. | Чистый JVM |

### 6.2. Интерфейсы модели сэмплера (`core/model/`, 13 файлов)

| Файл (относительно `de/mossgrabers/convertwithmoss/`) | Роль в парсинге | Десктопные / JDK-зависимости |
|---|---|---|
| `core/model/IAudioMetadata.java` | Метаданные аудио: каналы, sample rate, bit resolution, длина в фреймах. | Чистый JVM |
| `core/model/IEnvelope.java` | Модель огибающей (DAHDSR + кривые + key/velocity tracking). | Чистый JVM |
| `core/model/IEnvelopeModulator.java` | Модулятор огибающей (источник `IEnvelope` + `depth`). | Чистый JVM |
| `core/model/IFilter.java` | Модель фильтра (тип, полюса, cutoff Гц, резонанс `0..1`, модуляторы cutoff). | Чистый JVM |
| `core/model/IFileBasedSampleData.java` | Файловый/архивный сэмпл с обновлением метаданных. | Чистый JVM |
| `core/model/IGroup.java` | Группа зон (имя, список `ISampleZone`, `TriggerType`). | Чистый JVM |
| `core/model/ILfo.java` | Модель LFO (форма волны, частота Гц, delay, fade-in, phase, key sync). | Чистый JVM |
| `core/model/ILfoModulator.java` | LFO-модулятор (`ILfo`, глубина, модуляция глубины от ModWheel). | Чистый JVM |
| `core/model/IMetadata.java` | Описательные метаданные (creator, category, keywords, description, creationDateTime). | Чистый JVM |
| `core/model/IModulator.java` | Базовый интерфейс модулятора (`depth`, `curve`). | Чистый JVM |
| `core/model/ISampleData.java` | Интерфейс источника аудиоданных сэмпла. | Чистый JVM |
| `core/model/ISampleLoop.java` | Параметры петли (тип, start, end, crossfade, tuning, loopUntilRelease). | Чистый JVM |
| `core/model/ISampleZone.java` | Модель одной зоны сэмпла (ноты, velocity, кроссфейды, tune/pan/gain, filter, огибающие, LFO, PlayLogic, TriggerType, лупы). | Чистый JVM |

### 6.3. Перечисления модели (`core/model/enumeration/`, 5 файлов)

| Файл (относительно `de/mossgrabers/convertwithmoss/`) | Роль в парсинге | Десктопные / JDK-зависимости |
|---|---|---|
| `core/model/enumeration/FilterType.java` | Типы фильтров: `LOW_PASS`, `HIGH_PASS`, `BAND_PASS`, `BAND_REJECTION`. | Чистый JVM |
| `core/model/enumeration/LfoWaveform.java` | Формы LFO: `SINE`, `TRIANGLE`, `SQUARE`, `SAWTOOTH_UP`, `SAWTOOTH_DOWN`, `RANDOM`. | Чистый JVM |
| `core/model/enumeration/LoopType.java` | Режимы петли: `FORWARDS`, `BACKWARDS`, `ALTERNATING`. | Чистый JVM |
| `core/model/enumeration/PlayLogic.java` | Логика воспроизведения слоёв: `ALWAYS`, `ROUND_ROBIN`, `RANDOM`. | Чистый JVM |
| `core/model/enumeration/TriggerType.java` | Триггер группы/зоны: `ATTACK`, `RELEASE`, `FIRST`, `LEGATO`. | Чистый JVM |

### 6.4. Реализации модели (`core/model/implementation/`, 14 файлов)

| Файл (относительно `de/mossgrabers/convertwithmoss/`) | Роль в парсинге | Десктопные / JDK-зависимости |
|---|---|---|
| `core/model/implementation/AbstractFileSampleData.java` | Базовая работа с путями и ZIP-записями сэмплов. | `uitools.Functions`, `java.nio.file`, `java.util.zip` |
| `core/model/implementation/AbstractSampleData.java` | Базовый класс для `ISampleData`. | Чистый JVM |
| `core/model/implementation/DefaultAudioMetadata.java` | Реализация `IAudioMetadata`. | Чистый JVM |
| `core/model/implementation/DefaultEnvelope.java` | Реализация `IEnvelope` и профилей по умолчанию. | `JDK 21 Math.clamp` |
| `core/model/implementation/DefaultEnvelopeModulator.java` | Реализация `IEnvelopeModulator`. | Чистый JVM |
| `core/model/implementation/DefaultFilter.java` | Реализация `IFilter`. | Чистый JVM |
| `core/model/implementation/DefaultGroup.java` | Реализация `IGroup`. | Чистый JVM |
| `core/model/implementation/DefaultLfo.java` | Реализация `ILfo`. | Чистый JVM |
| `core/model/implementation/DefaultLfoModulator.java` | Реализация `ILfoModulator`. | Чистый JVM |
| `core/model/implementation/DefaultMetadata.java` | Реализация `IMetadata`. | Чистый JVM |
| `core/model/implementation/DefaultModulator.java` | Реализация `IModulator`. | `JDK 21 Math.clamp` |
| `core/model/implementation/DefaultSampleLoop.java` | Реализация `ISampleLoop`. | `JDK 21 Math.clamp` |
| `core/model/implementation/DefaultSampleZone.java` | Реализация `ISampleZone`. | `JDK 21 Math.clamp` |
| `core/model/implementation/InMemorySampleData.java` | Обёртка сэмпла WAV/NCW в памяти (используется при извлечении из монолитов K2–4.1 и K5–8). | `uitools.Functions` |
