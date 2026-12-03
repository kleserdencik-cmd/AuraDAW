# Техническая спецификация парсера Native Instruments Kontakt и декодера `.ncw`

Спецификация составлена по исходному коду анализатора **ConvertWithMoss** и содержит все структуры данных, смещения в байтах, порядок байтов (endianness), магические константы, формулы преобразования и ограничения, необходимые для реализации чистого парсера чтения форматов Kontakt (`.nki` v1–8, `.nkm`, монолиты) и декодера сэмплов `.ncw` с нуля на Kotlin для Android.

---

## Раздел 1. Декодер `.ncw` (Native Instruments Compressed Wave)

Формат `.ncw` — собственный контейнер сжатия сэмплов без потерь (разработан для Kontakt 4+), хранящий PCM (16/24/32-бит) или IEEE 754 float (32-бит) аудио в блоках фиксированной длины **512** фреймов с использованием дельта-кодирования или усечения разрядности.

**Порядок байтов (endianness):** все многобайтовые числа в `.ncw` (заголовок, таблица смещений, заголовки блоков) хранятся в **Little-Endian**.

### 1.1. Заголовок файла (120 байт = `0x78`)

| Смещение | Размер | Тип (LE) | Поле | Описание / допустимые значения |
|---|---|---|---|---|
| `0x00` | 4 | `u32` | `fileMagic` | `0xD69EA801` (в файле: `01 A8 9E D6`) |
| `0x04` | 4 | `u32` | `version` | `0x0130` (304 — Kontakt 4) или `0x0131` (305 — Kontakt 5+) |
| `0x08` | 2 | `u16` | `channels` | Количество каналов (обычно `1` или `2`; `NcwFileSampleData` отклоняет `> 2`) |
| `0x0A` | 2 | `u16` | `bitsPerSample` | Битность исходного PCM: `16`, `24` или `32` |
| `0x0C` | 4 | `u32` | `sampleRate` | Частота дискретизации, Гц |
| `0x10` | 4 | `u32` | `numberOfSamples` | Общее количество сэмплов (фреймов) на **один** канал |
| `0x14` | 4 | `u32` | `offsetBlockAddress` | Смещение таблицы адресов блоков от начала файла (стандартно `0x78` = 120) |
| `0x18` | 4 | `u32` | `offsetBlockData` | Смещение начала данных блоков от начала файла |
| `0x1C` | 4 | `u32` | `totalBlocksSize` | Суммарный размер всех блоков данных (ридером не используется) |
| `0x20` | 88 | `byte[88]` | `padding` | Зарезервированные байты (пропустить `88` байт) |

Количество записей в таблице смещений:
```text
numberOfBlocks = (offsetBlockData - offsetBlockAddress) / 4
```
(Примечание: фактическое число аудио-блоков равно `numberOfBlocks - 1`, так как последняя запись в таблице — конечное смещение-ограничитель.)

### 1.2. Таблица смещений блоков (с `0x78`)

1. Считывается массив `offsets` из `numberOfBlocks` значений `u32` (LE).
2. `offsets[0]` обязан быть равен `0`.
3. Для каждого блока с индексом `b` (где `i = 1 .. numberOfBlocks - 1`, а `blockIndex = i - 1`):
   - Размер блока в байтах: `blockSize = offsets[i] - offsets[i - 1]`.
   - Считывается `blockSize` байт сжатых данных блока.

### 1.3. Структура одного блока (`NUM_SAMPLES = 512` фреймов)

Внутри одного блока каналы следуют **последовательно** (`channel = 0 .. channels - 1`, не чередуясь по сэмплам). Для каждого канала сначала идёт 16-байтный заголовок канала:

| Смещение | Размер | Тип (LE) | Поле | Описание |
|---|---|---|---|---|
| `+0x00` | 4 | `u32` | `blockMagic` | `0x3E9A0C16` (обязательная проверка на каждом канале) |
| `+0x04` | 4 | `i32` | `baseValue` | Начальное опорное значение сэмпла (используется для delta-режима) |
| `+0x08` | 2 | `i16` | `bits` | **Знаковое** число бит на закодированное значение (`> 0` delta, `< 0` truncation, `0` raw) |
| `+0x0A` | 2 | `u16` | `flags` | Битовая маска флагов (`0..3`): bit 0 (`0x01`) = `FLAG_MID_SIDE`, bit 1 (`0x02`) = `FLAG_IEEE_FLOAT` |
| `+0x0C` | 4 | `byte[4]` | `padding` | 4 байта выравнивания (пропускаются) |
| `+0x10` | var | `byte[]` | `blockData` | Упакованные данные объёмом `512 * abs(bits) / 8` байт (см. оговорку ниже для `bits == 0`) |

### 1.4. Алгоритмы декодирования канала внутри блока

Битовая упаковка выполняется в порядке **от младших бит к старшим (LSB-first)** — сначала извлекаются младшие биты первого байта потока.

#### Режим 1: `bits > 0` — Delta encoding (`decodeDeltaBlock`)
1. Из `blockData` читаются `512` знаковых значений шириной `precisionInBits = bits` бит с помощью битового аккумулятора (`readPackedValues`):
   - Байты поочерёдно подгружаются в аккумулятор: `bitAccumulator |= (data[byteIndex] & 0xFF) << bitsInAccumulator; bitsInAccumulator += 8`.
   - Пока `bitsInAccumulator >= precisionInBits`:
     - Извлекается `value = bitAccumulator & ((1 << precisionInBits) - 1)`.
     - Выполняется расширение знака (sign extension): если `(value & (1 << (precisionInBits - 1))) != 0`, то `value |= (~0 << precisionInBits)`.
     - Значение записывается в `deltas[count++]`, а аккумулятор сдвигается: `bitAccumulator >>= precisionInBits; bitsInAccumulator -= precisionInBits`.
2. Восстановление 512 сэмплов из `baseValue` и `deltas`:
   ```kotlin
   var prevBase = baseValue
   for (i in 0 until 512) {
       samples[i] = prevBase
       prevBase += deltas[i]
   }
   ```
   *(Обратить внимание: `samples[0] = baseValue`, а `deltas[i]` задаёт приращение от `samples[i]` к `samples[i + 1]`; `deltas[511]` суммируется в конце и в текущем блоке не используется.)*

#### Режим 2: `bits < 0` — Truncation encoding (`decodeTruncatedBlock`)
`precisionInBits = abs(bits)`. В массиве напрямую упакованы 512 значений сэмплов без дельта-накопления (`bitOffset = 0, 1*p, 2*p, ...` в LSB-first):
- Смещения байта и бита: `byteOffset = bitOffset / 8`, `bitRemainder = bitOffset % 8`.
- Если `precisionInBits == 32`:
  - Читаются 4 байта в 64-битный `Long` без переполнения с последующей маскировкой `(temp ushr bitRemainder) and ((1L shl 32) - 1)` -> `Int`.
- Если `precisionInBits < 32`:
  - Собираются `(precisionInBits + 7) / 8` байт начиная с `byteOffset`, сдвигаются вправо на `bitRemainder`, маскируются `(1 shl precisionInBits) - 1` и расширяются по знаковому биту `1 shl (precisionInBits - 1)`.

#### Режим 3: `bits == 0` — Несжатые данные (важная оговорка по коду `NcwFile.java`)
В `NcwFile.java` (строка `294`) имеется **известная особенность/баг** эталонного Java-кода: размер чтения вычисляется как `NUM_SAMPLES * Math.abs(bits) / 8`, что при `bits == 0` даёт `0` байт, после чего цикл пытается скопировать `bytesPerSample = bitsPerSample / 8` байт и вызвать `ByteBuffer.wrap(sampleBytes).getInt()` (что падает при нехватке байт в `blockData` или при `bytesPerSample < 4`).
При реализации с нуля на Kotlin для `bits == 0` следует считывать `512 * (bitsPerSample / 8)` байт и читать каждый сэмпл как знаковое Little-Endian целое соответствующей разрядности (`16`, `24` или `32` бита).

### 1.5. Пост-обработка блока и сборка выходного PCM

Для каждого блока вычисляется фактическое число валидных фреймов:
```kotlin
val offset = blockIndex * 512
val length = minOf(512, numberOfSamples - offset)
```
Копируются только первые `length` сэмплов (последний блок усекается по `numberOfSamples`).

После декодирования всех каналов блока выполняются:
1. **`FLAG_IEEE_FLOAT` (`flags & 0x02 != 0`):** каждый `int` сэмпла реинтерпретируется побитово как 32-битный IEEE 754 `Float` (`Float.intBitsToFloat`).
2. **`FLAG_MID_SIDE` (`flags & 0x01 != 0`):** допускается только при `channels == 2`. Восстановление стереоканалов:
   ```kotlin
   // channel 0 хранит Mid, channel 1 хранит Side
   left[offset + i]  = mid + side
   right[offset + i] = mid - side
   ```
   Операция выполняется в целых `int` для целочисленного PCM или в `float` при выставленном `FLAG_IEEE_FLOAT`.

Полученные сэмплы имеют битность `bitsPerSample` (при записи в WAV пишется `PCM` для `isFloat == false` либо `WAVE_FORMAT_IEEE_FLOAT` `0x0003` при `isFloat == true`, чередуя каналы `for i in 0 until numberOfSamples { for ch in 0 until channels }`).

---

## Раздел 2. Контейнеры, определение версии `.nki`/`.nkm`, шифрование и монолиты

### 2.1. Магические байты и таблица определения формата (`KontaktDetector.detectFormat` & `Magic.java`)

Первичная идентификация выполняется чтением:
1. Первые 4 байта файла (`0x00..0x03`) как **Big-Endian `i32`** (`typeID = fileAccess.readInt()`).
2. 4 ASCII-байта по смещению **`0x0C..0x0F`** (`12..15`).

**Шаг 1:** Если по смещению `0x0C` находится строка `"hsin"` -> это **NI Container** (**Kontakt 5–8** `.nki`/`.nkm`, всегда **Little-Endian**, курсор возвращается в `0`).

**Шаг 2:** Иначе проверяется `typeID` (`Magic`):

| `typeID` (BE i32 при чтении) | Байты в файле | Формат | Порядок байтов | Примечание / уточнение |
|---|---|---|---|---|
| `0x5EE56EB3` | `5E E5 6E B3` | Kontakt 1 `.nki` (`KONTAKT1_INSTRUMENT_LE`) | Little-Endian | Заголовок K1 (`36` байт) |
| `0xB36EE55E` | `B3 6E E5 5E` | Kontakt 1 `.nki` (`KONTAKT1_INSTRUMENT_BE`) | Big-Endian | Заголовок K1 (`36` байт) |
| `0x5AE5D6A4` | `5A E5 D6 A4` | Kontakt 1 `.nkm` (`KONTAKT1_MULTI_LE`) | Little-Endian | Заголовок K1 (`36` байт) |
| `0xA4D6E55A` | `A4 D6 E5 5A` | Kontakt 1 `.nkm` (`KONTAKT1_MULTI_BE`) | Big-Endian | Заголовок K1 (`36` байт) |
| `0x1290A87F` | `12 90 A8 7F` | **Kontakt 1.5 или 2–4.2** `.nki` (`KONTAKT2_INSTRUMENT_LE`) | Little-Endian | Требует проверки смещения `0x04`! |
| `0x7FA89012` | `7F A8 90 12` | **Kontakt 1.5 или 2–4.2** `.nki` (`KONTAKT2_INSTRUMENT_BE`) | Big-Endian | Требует проверки смещения `0x04`! |
| `0x01EF85AB` | `01 EF 85 AB` | **Kontakt 1.5 или 2–4.2** `.nkm` (`KONTAKT2_MULTI_LE`) | Little-Endian | Требует проверки смещения `0x04`! |
| `0xAB85EF01` | `AB 85 EF 01` | **Kontakt 1.5 или 2–4.2** `.nkm` (`KONTAKT2_MULTI_BE`) | Big-Endian | Требует проверки смещения `0x04`! |
| `0x2F5C204E` | `2F 5C 20 4E` (`"/\ N"`) | **Монолит Kontakt 5–8** (`KONTAKT5_MONOLITH`) | Little-Endian | Полная строка `"/\\ NI FC MTD  /\\"` |

#### Как отличить Kontakt 1.5 от Kontakt 2–4.1 и Kontakt 4.2–8
1. **Kontakt 1.5 vs Kontakt 2–4.2:** Для всех 4 magic-значений `KONTAKT2_*`:
   - Определяется `isBigEndian = (typeID == KONTAKT2_INSTRUMENT_BE || typeID == KONTAKT2_MULTI_BE)`.
   - Считывается `u32` по смещению `0x04` (с учётом `isBigEndian`).
   - Если значение **`== 0x24` (36)** -> это **Kontakt 1.5** (`Kontakt1Format`, где `0x04` задаёт начало ZLIB-потока = длина 36-байтного заголовка).
   - Иначе значение является `compressedLength`, и файл парсится через **Kontakt 2–4.2** (`Kontakt2Header`).
2. **Kontakt 2–4.1 (XML) vs Kontakt 4.2 (бинарный):**
   - В `Kontakt2Header` по смещению **`0x08`** (`2` байта `u16` в `isBigEndian`) читается `headerVersion`:
     - `0x100` -> **Kontakt 2–4.1** (ZLIB-сжатый XML; в `0x0A` magic `0x722A013E` LE / `0x3E012A72` BE).
     - `0x110` (`HEADER_KONTAKT_42`) -> **Kontakt 4.2** (FastLZ + CRC32 + бинарный поток пресета K5; в `0x0A` magic `0x1A6337EA` LE / `0xEA37631A` BE). *(Примечание: в javadoc геттера `Kontakt2Header` ошибочно указано `0x101`, но реальная константа `HEADER_KONTAKT_42 = 0x110`.)*
3. **Kontakt 5–8:** Файл начинается с контейнера **NI Container** (`"hsin"` по смещению `0x0C`) или монолита `"/\\ NI FC MTD  /\\"`. Точная версия приложения хранится внутри чанка `AUTHORING_APPLICATION` (`id = 101`).

### 2.2. Определение зашифрованных (защищённых NKS) файлов

Зашифрованные патчи Kontakt 5–8 распознаются по двум признакам (чтобы отклонить их с понятным сообщением вместо ошибки парсинга мусора):
1. **Чанк авторизации `AUTHORIZATION` (`NIContainerChunkType.AUTHORIZATION`, ID `106`)** в `NIContainerItem`:
   - `AuthorizationChunkData`: читается `version` (`u32`, `1`), `pidContent` (`u32`):
     - При `pidContent == 1`: читается `numLicenseBlock` (`u32 == 1`), `numPIDs` (`u32`), далее `numPIDs` строк UTF-16LE с длиной (`readUtf16WithLength`) -> список `serialNumberPIDs`.
   - Если после обхода дерева контейнера список `serialNumberPIDs` непуст:
     - В случае `.nkm` Kontakt шифрует весь блок пресета целиком, даже если защищён хотя бы один инструмент (бросить ошибку о зашифрованном multi с перечислением PID).
     - В случае `.nki` отсутствует расшифрованный `PRESET_CHUNK_ITEM` -> сообщить о зашифрованном поддереве.
2. **Сбой распаковки `SUB_TREE_ITEM` (ID `115`)**:
   - Если `SubTreeItemChunkData` имеет `isCompressed > 0`, но `FastLZ.uncompress(data, sizeUncompressed)` завершается ошибкой (`IOException`) -> чанк считается зашифрованным (`isEncrypted = true`).
3. **Нецелевое приложение NI (`AUTHORING_APPLICATION`, ID `101`)**:
   - Если `AuthoringApplicationChunkData.application != AuthoringApplication.KONTAKT`, контейнер не является пресетом Kontakt.

### 2.3. Заголовки K1/1.5 и K2–4.2

#### Заголовок Kontakt 1 / 1.5 (`36` байт = `0x24`)
*(Все поля считываются с `isBigEndian`, определённым по magic в `0x00`)*
- `0x00` (4B): `fileID` (Magic)
- `0x04` (4B): смещение начала ZLIB (всегда `0x24`)
- `0x08` (2B): `headerVersion` (всегда `0x50`)
- `0x0A` (2B): `platform` (`1` = Mac, `2` = Windows)
- `0x0C` (8B): нули
- `0x14` (4B): `1`
- `0x18` (4B): Unix timestamp UTC+1 (секунды -> дата создания пресета)
- `0x1C` (4B): суммарный размер сэмплов в байтах
- `0x20` (4B): `0`
- `0x24` .. EOF: ZLIB-поток, содержащий UTF-8 XML.

#### Заголовок Kontakt 2–4.2 (`Kontakt2Header`: `170` байт `0xAA` для K2–4.1, `182` байта `0xB6` для K4.2)
*(Все многобайтовые числа читаются в `isBigEndian`, если не указано иное)*
- `0x00` (4B): `fileID`
- `0x04` (4B): `compressedLength` (длина ZLIB или FastLZ-потока)
- `0x08` (2B): `headerVersion` (`0x100` = K2–4.1, `0x110` = K4.2)
- `0x0A` (4B): `headerMagic` (`0x722A013E`/`0x3E012A72` для K2–4.1; `0x1A6337EA`/`0xEA37631A` для K4.2)
- `0x0E` (2B): `patchType` (`0` = NKM, `1` = NKI, `2` = NKB, `3` = NKP, `4` = NKG, `5` = NKZ)
- `0x10` (4B): `kontaktVersion` (4 байта версии; для LE порядок байтов инвертирован; если 4-й байт `== -1`, подменяется на `svnRevision`)
- `0x14` (4B): `libraryID` (ASCII 4 байта в порядке `!isBigEndian`, известные: `"Kon2"`, `"Kon3"`, `"Kon4"`, `"AkPi"`, `"ElPi"`)
- `0x18` (4B): `creation` (Unix timestamp)
- `0x1C` (4B): `unknownA` (при записи — младшие 16 бит числа строк XML)
- `0x20` (2B): `zones`, `0x22` (2B): `groups`, `0x24` (2B): `instruments`
- `0x26` (4B): `sampleSize` (младшие 32 бита)
- `0x2A` (4B): `isMonolith` (`1` = монолит)
- `0x2E` (4B): `minSupportedVersion` (4 байта версии)
- `0x32` (4B): `unknownB` (при записи — старшие 32 бита размера сэмплов)
- `0x36` (4B): `iconID` (`0x00..0x1C`)
- `0x3A` (8B): `author` (`ISO-8859-1`, `.trim()`, починка битых умляутов `EF BF BC` / `C3 BC` -> `ü`)
- `0x42` (1B), `0x43` (1B), `0x44` (1B): `category1`, `category2`, `category3` (индексы в фиксированных таблицах категорий K2)
- `0x45` (86B): `website` (ASCII, до `0x00`)
- `0x9B` (3B): padding
- `0x9E` (4B): `flags`
- `0xA2`:
  - Для K2–4.1 (`!isFourDotTwo`): `4B` custom `checksum`, затем `0xA6` (4B): `svnRevision` (итого `170` байт).
  - Для K4.2 (`isFourDotTwo`): `16B` `md5Checksum`, затем `0xB2` (4B): `svnRevision` (итого `182` байта).

#### Что следует сразу за `Kontakt2Header`:
- **Для K4.2 (`isFourDotTwo == true`):**
  1. `u32` `crc32Hash`
  2. `u32` `decompressedLength`
  3. `32` байта padding (пропустить)
  4. `header.compressedLength` байт -> проверяется `CRC32` (в случае несовпадения — предупреждение), распаковывается `FastLZ.uncompress(compressedData, decompressedLength)` -> даёт бинарный поток чанков формата **Kontakt 5+**. *(Примечание: `Kontakt2Format` при `isFourDotTwo` не вызывает `Kontakt2Monolith`.)*
- **Для K2–4.1 не-монолита (`isMonolith == false`):**
  1. Сразу идёт ZLIB-поток UTF-8 XML.
  2. После конца ZLIB (если остались байты в файле — опциональный трейлер `<soundinfo>`):
     - `u32` LE `0xB00EE1AE` (`SOUNDINFO_HEADER_LE`)
     - `u32` LE `0x000C0101` (`SOUNDINFO_HEADER_VERSION_LE`)
     - `u32` LE `soundinfoSize`
     - если следующий байт не `'<'`, пропустить `(remainingBytesInFile - soundinfoSize)`
     - прочитать `soundinfoSize` байт UTF-8 XML `<soundinfo>` (`properties/name`, `properties/author`, `attributes/attribute` с `value`).

### 2.4. Монолиты Kontakt 2–4.1 (`Kontakt2Monolith`)

Если в K2–4.1 `header.isMonolith == true`, начиная со смещения `170` (`0xAA`) файл состоит из последовательности типизированных блоков, предваряемых `u32 magicID` (в `isBigEndian` файла):

1. **`0x5E70AC54` (`KONTAKT2_NKR_HEADER_ID`) — Каталог (`Directory`):**
   - Пропустить `10` байт (после 4-байтного magic, т.е. всего 14 байт от начала блока).
   - `u32` `numItems`.
   - Пропустить `4` байта.
   - Далее `numItems` записей `DirectoryEntry`:
     - `u16` `length`
     - `u32` `pointer` (смещение целевого блока в файле)
     - `i16` `type`: `0 = END`, `1 = DIRECTORY`, `2 = SAMPLE`, `3 = NKI`, `4 = WALLPAPER`
     - `(length - 8)` байт имени в UTF-16 (`isBigEndian` определяет UTF-16BE / UTF-16LE).
     - *Workaround:* если `type == NKI (3)`, но имя оканчивается на `.wav`, `.ncw`, `.aif`, трактовать запись как `SAMPLE (2)`.
2. **`0x2AE905FA` (`KONTAKT2_NKR_WALLPAPER_ID`) — Обои:** пропустить `14` байт, прочитать `u64` `length`, пропустить `length` байт.
3. **`0x16CCF80A` (`KONTAKT2_NKR_SAMPLE_ID`) — Встроенный сэмпл:**
   - Пропустить `4` байта (magic), прочитать `u16` `version`, пропустить `13` байт.
   - `u32` `sampleLength`, `u32` `overviewLength`, пропустить `4` байта.
   - Если `overviewLength == 0` -> пропустить `sampleLength` байт (это импульсный отклик IR, который также пропускается при сопоставлении имён путём исключения директории `"IR Samples"` из `Directory`).
   - Иначе: прочитать `sampleLength` байт сэмпла и пропустить `overviewLength` байт waveform overview.
   - Если имя файла заканчивается на `.ncw` -> декодировать как `.ncw`, иначе — как WAV.
4. **`0x0040179F` (`KONTAKT2_NKR_SAMPLE_RAW_ID`) — Отдельный overview:** пропустить `8` байт, прочитать 3 x `u32` (`bitsPerValue`, `numChannels`, `numPoints`), пропустить `16` байт, затем пропустить `numPoints * numChannels * 2 * (bitsPerValue / 8)` байт.
5. **`0x4916E63C` (`KONTAKT2_NKR_NKI_ID`) — Встроенный NKI:** пропустить `27 + 170` байт (заголовок записи + заголовок NKI), после чего начинается ZLIB XML (далее также возможен трейлер `<soundinfo>`).

### 2.5. NI Container (Kontakt 5–8) и монолиты Kontakt 5–8

#### Структура монолита Kontakt 5–8 (`Kontakt5MonolithFormat`, всегда Little-Endian)
1. **Заголовок (288 байт):**
   - `16` байт ASCII: `"/\\ NI FC MTD  /\\"`
   - `248` байт padding
   - `8` байт маркер конца: `F0 F0 F0 F0 F0 F0 F0 F0`
   - `u64` LE `fileCount`
   - `u64` LE `totalSize`
2. **Оглавление TOC:**
   - `16` байт ASCII: `"/\\ NI FC TOC  /\\"`
   - `600` байт padding / неизвестные данные
   - `fileCount` записей:
     - `u64` `fileIndex` (**1-based**)
     - `16` байт неизвестных данных
     - `600` байт имени файла в **UTF-16LE** (trim от `\0` / пробелов)
     - `u64` padding
     - `u64` `endOffset` (накопленное смещение конца файла относительно начала области файлов)
   - `8` байт маркер: `F1 F1 F1 F1 F1 F1 F1 F1`
   - `16` байт неизвестных данных
   - `16` байт ASCII: `"/\\ NI FC TOC  /\\"`
   - `592` байта padding
3. **Данные файлов:** сразу после `592`-байтного padding идут сплошным потоком `fileCount` файлов в порядке возрастания `fileIndex`; размер файла `i` = `endOffset[i] - endOffset[i - 1]` (для первого `previousEnd = 0`).
   - Основной пресет ищется по расширению `.nki` или `.nkm` и подаётся в ридер `NIContainerItem`.
   - Встроенные сэмплы с расширением `.wav` / `.ncw` индексируются в таблице TOC; при сборке инструмента (`Kontakt5Format.replaceSamples`) сопоставление с зонами идёт **по имени файла без расширения** (`baseName + ".wav"` или `baseName + ".ncw"`). *(В собственном Kotlin-парсере также полезно учитывать совпадение без учёта регистра или относительный путь, чтобы избегать коллизий одноимённых файлов.)*

#### Структура контейнера `NIContainerItem` (всегда Little-Endian)
- Каждый узел обёрнут 64-битным блоком: `u64 totalLength` (включая сами 8 байт длины -> читать `totalLength - 8` байт):
  1. `u32` (всегда `1`)
  2. `4B` ASCII `"hsin"` (смещение `0x0C` от начала файла для корневого элемента)
  3. `u32` (`1`), `u32` (`0`)
  4. `16B` UUID
  5. `NIContainerDataChunk` (цепочка чанков данных):
     - Обёрнут `u64 totalLength` -> читается: `4B` ASCII `domainID` (напр. `"4KIN"`), `u32 chunkTypeID`, `u32 version` (`1`).
     - Если `chunkTypeID != TERMINATOR (1)`, **сначала рекурсивно читается `nextDataChunk`**, и только оставшиеся байты тела передаются в парсер `IChunkData` текущего `chunkTypeID`.
  6. `u32 version` узла
  7. `u32 numChildren`, далее `numChildren` дочерних ссылок (`NIContainerChildItem`):
     - `u32 childIndex`, `4B` ASCII `domainID`, `u32 chunkTypeID`, вложенный `NIContainerItem`.

**Ключевые типы чанков `NIContainerChunkType` для парсинга Kontakt:**
- `1` (`TERMINATOR`): пустой терминатор цепочки `NIContainerDataChunk`.
- `101` (`AUTHORING_APPLICATION`): `u32 version (1)`, `u32 applicationID` (`KONTAKT = 1`), `u32` (всегда `1`), UTF-16LE строка версии.
- `106` (`AUTHORIZATION`): данные лицензий/PID (см. раздел 2.2).
- `108` (`SOUNDINFO_ITEM`): `u32 version (1)`, UTF-16LE строка XML `<soundinfo>` с длиной.
- `109` (`PRESET_CHUNK_ITEM`): `u32 version (1)`, `u32 size`, `byte[size]` — сырой поток `KontaktPresetChunk`.
- `115` (`SUB_TREE_ITEM`): `u32 version (1)`, `u8 isCompressed`; если `isCompressed > 0`, читаются `u32 uncompressedSize`, `u32 compressedSize`, `byte[compressedSize]`, распаковываются `FastLZ.uncompress` и рекурсивно парсятся как новый `NIContainerItem` (обычно внутри лежат `SOUNDINFO_ITEM` и `PRESET_CHUNK_ITEM`).

---

## Раздел 3. Формат Kontakt 1–4.1 (ZLIB + XML)

После распаковки ZLIB получается UTF-8 XML-документ. Структура параметров унифицирована через элементы:
```xml
<Parameters>
  <V name="paramName" value="paramValue"/>
</Parameters>
```

### 3.1. Иерархия тегов: Kontakt 1/1.5 (`NiSSTag`) vs Kontakt 2–4.1 (`K2Tag`)

| Сущность | Kontakt 1 / 1.5 (`NiSS_*`) | Kontakt 2–4.1 (`K2_*`) |
|---|---|---|
| Корень для `.nkm` | `<NiSS_Bank>` (дети `<NiSS_Program>`) | `<K2_Bank>` (дети `<K2_Container index="..." type="...">` -> `<Programs><K2_Program>`) |
| Корень для `.nki` | `<NiSS_Program>` (или `<NiSS_Bank>`) | `<K2_Container type="single_program">` -> `<Programs><K2_Program>` |
| Параметры слота мульти | В самом `<NiSS_Program>` (`midiChannel`: `0`=Omni, `1..16`) | В корневом `<K2_Bank>` параметры `midiChannel_slot0XX`, `mute_slot0XX`, `solo_slot0XX` (`XX` = двухзначный `index` родительского `K2_Container`) |
| Программа | `<NiSS_Program name="..." version="...">` | `<K2_Program name="..." version="...">` |
| Список групп | `<Groups>` -> `<NiSS_Group index="..." name="...">` | `<Groups>` -> `<K2_Group index="..." name="...">` |
| Список зон | `<Zones>` -> `<NiSS_Zone index="..." groupIdx="...">` | `<Zones>` -> `<K2_Zone index="..." groupIdx="...">` |
| Путь к сэмплу | `<Sample><V name="file" value="..."/></Sample>` (fallback `file_ex`) | `<Sample><V name="file_ex2" value="..."/></Sample>` |
| Фильтр группы | Напрямую внутри группы `<Filter>` (параметры `<V name="type">`, `bypass`, `cutoff`, `resonance`) | Внутри `<GroupInsertFX><K2_Effect index="...">` -> атрибут `<Filter type="...">`, `bypass` на `<K2_Effect>`, `cutoff`/`resonance` в `<Filter>` |
| Внутр. модуляторы | `<IntModulators><NiSS_IntMod index="...">` (цель `<V name="target">`, интенсивность `<V name="intensity">` прямо в `<NiSS_IntMod>`) | `<IntModulators><K2_IntMod index="...">` с `<Targets><Target><V name="target"/><V name="intensity"/><V name="targetObjIdx"/></Target></Targets>` |
| Внеш. модуляторы | `<ExtModulators><NiSS_ExtMod index="...">` (всё плоскими `<V>`, `targetModIdx` для связки с IntMod) | `<ExtModulators><K2_ExtMod index="...">` с `<Targets><Target>` (`targetObjIdx`) |

### 3.2. Извлекаемые теги и формулы преобразования

1. **Программа и метаданные:**
   - Полифония: `<Polyphony><VoiceGroup index="0">` -> `<V name="maxNumVoices"/>` (по умолчанию 64).
   - Имя инструмента: атрибут `name` у программы; если равен `"Instrument 1"` и в программе 1 группа, используется имя первой группы.
   - Ключ/транспонирование инструмента: `lowKey`, `highKey`, `transpose`.
   - Метаданные K2+: `instrumentCredits`, `instrumentAuthor`, `instrumentCat1`, `instrumentCat2`, `instrumentCat3`, `catIconIdx` (заголовка или XML).
   - Мастер громкость/панорама/тюн: в K1 — `masterVolume`, `masterPan`, `masterTune`; в K2 — `volume`, `pan`, `tune`. В `.nkm` громкость и панорама программы применяются к инструменту целиком (`IInstrumentSource`), в `.nki` — умножаются/складываются в зоны.

2. **Группы (`Groups/*`):**
   - Если в `<GroupStart><StartCriteria>` есть `<V name="sequencerOnly" value="yes"/>`, вся группа пропускается.
   - Триггер: `releaseTrigger="yes"` -> `TriggerType.RELEASE`, иначе `ATTACK`.
   - `keyTracking="yes"` -> `1.0`, иначе `0.0`.
   - `reverse="yes"` -> реверс зон.
   - `voiceGroup`: `-1` (или не задано) -> `0` (нет exclusive group), иначе значение `>= 0`.
   - **Round Robin (`<GroupStart>/<StartCriteria>`):** проверяется первый критерий, где `mode` начинается с `"cycle"` (`cycle_round_robin` -> `ROUND_ROBIN`, `cycle_random` -> `RANDOM`). Позиция в цикле: `cycleClass + 1` (т.к. в XML `cycleClass` 0-based).
   - **One-shot на группе (K2+):** на амплитудном модуляторе (`target="volume"`) внутри `<Envelope>` параметр `noteOffLessMode="yes"`.

3. **Зоны (`Zones/*`) — привязка к группе по атрибуту `groupIdx`:**
   - Диапазоны и root key: `rootKey`, `lowKey`, `highKey`, `lowVelocity`, `highVelocity`, `fadeLowKey`, `fadeHighKey`, `fadeLowVelo`, `fadeHighVelo`.
   - Границы сэмпла: `sampleStart` (> 0 -> start), `sampleEnd`: если `sampleEnd > 0`, это абсолютная позиция; если `== 0`, конец сэмпла; если `< 0`, отсчёт назад от длины сэмпла (`totalFrames + sampleEnd`).
   - **Громкость (dB):** линейные коэффициенты перемножаются (`v = zoneVolume * groupVolume * progVolume`), затем переводятся в дБ (удваивается каждые 6 дБ):
     ```text
     dB = (v <= 0) ? -150.0 : max(-150.0, 6.0 * log2(v))
     ```
   - **Панорама (`[-1..1]`):**
     - В Kontakt 1/1.5 все `zonePan`, `groupPan`, `masterPan` заданы в `0..1` (0.5 — центр): `norm = (v - 0.5) / 0.5`.
     - В Kontakt 2–4.1 значения уже в `-1..1` (0 — центр).
     - Итог зоны = `clamp(norm(zonePan) + norm(groupPan) + norm(progPan), -1.0, 1.0)`.
   - **Тюнинг (в полутонах):**
     - В K1 и K2.x (`version < 0.8`) все три (`zoneTune`, `groupTune`, `tune`) — частотные коэффициенты (`1.0` нейтрально): `12 * log2(zoneTune * groupTune * progTune)`.
     - В **Kontakt 3 и 4.1 (`K2_Program` с `version >= 0.8`)** `groupTune` и `program tune` хранятся **аддитивно в октавах** (`0` нейтрально), поэтому для них берётся `2.0^rawValue`, тогда как `zoneTune` всегда остаётся частотным коэффициентом!

4. **Лупы (`<Loops><Loop>`):**
   - `loopStart`, `loopLength` (длина в фреймах -> включительный конец `end = loopStart + loopLength - 1`).
   - `mode`: `"oneshot"` -> выставляет `zone.isOneShot = true` (петля не добавляется); `"until_end"` -> непрерывная петля; `"until_release"` -> sustain-петля (`loopUntilRelease = true`).
   - `alternatingLoop="yes"` при `until_end`/`until_release` -> `LoopType.ALTERNATING`, иначе `FORWARDS`.
   - `loopTuning` -> `12 * log2(loopTuning)` полутонов; `xfadeLength` -> длина кроссфейда в сэмплах.

5. **Фильтры и кривые cutoff:**
   - Поддерживаемые имена: `pro52`, `ladder` (4-pole Low-Pass) и паттерн `^(lp|hp|bp|br)(\d+)pole$` (`lp` -> LP, `hp` -> HP, `bp` -> BP, `br` -> BR; `eq*`, `phaser`, `versatile`, `vowel*`, `sampleAndHold` игнорируются).
   - Из нескольких `K2_Effect` выбирается первый `LOW_PASS`, либо первый встреченный фильтр (индекс `K2_Effect@index` запоминается для сопоставления с `targetObjIdx` модуляторов!).
   - Преобразование нормализованного `cutoff [0..1]` в Гц (`denormalizeCutoff`):
     - Для `pro52` и `ladder`: `440.0 * 2^((20.0 + 100.0 * cutoff - 69.0) / 12.0)`.
     - Для стандартных Low-Pass — логарифмическая интерполяция по 11 точкам (`0.0, 0.1, ..., 1.0`): `[43.6, 91.2, 179.3, 342.2, 642.9, 1200, 2200, 4000, 7200, 12600, 21800]`.
     - Для `hp`/`bp`/`br` — по таблице `[36.1, 75.5, 148.5, 283.4, 532.5, 990.3, 1800, 3300, 5900, 10500, 18100]`.
     - Формула интерполяции сегмента `[index, index+1]` при `position = cutoff * 10`: `table[idx] * (table[idx+1] / table[idx])^(position - idx)`.

6. **Огибающие, LFO и внешние модуляторы:**
   - **Огибающие (`<Envelope type="...">`):**
     - `ahdsr` / `ahd`: `attack`, `hold`, `decay`, (и `sustain`, `release` для `ahdsr`). Все времена в XML заданы в **миллисекундах** -> делить на `1000.0`. `attackSlope = -atkCurving` (в K1 отсутствует -> 0).
     - `dbd` (decay-break-decay): `decay1`, `break`, `decay2` -> аппроксимируется без атаки/сустейна: `decayTime = (break == 0) ? decay1 : decay1 + decay2`.
     - Глубина модуляции pitch-огибающей: интенсивность Kontakt `1.0` = ±1 октава (`1200` центов).
   - **LFO (`<LFO type="...">`):**
     - Типы: `sine`, `triangle`, `rectangle`/`square` -> `SQUARE`, `sawtooth` -> `SAWTOOTH_DOWN` (у Kontakt пила падающая), `random`. (`multi` не поддерживается.)
     - `frequency` (Гц, `<= 0` игнорируется), `delay` (мс -> `/ 1000.0`), `startPhase` (`0..1`), `retrigger="yes"` -> key sync.
     - Интенсивность:
       - `volume` (экспоненциальная): `dB = (|amp| >= 1) ? 96 : min(-20 * log10(1 - |amp|), 96)`, `depth = sign * dB / 96.0`.
       - `pitch`: `1.0` = `1200` центов (при модели ±4800 центов умножается на `1200/4800 = 0.25`).
       - `filterCutoff`: линейная `[-1..1]`.
   - **Внешние модуляторы:**
     - `pitchBend` -> `pitch`: `round(intensity * 1200)` центов (`bendUp = +c`, `bendDown = -c`, clamp `[-9600..9600]`).
     - `velocity` -> `volume`: `depth = intensity`, `curve = +1.0` (т.к. громкость Kontakt отображается по `60*log10(x)`, т.е. `x^3`).
     - `velocity`, `keyPos`, `midiCC` (`ccNumber == 1`) -> `filterCutoff`: глубина модуляции фильтра.
     - `midiCC` (`ccNumber == 1`) -> `intensity` с `targetModIdx`/`targetObjIdx == lfoIndex`: модуляция глубины соответствующего LFO от колеса модуляции (`toModWheelDepth`: вычисление разностной глубины `toDepth(baseInt + mwInt) - toDepth(baseInt)`).

7. **Декодирование `@`-путей к сэмплам (`decodeEncodedSampleFileName`):**
   - Если путь **не** начинается с `'@'`, заменяются `\` на `/` и путь используется как относительный.
   - Если начинается с `'@'`, читается последовательность токенов:
     - `'v'` + 3-значная длина в символах (напр. `v002C:` или имя диска Mac) -> если нет `':'`, добавляется ведущий `'/'` -> том/буква диска (`isAbsolute = true`).
     - `'b'` -> `"../"`.
     - `'d'` + 3-значная длина + имя каталога -> `"dirname/"`.
     - `'m'` + 3-значная длина + имя библиотеки NKS -> сохраняется в `library` (внешние зашифрованные NKS-библиотеки не извлекаются без распаковки базы).
     - `'f'` -> пропустить следующие **6** служебных символов + дочитать остаток строки как имя файла.
     - `'F'` -> пропустить следующие **11** служебных символов + дочитать остаток строки как имя файла.
     - В конце заменяются escape-последовательности `%XXXX` (4 hex-цифры UTF-16) на соответствующие символы Unicode.

---

## Раздел 4. Бинарный формат Kontakt 4.2–8

Бинарный поток пресета извлекается либо после `FastLZ` декомпрессии в K4.2 (`headerVersion == 0x110`), либо из `PRESET_CHUNK_ITEM` (`109`) в `NIContainer` для K5–8. Все числа внутри потока — **Little-Endian**. Строки имён/путей — `u32 charLength` + `charLength * 2` байт **UTF-16LE** (`readUtf16WithLength`), если не указано ASCII.

### 4.1. Рекурсивный формат `KontaktPresetChunk`

Каждый верхнеуровневый или дочерний чанк начинается с заголовка (6 байт):
- `u16 id` (`KontaktPresetChunkID`)
- `u32 objectSize`
- `byte[objectSize]` — тело чанка, способ разбора которого зависит от `id`:

| Тип структуры | Какие `id` используют | Внутреннее устройство тела |
|---|---|---|
| **Structure** | `BANK` (`0x03`), `PROGRAM_CONTAINER` (`0x29`), `PROGRAM` (`0x28`), `PAR_SCRIPT` (`0x06`), `PAR_FX_SEND_LEVELS` (`0x17`), `VOICE_GROUPS` (`0x32`), `PARAMETER_ARRAY_8` (`0x3A`), `INSERT_BUS` (`0x45`), `SAVE_SETTINGS` (`0x47`), `QUICK_BROWSE_DATA` (`0x4E`) | `u8 isStructured`: если `0`, оставшиеся `objectSize - 1` байт -> `publicData`. Если `> 0`: `u16 version`, `u32 privSize` + `privateData`, `u32 pubSize` + `publicData`, `u32 childrenSize` + цикл рекурсивного чтения `KontaktPresetChunk` пока поток детей не исчерпан. |
| **Array** | `GROUP_LIST` (`0x33`, `hasRef = false`), `ZONE_LIST` (`0x34`, `hasRef = true`) | `u32 arrayLength`; затем `arrayLength` элементов: при `hasRef` сначала читается `u32 groupIndex` (`id` дочернего чанка), далее элемент читается как **Structure**. *(Для `GROUP_LIST` всем детям назначается `id = GROUP`.)* |
| **FixedArray** | `PARAMETER_ARRAY_16` (`0x3B`, 16 слотов), `PARAMETER_ARRAY_32` (`0x3C`, 32 слота) | `u8 zeroCheck` (всегда `0`), `u16 version`; **если `version >= 0x13` (Kontakt 8)**, читается `u32 numSlots`, иначе `slots = 16/32`. Далее `slots` раз: `u8 present`; если `present > 0` -> `u16 childId`, `u32 dataSize`, `byte[dataSize] childPublicData` (индекс `slotIndex = i` сохраняется!). |
| **Raw** | `SLOT_LIST` (`0x37`), `PAR_FX` (`0x25`), `FILENAME_LIST` (`0x3D`), `FILENAME_LIST_EX` (`0x4B`), прочие | Все `objectSize` байт трактуются как `publicData`. |

#### Ключевые `KontaktPresetChunkID`
- `0x00` `PAR_MOD_BASE` / `0x0D` `PAR_INTERNAL_MOD` — внутренние модуляторы (огибающие, LFO)
- `0x03` `BANK` — корень `.nkm`
- `0x04` `GROUP` — группа зон
- `0x06` `PAR_SCRIPT` — KSP-скрипт (игнорируется)
- `0x0C` `PAR_EXTERNAL_MOD` — внешние модуляторы
- `0x25` `PAR_FX` — слот insert-эффекта (фильтры внутри `GROUP.privateData`)
- `0x28` `PROGRAM` — инструмент (в `.nki` — на верхнем уровне; в `.nkm` — внутри `SLOT_LIST`)
- `0x29` `PROGRAM_CONTAINER` / `0x36` `PROGRAM_LIST` / `0x37` `SLOT_LIST` / `0x48` `MULTI_CONFIGURATION` — структура `.nkm`
- `0x2C` `ZONE` / `0x34` `ZONE_LIST` / `0x33` `GROUP_LIST` / `0x32` `VOICE_GROUPS`
- `0x38` `STAR_CRIT_LIST` — условия старта группы (Round Robin)
- `0x39` `LOOP_ARRAY` — массив до 8 лупов зоны
- `0x3B` `PARAMETER_ARRAY_16` (внутри `GROUP` хранит `PAR_INTERNAL_MOD`), `0x3C` `PARAMETER_ARRAY_32` (внутри `GROUP` хранит `PAR_EXTERNAL_MOD`)
- `0x3D` `FILENAME_LIST`, `0x4B` `FILENAME_LIST_EX` — таблица путей сэмплов

### 4.2. Разбор мульти-перформанса `.nkm` (`Bank`, `SlotList`, `MultiConfiguration`)

1. **`BANK` (`0x03`):**
   - `publicData`: `f32 masterVolume`, `f32 masterTune` (коэффициент частоты -> `12 * log2(v)`), `u32 masterTempo`, UTF-16LE `name`.
   - `privateData` (если нет `MULTI_CONFIGURATION`, используется для fallback MIDI-каналов): 3 байта (`00 00 01`), `u32 numMidiChannels`, далее `u16 midiChannels[numMidiChannels]`.
   - Дети `BANK`: `SLOT_LIST` (`0x37`) и `MULTI_CONFIGURATION` (`0x48`).
2. **`SLOT_LIST` (`0x37`):**
   - Первые **8 байт** — `BitSet` битовая маска занятых слотов (биты `0..63`).
   - Для каждого выставленного бита `i`: читается `KontaktPresetChunk` (`PROGRAM_CONTAINER` `0x29`) -> внутри ищется `PROGRAM_LIST` (`0x36`) -> в его `publicData` через `readArray(..., hasRef=false)` читается `PROGRAM` (`0x28`) с сохранением `slotIndex = i`.
3. **`MULTI_CONFIGURATION` (`0x48`):**
   - За слотом на уровне `BANK` хранится `MultiInstrument` для каждого из 64 слотов: `u16 midiChannel` (`0`=Omni, `1`=A1..`64`=D16 -> в модели `channel - 1`), `u8 isMuted (>0)`, `u8 isSoloed (>0)`, `u32 numSends`, далее `numSends` x `f32` (уровни aux sends).

### 4.3. Разбор `PROGRAM` (`0x28`)

#### `PROGRAM.publicData` (последовательный поток полей)
1. UTF-16LE `name`
2. `f64` `sizeOfAllSamples`
3. `u8` `midiTranspose` (если `> 128`, вычесть `256` -> диапазон `-24..24`)
4. `f32` `instrumentVolume`, `f32` `instrumentPan` (`-1..1`), `f32` `instrumentTune` (ratio)
5. 4 x `u8`: `clipLowVelocity`, `clipHighVelocity`, `clipLowKey`, `clipHighKey`
6. `u16` `defaultKeySwitch`
7. 4 x `u32`: `dfdChannelPreloadSize`, `libraryID`, `fingerprint`, `loadingFlags`
8. `u8` `groupSolo` (`> 0` — определяет, активен ли режим Solo для групп!)
9. `u32` `iconID` (см. `KontaktIcon`)
10. UTF-16LE `instrumentCredits`, `instrumentAuthor`, `instrumentURL`
11. 3 x `u16`: `instrumentCategory1`, `instrumentCategory2`, `instrumentCategory3`
12. Оставшиеся байты `additionalData` (`8` байт в v5.3+, `20` в v5.4+, `24` в v7+).

#### Дочерние чанки `PROGRAM`:
- **`VOICE_GROUPS` (`0x32`):** первые 2 байта `u16 == 0x60` (`VOICE_GROUP_VERSION`), UTF-16LE имя, пропуск 3 байт, `u32 maxVoices` (`1..1000`, `MAX_VOICES = 1000`).
- **`GROUP_LIST` (`0x33`):** массив групп `Group`.
- **`ZONE_LIST` (`0x34`):** массив зон `Zone` (`id` дочернего элемента = **`groupIndex`**; внутри детей зоны присутствует `LOOP_ARRAY` `0x39`).

**Важное правило Solo/Mute групп (`AbstractKontaktFormat.fillInto`):**
```kotlin
val hasSoloedGroup = program.isGroupSolo && program.groups.any { it.isSoloed }
// Для зоны, принадлежащей group:
val skipZone = if (hasSoloedGroup) !group.isSoloed else group.isMuted
```
Если не учитывать `groupSolo && isSoloed`, альтернативные артикуляции из замьюченных групп наслоятся друг на друга.

### 4.4. Разбор `GROUP` (`0x04`)

#### `GROUP.publicData` (поддерживаются версии `groupChunk.version <= 0x9C`)
1. UTF-16LE `name`
2. `f32` `volume`, `f32` `pan` (`-1..1`), `f32` `tune` (ratio, 1.0 = 0 полутонов)
3. 4 x `u8`: `keyTracking (>0)`, `reverse (>0)`, `releaseTrigger (>0)`, `releaseTriggerNoteMonophonic (>0)`
4. `i32` `releaseTriggerCounter`, `i16` `midiChannel`, `i32` `voiceGroupIdx`, `i32` `fxIdxAmpSplitPoint`
5. `u8` `muted (>0)`, `u8` `soloed (>0)`, `i32` `interpQuality`

#### `GROUP.privateData` — Таблица маршрутизации и Insert FX (фильтры)
1. В начале `privateData` идёт таблица выходов: цикл 12-байтных записей (`ROUTING_ENTRY_SIZE = 12`), пока `u32(data, offset) == 8` (`ROUTING_ENTRY_ID`). *(Если ни одной записи нет — старая структура не парсится.)*
2. После конца таблицы пропустить `INSERT_EFFECTS_OFFSET = 25` байт.
3. Прочитать `u16 version`:
   - Если `version >= 0x13` (Kontakt 8): `numberOfSlots = u32`, иначе `numberOfSlots = 8`.
4. Далее `numberOfSlots` слотов эффектов:
   - `u8 present`: если `0` — пустой слот (следующая итерация).
   - Проверить `u16 chunkId == 0x25` (`PAR_FX`), прочитать `u32 size`, разобрать эффект длины `size`:
     - Фильтр распознаётся при: `size >= 47`, `u32(offset + 7) == 7` (`EFFECT_TYPE_FILTER`), байт bypass `data[offset + 16] == 0` (активен), `u16(offset + 37) == 0x18` (`EFFECT_PARAMETERS_FILTER`).
     - Начало параметров `parametersOffset = offset + 43`, длина `min(u32(offset + 39), size - 43)`.
     - Тип фильтра `type = u32(parametersOffset + 3)`. На `+7` (или на `+8` у Ladder-фильтров с доп. нулевым байтом -> тогда `valuesOffset` сдвигается с `11` на `12`) повторяется `type`.
     - Если число 4-байтных float-параметров `(parametersSize - valuesOffset) / 4 >= 3` (у Daft и Ladder есть дополнительный параметр перед cutoff), `cutoffOffset = parametersOffset + valuesOffset + 4`, иначе `+ 0`.
     - `f32 cutoff` = `cutoffOffset`, `f32 resonance` = `cutoffOffset + 4`.
     - Таблица `FILTER_TYPES` (`0..108`):
       - **Legacy (`2..12`, `16=pro52`, `17=ladder`):** используются кривые из раздела 3.2! (`2=lp1pole`, `3=hp1pole`, `4=bp2pole`, `6=lp2pole`, `7=hp2pole`, `8=lp4pole`, `9=hp4pole`, `10=bp4pole`, `11=br4pole`, `12=lp6pole`, `16=pro52`, `17=ladder`).
       - **Ladder (`30..41` except `40` Peak) и SV (`50..62`):** `note = 20 + 115 * clamp(cutoff, 0, 1)`.
       - **Daft (`70` LP 2p, `71` HP 2p):** `note = 20 + 125 * clamp(cutoff, 0, 1)`.
       - **AR (`100..108`, 2p/4p LP/BP/HP):** `note = 0 + 145 * clamp(cutoff, 0, 1)`.
       - Частота: `freqHz = 440.0 * 2^((note - 69.0) / 12.0)`.

#### `GROUP.children`:
- `STAR_CRIT_LIST` (`0x38`):
  - `u8 count`, далее `count` записей по **34 байта**:
    - Проверяется `+1` `u16 == 0x70` (`START_CRITERIA_VERSION`).
    - `+3` `u32 mode`: `0 = ALWAYS`, `3 = CYCLE_ROUND_ROBIN`, `4 = CYCLE_RANDOM`.
    - `+21` `u16 cycleClass` (0-based -> `sequencePosition = cycleClass + 1`).
- `PARAMETER_ARRAY_16` (`0x3B`): содержит `InternalModulator` (`id = PAR_INTERNAL_MOD (0x0D)` или `PAR_MOD_BASE (0x00)`).
- `PARAMETER_ARRAY_32` (`0x3C`): содержит `ExternalModulator` (`id = PAR_EXTERNAL_MOD (0x0C)`).

### 4.5. Разбор `ZONE` и `LOOP_ARRAY` (`Zone.java`, `ZoneLoop.java`, `Program.parseLoops`)

#### `ZONE.publicData` (версии: `0x93` = K4.2, `0x98` = K5.3–5.6, `0x99` = K5.8, `0x9A..0x9C` = K6.5–K8)
1. `u32 sampleStart`
2. `u32 sampleEnd` (**положительный отступ с конца файла**: `zoneStop = numFrames - sampleEnd`)
3. `u32` (sample start modulation range — пропустить)
4. 9 x `u16`: `lowVelocity`, `highVelocity`, `lowKey`, `highKey`, `fadeLowVelocity`, `fadeHighVelocity`, `fadeLowKey`, `fadeHighKey`, `rootKey`
5. 3 x `f32`: `zoneVolume`, `zonePan` (`-1..1`), `zoneTune` (ratio)
6. **Если `version >= 0x9A`:** пропустить `1 + 1 + 4 = 6` байт. *(Если поток на этом исчерпан — зона без сэмпла, например только скрипт — остановиться; `filenameId` остаётся `-1`.)*
7. `i32 filenameId` (индекс в `FileList.sampleFiles`; если `< 0`, зона игнорируется)
8. `u32 sampleResolution` (битность), `u32 sampleRate`, `u8 numChannels`, `u32 numFrames`
9. `u32` неизвестный параметр (flags)
10. **Если `version <= 0x93`:** пропустить ещё `4` байта (`u32`).
11. `u32 rootNote`, `f32 tuning`, `u8` (unknown), `u32 sampleSize`.

#### `LOOP_ARRAY` (`0x39`) внутри детей зоны
1. Если `data.length < 2` — лупов нет.
2. `u16 loopEnablement` (битовая маска для индексов `0..7`).
3. Для каждого бита `i` в `0..7`, где `(loopEnablement & (1 << i)) != 0`:
   - `u16 loopVersion` (должен быть `0x60`).
   - `ZoneLoop`:
     - `i32 mode`: `1 = UNTIL_END`, `2 = UNTIL_RELEASE`, `3 = ONESHOT` (выставляет `zone.oneShot = true`, луп не добавляется).
     - `u32 loopStart`, `u32 loopLength` (`end = loopStart + loopLength - 1`), `u32 loopCount`.
     - `u8 alternatingLoop (> 0)` -> `ALTERNATING` vs `FORWARDS`.
     - `f32 loopTuning` (`12 * log2(loopTuning)` полутонов).
     - `u32 xFadeLength`.
     - Если в потоке ещё остались байты (`available > 0`), пропустить 1 байт padding (присутствует после каждого лупа, кроме последнего).

### 4.6. Модуляторы K4.2–8 (`InternalModulator`, `ExternalModulator`)

Внутренние и внешние модуляторы используют строки в формате **ASCII с 32-битной LE длиной** (`u32 len` + `len` ASCII-символов). Шэйперы модуляции пропускаются функцией `skipModulationShaper(offset)`: тип `0` (+1B), `1` таблица (`+2 + 128*4` байт), `2` кривая (`+3 + (u8 numPoints) * 3 * 4` байт).

#### `InternalModulator` (`0x0D` `PAR_INTERNAL_MOD` или `0x00` `PAR_MOD_BASE`)
1. Если `id == PAR_MOD_BASE`: пропустить `u32`.
2. Прочитать байт `mainVersion` (если `0`, прочитать следующий байт) -> обязан быть `1`; затем `u16 version` (`0x80` или `0x81`).
3. **Block 1 (`u32 sizeBlock1` + тело):**
   - `u32 count` модулируемых параметров. Для каждого параметра: ASCII `parameterName` (`"volume"`, `"filterCutoff"`, `"pitch"`), `f32 intensity`, `u16 0xFFFF`, `u8 flags` (`0x02 = invert`, `0x08 = noDescription`), `u16 lag`. Если `flags & 0x08 != 0` — пропустить 5 байт, иначе ASCII `modulatorDescription` + `0..2` неизвестных байта + modulation shaper (подбирается перебором `unknown = 0..2`, пока парсинг не сойдётся точно в конец блока).
   - Трейлер Block 1 (`0..1` байт сдвига + `3` флага `<= 1`: `isModSectionOpen`, `isBypassed`, `isRetrigger` + `5` байт + ASCII `sourceName`: `"ENV_AHDSR"`, `"ENV_AHD"`, `"ENV_DBD"`, `"<none>"` + `u32 modulationSourceIndex`: `0/2` = огибающая, `1` = LFO).
4. **Разделитель:** `u32` (всегда `0`).
5. **Block 2 (`u32 sizeBlock2` + `byte[] data`):**
   - Для **LFO (`modulationSourceIndex == 1`)**:
     - `+9` `u32 waveform`: `0=SINE`, `1=SQUARE`, `2=TRIANGLE`, `3=SAWTOOTH_DOWN`, `4=RANDOM`.
     - `+13` `f32 delay` (мс), `+17` `f32 frequency` (Гц), `+25` `f32 startPhase`.
   - Для **DBD (`"ENV_DBD"`)**: `+34` `f32 decay1`, `+38` `f32 breakLevel`, `+42` `f32 decay2` (времена в мс; аппроксимация как в разделе 3.2).
   - Для **AHDSR / AHD (`length >= 59`)**:
     - `+34` `f32 curve` (`attackSlope = -curve`), `+38` `f32 attack`, `+42` `f32 decay`, `+46` `f32 hold`, `+50` `f32 release`, `+54` `f32 sustain`, `+58` `u8 ahdOnly (> 0)`. Времена в **мс** (`/ 1000.0`).

#### `ExternalModulator` (`0x0C` `PAR_EXTERNAL_MOD`)
1. `publicData`: пропуск 3 байт, `u32 blockSize`, чтение `block`.
2. `u32 count` параметров -> рекурсивно читается первый параметр (`targetName`, `f32 paramIntensity`, `0xFFFF`, `flags` `0x02 = invert`, `description`, при `targetName == "intensity"` байт `+0` = `targetIndex` — `slotIndex` внутреннего модулятора!, затем `0..2` байт + шэйпер).
3. В конце блока: ASCII `sourceName`, `u32` (`1`), `u32 sourceType`:
   - `0x00` / `0x06` = Velocity, `0x01` = PitchBend, `0x04` = MIDI CC (`ccNumber = u8` сразу после `sourceType`), `0x05` = Key Position, `0x08` = Release Trigger Counter.

### 4.7. Таблица путей к сэмплам (`FileList`: `FILENAME_LIST` / `FILENAME_LIST_EX`)

1. Если `id == FILENAME_LIST_EX` (`0x4B`): прочитать `u16 version` (`2` или `3`).
   - Если `version == 3`: вызывается `readFilesV2`: `i32 size`, пропуск `8` байт; затем `size - 1` раз: чтение пути `readFile()`, затем (если остались байты) пропуск `4` байт + `8B timestamp` + `20` байт, и в самом конце `24` байта padding.
   - Если `version == 2` или `id == FILENAME_LIST` (`0x3D`): читаются два списка `readFiles()` (`specialFiles`, затем `sampleFiles`), затем метаданные дат (`12B * sampleFiles.size()`) и для `FILENAME_LIST_EX` ещё `u32 * sampleFiles.size()` + `otherFiles`.
2. Каждая запись пути `readFile()`: `u32 segmentCount`, далее `segmentCount` сегментов:
   - `segmentType == 0`: 2 байта ASCII (буква диска: пусто -> `"/"`, иначе `"X:/"`).
   - `segmentType == 1`: UTF-16LE (буква диска / том).
   - `segmentType == 2`: UTF-16LE имя каталога + `"/"`.
   - `segmentType == 3`: `"../"`.
   - `segmentType == 4`: UTF-16LE имя файла.
3. При разрешении на устройстве: если путь абсолютный (или начинается с `"/Volumes"`), но файл на диске не найден (путь сохранён с другого ПК/Mac) — ищется по имени файла в папке пресета; если не найдены все файлы — выполняется поиск вверх до `2` уровней и рекурсивный поиск без учёта регистра.

---

## Раздел 5. Матрица ограничений

| Категория параметров | Статус извлечения | Пояснения и особенности реализации |
|---|---|---|
| **Аудиоформат `.ncw`** | **Надёжно** | Полная распаковка K4/K5 (`0x130`/`0x131`), 16/24/32-бит PCM и IEEE float32, Mid/Side, delta/truncated. Оговорка: при `bits == 0` писать собственный raw PCM reader вместо бага `NcwFile.java:294`. |
| **Определение версий `.nki`/`.nkm`** | **Надёжно** | Чёткая классификация K1, K1.5 (`0x24` на `+0x04`), K2–4.1 (`0x100`), K4.2 (`0x110`), K5–8 (`hsin`), монолитов K2–4.1 и K5–8. |
| **Зашифрованные файлы (NKS / Protected)** | **Корректный отказ** | Отслеживаются по `AuthorizationChunkData` (PID) и провалу `FastLZ` в `SubTreeItemChunkData`. Расшифровка невозможна (требует закрытые ключи NI Service Center / Native Access) — файлы отклоняются с понятной ошибкой. |
| **Монолиты K2–4.1 и K5–8** | **Надёжно (WAV / NCW)** | В K2–4.1 извлекаются встроенные NKI, WAV/NCW (AIFF в `Kontakt2Monolith.mapSamples()` передаётся в `WavFileSampleData`; IR-сэмплы пропускаются). В K5–8 извлекаются `.nki`/`.nkm`/`.wav`/`.ncw`; прочие расширения в `Kontakt5MonolithFormat.createSamples()` игнорируются. |
| **Раскладка зон, слоёв, громкость/пан/тюн** | **Надёжно** | Ноты, rootKey, velocity, key/vel crossfades, start/stop (учтена инверсия знака/отступа `sampleEnd` между K1–4.1 и K5+), gain (`6 dB`/doubling), pan, tune (учтено аддитивное октавное хранение в K3–4.1 `>= 0.8`), solo/mute групп K5+, слоты NKM. |
| **Триггеры, Round Robin, Voice Groups** | **Надёжно** | `ATTACK`/`RELEASE`, `ROUND_ROBIN`/`RANDOM` с 0->1 индексацией `cycleClass`, `voiceGroup` -> exclusive group. Сложные условия старта (controller, key switch conditions, `AND`/`OR` цепочки нескольких `StartCriteria`) **не поддерживаются**. |
| **Лупы и One-Shot** | **Надёжно** | До 8 лупов (K4.2+), режимы `until_end`, `until_release`, `oneshot`, `alternatingLoop`, кроссфейд и `loopTuning`. `loopCount` читается, но может не применяться в целевой модели с бесконечным сустейн-циклом; `noteOffLessMode` в K2+ даёт one-shot. |
| **Фильтры группы** | **Надёжно / Ограничение числа** | Поддерживаются LP/HP/BP/BR (1–6 полюсов), `pro52`, `ladder`, Ladder 30–41, SV 50–62, Daft 70–71, AR 100–108 с точными кривыми/формулами cutoff. **Ограничение:** читается один активный фильтр на группу (в K2–4.1 приоритет отдаётся LP; в `Group.java` K5+ добавляются в список, но в зоне применяется `filter` группы); `Ladder Peak` (`40`), EQ, Phaser, Vowel и др. эффекты игнорируются. |
| **Огибающие и LFO** | **Надёжно / Аппроксимация** | AHDSR/AHD (времена, sustain, `-atkCurving`) и LFO (`sine`, `triangle`, `square`, `sawtooth_down`, `random`, delay, startPhase, retrigger, ModWheel CC1) переносятся точно. **Аппроксимации:** 1) `DBD` (decay-break-decay) свёрнута в одиночный `decay1 + decay2`; 2) не поддерживаются `Multi`-LFO и `LFO fade-in`; 3) для `velocity -> volume` кривая фиксируется как `curve = +1.0` (`x^3`). |
| **Шэйперы и не-CC1 модуляторы** | **Не поддерживаются** | 128-шаговые таблицы и кривые шэйперов в `PAR_INTERNAL_MOD`/`PAR_EXTERNAL_MOD` пропускаются (вычисляются размеры только чтобы дойти до источника). Модуляция через CC != 1, Aftertouch, Env Follower, модуляция старта сэмпла (`sampleStart modulation`), динамические маршруты KSP игнорируются. |
| **Скрипты (KSP) и Insert/Send FX** | **Не поддерживаются** | `PAR_SCRIPT`, `PAR_FX_SEND_LEVELS`, `INSERT_BUS`, эффекты Reverb/Delay/Chorus/Compressor/Distortion/IR Convolution, а также группы с `sequencerOnly="yes"` (Time Machine / Beat Machine / Slice Sequencer) игнорируются. |
| **Внешние NKS-пути (`@m`)** | **Не поддерживаются** | Загрузочные пути внутри закрытых библиотек `@m<len><LibName>` не разрешаются в локальные файлы без доступа к ресурсам библиотеки NKS. |
| **Парсинг K4.2–8 без документированной схемы** | **Хрупкость смещений** | В `InternalModulator` / `ExternalModulator` присутствуют `0..2` неидентифицированных байта выравнивания после описания параметра и шэйперов — парсер решает это методом перебора смещений (backtracking) до точного схождения размера блока. При появлении новых версий Kontakt (9+) допустимые пределы версий чанков (`version <= 0x9C` в Group/Zone и `FIXED_ARRAY_VERSION_WITH_SIZE = 0x13`) потребуют проверки. |
