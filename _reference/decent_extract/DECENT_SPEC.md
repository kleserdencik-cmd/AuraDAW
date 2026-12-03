# Спецификация чтения формата Decent Sampler (`.dspreset`, `.dslibrary`, `.dsbundle`)

Документ составлен строго по реализации чтения в `DecentSamplerDetector`, `DecentSamplerTag`, `DecentSamplerUiState` и используемых ими компонентов (`NoteParser`, `StreamUtils`, `MathUtils`, `AbstractDetector`, `AbstractFileSampleData`, `WavFileSampleData`, `AiffFileSampleData`).

---

## 1. Контейнеры и обработка файлов

`DecentSamplerDetector` (наследуется от `AbstractDetector<DecentSamplerDetectorUI>`) регистрирует два расширения пресетов/библиотек и одно расширение пакетной папки:
- **`.dspreset`** (`ENDING_DSPRESET`) — одиночный XML-файл пресета (`processPresetFile`).
- **`.dslibrary`** (`ENDING_DSLIBRARY`) — ZIP-контейнер (`java.util.zip.ZipFile`), содержащий один или несколько `.dspreset` и файлы сэмплов/ресурсов (`processLibraryFile`).
- **`.dsbundle`** (`ENDING_DSBUNDLE`) — пакетная папка (`isPackageFolder(folderName)` проверяет суффикс `.dsbundle` без учёта регистра). Обрабатывается как директория с `.dspreset`, но при вычислении `subPath` для выходного пути в `AbstractDetector.removePackageFolders` имя `.dsbundle`-папки вырезается (при этом её имя всё равно участвует в определении метаданных/тегов).

### 1.1. Структура `.dslibrary` и обработка множественных `.dspreset`
- В `processLibraryFile` открывается `ZipFile` и перебираются все `ZipEntry` (`Collections.list(zipFile.entries())`).
- Игнорируются каталоги (`entry.isDirectory()`) и записи, имя которых в нижнем регистре (`Locale.ROOT`) не оканчивается на `.dspreset`.
- Если внутри `.dslibrary` несколько `.dspreset`, **каждый** `.dspreset` преобразуется в отдельный `IMultisampleSource` (или в несколько `IMultisampleSource`, если включена опция `isMultisamplePerGroup()`).
- Перед разбором каждого `.dspreset` в `parseMetadataFile(...)` сбрасывается состояние предыдущего пресета: `currentGroupElement = null`, `currentSampleElement = null`, `unsupportedPlayback.clear()`, `tagGains.clear()`, `disabledTags.clear()`, `exclusiveGroups.clear()`.
- Имя пресета (`presetName`) берётся через `FileUtils.getNameWithoutType(presetFile)` из имени `.dspreset` (без расширения).
- `basePath` для пресета в ZIP — это `new File(entry.getName()).getParent()` (относительный каталог пресета внутри архива, либо `""`, если `.dspreset` лежит в корне архива).

### 1.2. Поиск сэмплов и графических ресурсов (ZIP vs файловая система)
В `createSampleZone(basePath, libraryFile, sampleElement)`:
1. Читается обязательный атрибут `path` элемента `<sample>` (при отсутствии логируется `IDS_NOTIFY_ERR_BAD_METADATA_FILE`: `"Missing Path attribute"`, зона пропускается).
2. Обратные слэши заменяются на прямые: `sampleName.replace('\\', '/')`, затем формируется `new File(basePath, ...)`.
3. **На файловой системе** (`libraryFile == null`, для `.dspreset` и `.dsbundle`):
   - Вызывается `AbstractDetector.createSampleData(sampleFile, this.notifier)`.
   - Поиск выполняется напрямую по пути `sampleFile` относительно `file.getParent()` (если файл отсутствует, `FileNotFoundException`).
   - В `AbstractDetector.loadSampleData(File, INotifier)` поддерживаются WAV, AIFF/AIF, а также общие ветки (CAF, NCW, Ogg-in-WAV, OGG, FLAC через SPI), хотя сам `DecentSamplerDetector` не содержит формат-специфичной обработки Ogg/Flac/Caf.
4. **Внутри `.dslibrary`** (`libraryFile != null`):
   - Вызывается `this.createSampleData(libraryFile, sampleFile)` -> `AbstractDetector.loadSampleData(zipFile, sampleFile)`.
   - Поддерживаемые расширения внутри ZIP в `AbstractDetector.loadSampleData`: `.wav` (`WavFileSampleData`), `.aiff`/`.aif` (`AiffFileSampleData`), `.caf` (`CafFileSampleData`).
   - В `AbstractFileSampleData.getHarmonizedZipEntry(ZipFile)` путь `zipEntryFile.getPath()` нормализуется (`replace('\\', '/')`), удаляется ведущий `/`, после чего выполняется точный поиск `zf.getEntry(path)` (чувствительный к регистру в `ZipFile`).
5. **Изображения и прочие ресурсы (`bgImage`, `customSkinImage`, `irFile`)**:
   - Изображения интерфейса (`<ui>` / `<tab>` / скины контролов) **не загружаются и не разыскиваются** ни в `.dslibrary`, ни на ФС.
   - Атрибут `FX_IR_FILE` (`irFile` для convolution-эффекта) поддерживается в `DecentSamplerUiState` только на уровне копирования текстового значения в атрибут `<effect irFile="..."/>`, но сам импульсный WAV-файл не читается (convolution-эффект помечается как неподдерживаемый).

### 1.3. Чтение и предобработка XML `.dspreset`
В `readPresetContent` -> `fixInvalidXML`:
1. Поток декодируется как UTF-8 через `StreamUtils.readUtf8(input)`, который автоматически удаляет UTF-8 BOM (`\uFEFF`).
2. **Обрезка префикса до `<?xml`**: если `content.indexOf("<?xml") > 0`, всё перед `<?xml` отбрасывается (часто в ручных пресетах перед декларацией есть комментарии).
3. **Удаление дублирующихся атрибутов (`removeDuplicateAttributes`)**:
   - Регулярные выражения `START_TAG_PATTERN` и `ATTRIBUTE_PATTERN` находят все открывающие/пустые теги с атрибутами.
   - Сохраняется **первое** вхождение каждого атрибута (имитация поведения XML-парсера JUCE в Decent Sampler), последующие дубликаты вырезаются.
   - Если значение дубликата отличается от первого, и атрибут используется парсером (`DecentSamplerTag.getAttributes(elementName)` содержит его) либо включено `logUnsupportedAttributes()`, логируется `IDS_DS_DUPLICATE_ATTRIBUTE_IGNORED`.
   - Переносы строк перед удалёнными атрибутами сохраняются, чтобы номера строк в `SAXParseException` (`IDS_NOTIFY_ERR_COULD_NOT_PARSE_XML`) оставались точными.
4. Далее строка парсится в DOM через `XMLUtils.parseDocument(new InputSource(new StringReader(content)))`.

---

## 2. Полная структура `<DecentSampler>` XML

Корневой элемент обязан иметь имя `DecentSampler` (`DecentSamplerTag.DECENTSAMPLER`), допустимые атрибуты: `minVersion`, `_dsProductId`.
Ожидаемые дочерние теги верхнего уровня (`TOP_LEVEL_TAGS`): `effects`, `ui`, `groups`, `modulators`, `tags` (элементы `midi`, `buses`, `arpeggiator`, `noteSequences` также проверяются в `checkPlaybackSupport`, но не входят в `TOP_LEVEL_TAGS`). Элемент `<groups>` обязателен (при отсутствии — ошибка `"Missing Groups tag"`).

Порядок фаз в `parseMetadataFile(...)`:
1. `DecentSamplerUiState.apply(topElement, this.unsupportedPlayback)` — модифицирует XML DOM значениями UI-контролов.
2. `this.readTags(topElement)` — считывает `<tags>`.
3. `this.readExclusiveGroups(groupsElement)` — вычисляет mutual choke groups.
4. `this.checkPlaybackSupport(topElement)` — собирает предупреждения о неподдерживаемых эффектах, фильтрах > 1, MIDI CC, `buses`, `arpeggiator`, `noteSequences`.
5. `this.parseGroups(...)` — считывает глобальные параметры, группы и `<sample>`-зоны; удаляет пустые группы (`group.getSampleZones().isEmpty()`).
6. `parsePolyphony(topElement, groupsElement)` — извлекает полифонию из `<tags>`.
7. Создаёт `IMultisampleSource` (один на пресет, либо по одному на каждую непустую группу при `isMultisamplePerGroup() && groups.size() > 1` с именем `presetName + " - " + group.getName()`).
8. `parseEffects(topElement, multisampleSource)` — применяет глобальный фильтр из `<DecentSampler><effects>`.

### 2.1. `<tags>` и `<tag>`
- `<tags>` содержит дочерние `<tag name="..." polyphony="..." volume="..." enabled="...">`.
- `readTags` сохраняет для каждого `name.trim()`:
  - `tagGains`: `parseVolume(tagElement, "volume")` (значение в dB с суффиксом `"dB"` или линейный коэффициент через `MathUtils.valueToDb(...)`, по умолчанию `0`).
  - `disabledTags`: если `DecentSamplerUiState.isFalse(enabled)` (`"false"`, `"0"`, `"0.0"`), тег помечается отключённым.
- `parsePolyphony`: собирает множество имён тегов из атрибута `tags` у `<groups>` и каждого `<group>`. Находит минимальное положительное значение `polyphony` среди этих тегов в `<tags>` и вызывает `multisampleSource.setPolyphony(polyphony)` (0 = без ограничения).

### 2.2. `<groups>` и `<group>`
Поддерживаемые атрибуты `<groups>` (`ATTRIBUTES.get("groups")`):
- Громкость/панорама/тюнинг: `globalVolume`, `volume`, `globalPan`, `pan`, `globalTuning`, `tuning`.
- Наследуемые параметры зон/огибающих/петель/последовательностей/выходов: `pitchKeyTrack`, `ampVelTrack`, `ampEnvEnabled`, `silencedByTags`, `silencingMode`, `silencingDecay`, `rootNote`, `loNote`, `hiNote`, `loVel`, `hiVel`, `start`, `end`, `loopStart`, `loopEnd`, `loopCrossfade`, `loopEnabled`, `attack`, `attackCurve`, `decay`, `decayCurve`, `sustain`, `release`, `releaseCurve`, `trigger`, `seqMode`, `seqPosition`, `tags`, `output1Target`..`output8Target`, `output1Volume`..`output8Volume`.

Поддерживаемые атрибуты `<group>` (`ATTRIBUTES.get("group")`):
- Все наследуемые атрибуты `<groups>` (кроме `globalTuning`/`globalVolume`/`globalPan`), плюс `name`, `enabled`, `groupTuning`, `groupVolume`, `groupPan`.
- Ожидаемый тег внутри `<group>` по `GROUP_TAGS`: `sample` (при этом `<effects>` внутри `<group>` также читается парсером!).

Правила вычисления групповых и глобальных параметров:
- **Пропуск отключённых групп (`isGroupSkipped`)**: если `isMultisamplePerGroup()` выключено, группа пропускается при `isFalse(enabled)` или наличии любого отключённого тега из `disabledTags` в атрибуте `tags` у `<groups>` или `<group>`. При включённом `isMultisamplePerGroup()` отключённые группы **тоже конвертируются**.
- **Имя группы**: `group.name`, если пустое — `"Group " + groupCounter`.
- **Глобальная громкость**: `globalVolume` побеждает `volume` (`hasAttribute("globalVolume") ? "globalVolume" : "volume"`), плюс сумма включённых `gain`-эффектов на уровне `<DecentSampler>`.
- **Групповая громкость (`groupVolumeOffset`)**: `groupVolume` побеждает `volume`, плюс сумма включённых `gain`-эффектов на уровне `<group>`.
- **Панорама**: `globalPan / 100.0` + `groupPan / 100.0` (значения Decent Sampler в `[-100..100]` масштабируются в `[-1.0..1.0]`).
- **Тюнинг**: `globalTuning + groupTuning` (в полутонах).
- Групповые `groupVolumeOffset`, `groupPanningOffset`, `groupTuningOffset` сохраняются в `IGroup` **и** дополнительно «расплющиваются» (flattened) в каждую зону `ISampleZone`.

### 2.3. `<sample>` и наследование атрибутов
Поддерживаемые атрибуты `<sample>` (`ATTRIBUTES.get("sample")`):
- `name`, `path`, `rootNote`, `loNote`, `hiNote`, `loVel`, `hiVel`, `start`, `end`, `tuning`, `volume`, `pan`, `pitchKeyTrack`, `ampVelTrack`, `ampEnvEnabled`, `silencedByTags`, `silencingMode`, `silencingDecay`, `tags`, `trigger`, `loopStart`, `loopEnd`, `loopCrossfade`, `loopEnabled`, `attack`, `attackCurve`, `decay`, `decayCurve`, `sustain`, `release`, `releaseCurve`, `seqMode`, `seqPosition`, `output1Target`..`output8Target`, `output1Volume`..`output8Volume`.
- Иерархия поиска атрибута в `getAttribute(key)`: `<sample>` -> `<group>` -> `<groups>` (первое не-blank значение).
- **Пропуск сэмпла (`isSampleSkipped`)**: пропускается, если `!isMultisamplePerGroup()` и у `<sample>` в `tags` есть отключённый тег.
- **Имя зоны**: всегда берётся из имени файла (`FileUtils.getNameWithoutType(sampleFile)`), даже если задан атрибут `name` на `<sample>`.
- **Громкость зоны**: `groupVolumeOffset + parseVolume(sampleElement, "volume") + getTagGain() + getOutputGain()`.
  - `getTagGain()` суммирует `tagGains` для всех тегов, указанных на `<groups>`, `<group>` и `<sample>` (объединение множеств без дублирования одного тега).
  - `getOutputGain()` проверяет `output1`..`output8`: по умолчанию `output1Target = "MAIN_OUTPUT"`, `output2..8Target = "NO_OUTPUT"`, `outputNVolume = 1`. Линейные уровни всех выходов с target=`"MAIN_OUTPUT"` суммируются (`level += max(0, outputLevel)`) и переводятся в dB (`MathUtils.valueToDb(level)`). Если хотя бы один выход направлен не в `MAIN_OUTPUT` и не в `NO_OUTPUT` при `outputLevel > 0`, фиксируется `IDS_DS_FEATURE_OUTPUTS`. Если `MAIN_OUTPUT` вообще не выбран, возвращается `0` dB (сэмпл остаётся слышимым).
- **Панорама зоны**: `Math.clamp(groupPanningOffset + pan / 100.0, -1, 1)`.
- **Тюнинг зоны**: `tuningOffset + tuning` (в полутонах).

### 2.4. `<effects>` (фильтры, `gain`, прочие эффекты)
- Обрабатываются `<effects>` на уровне `<DecentSampler>` (через `parseEffects` -> `multisampleSource.setGlobalFilter(...)` и `parseGainEffects(topElement)`) и на уровне `<group>` (через `parseFilterEffect(topElement, groupElement)` -> `sampleZone.setFilter(...)` и `parseGainEffects(groupElement)`).
- **Эффект `gain`** (`type="gain"`, если не `enabled="false"`):
  - Если `levelUnit="linear"`, значение `level` переводится в dB через `parseVolume` (`MathUtils.valueToDb`), иначе читается напрямую в dB (default `0`). Сумма всех `gain`-эффектов цепочки добавляется к громкости.
- **Фильтры** (`FILTER_TYPE_MAP` / `FILTER_POLES_MAP`):
  - `lowpass_4pl` -> `FilterType.LOW_PASS`, `4` полюса
  - `lowpass` -> `FilterType.LOW_PASS`, `2` полюса
  - `lowpass_1pl` -> `FilterType.LOW_PASS`, `1` полюс
  - `highpass` -> `FilterType.HIGH_PASS`, `2` полюса
  - `bandpass` -> `FilterType.BAND_PASS`, `2` полюса
  - `peak` -> `FilterType.BAND_PASS`, `2` полюса
  - `notch` -> `FilterType.BAND_REJECTION`, `2` полюса
  - Атрибуты: `frequency` (default `IFilter.MAX_FREQUENCY = 20000`), `resonance` (default `0.7`), нормализуется как `Math.clamp((resonance - 0.7) / 4.3, 0, 1)`.
  - Берётся только **первый** включённый фильтр в цепочке `<effects>`; если в одной цепочке более 1 включённого фильтра, логируется `IDS_DS_FEATURE_FILTER_CHAIN`.
- **Прочие эффекты (`reverb`, `delay`, `chorus`, `convolution`, `pitch_shift` и др.)**:
  - Конвертируются не напрямую, а проверяются в `checkPlaybackSupport` через `isAudible(effectElement, type)`:
    - Для `pitch_shift`: если `pitchShift == 0`, считается не слышимым.
    - Для остальных: считается слышимым, если `wetLevel > 0` (причём у `reverb` default `wetLevel = 0`, у остальных `1`) **и** `mix > 0` (default `1`).
    - Для слышимых эффектов логируется `IDS_DS_FEATURE_EFFECT` с типом эффекта.

### 2.5. `<modulators>` (`<envelope>`, `<lfo>`) и `<midi>`
Поддерживаются модуляторы верхнего уровня (`<DecentSampler><modulators>`), определяющие назначение по дочернему `<binding parameter="..."/>`:
1. **Огибающая фильтра (`FX_FILTER_FREQUENCY`)**:
   - Первый `<envelope>` в `<modulators>`, чей `<binding parameter="FX_FILTER_FREQUENCY"/>`, привязывается к `filter.getCutoffEnvelopeModulator()`.
   - Глубина `modAmount` (default `1.0`). Кривые `attackCurve`/`decayCurve`/`releaseCurve` по умолчанию `0` (`/ 100.0`).
2. **Огибающая высоты тона (`GROUP_TUNING`)**:
   - Первый `<envelope>` в `<modulators>`, чей `<binding parameter="GROUP_TUNING"/>`, привязывается к `sampleZone.getPitchEnvelopeModulator()` всех зон группы (`modAmount` default `1.0`).
3. **Pitch LFO / Vibrato (`GROUP_TUNING` или `GLOBAL_TUNING`)**:
   - `range = max(|translationOutputMin (def 0)|, |translationOutputMax (def 1)|)` (в полутонах).
   - `scale = range * 100.0 / IEnvelope.MAX_ENVELOPE_DEPTH` (`12000` центов).
   - `depth = modAmount * scale` (зажимается в `[-1, 1]`).
   - Поддерживает управление глубиной через Mod Wheel (см. ниже).
4. **Filter Cutoff LFO (`FX_FILTER_FREQUENCY`)**:
   - `range = max(|translationOutputMin (def 0)|, |translationOutputMax (def 1)|)` (в Гц), `swing = modAmount * range`.
   - Пересчёт линейного качания в октавную глубину (`toCutoffDepth`):
     `ratio = swing / cutoff`, `octaves = log2(ratio + sqrt(ratio^2 + 1))`, `depth = min(octaves * 1200 / 12000, 1.0)`.
   - Поддерживает Mod Wheel.
5. **Amplitude LFO / Tremolo (`AMP_VOLUME`)**:
   - `toVolumeDepth(modAmount)`: для `modAmount <= 0` -> `0`; для `modAmount >= 1` -> `1.0`; иначе `min(-20 * log10(1 - modAmount), 96) / 96` (`ILfoModulator.MAX_VOLUME_DEPTH = 96` dB).
   - Поддерживает Mod Wheel.
6. **Параметры LFO (`parseLfo`)**:
   - `shape`: `"square"` -> `LfoWaveform.SQUARE`, `"saw"` -> `LfoWaveform.SAWTOOTH_UP`, остальные (включая `"sine"`, `"triangle"`, пустое) -> `LfoWaveform.SINE`.
   - `frequency`: считывается **только** если `frequencyFormat` пуст или равен `"hz"` (tempo-синхронизированные значения игнорируются).
   - `delayTime`: `lfo.setDelay(...)`.
7. **MIDI CC и Mod Wheel (`<midi>`)**:
   - В `getModWheelLfoBindings` ищутся `<cc number="1">` с `<binding type="modulator" parameter="MOD_AMOUNT">`.
   - Целевой модулятор сопоставляется через `isBindingTarget`: сначала по непустому `modulatorTags` (сравнение с `tags` модулятора), иначе по `modulatorIndex` (или `position`) как 0-based индексу среди дочерних элементов `<modulators>`.
   - Максимальное значение `translationOutputMax` (default `1`) переводится в глубину Mod Wheel: `modWheelDepth = amountAtMax - baseDepth`.
   - Если общее число `<binding>` внутри `<midi>` больше числа распознанных Mod Wheel LFO биндингов, логируется `IDS_DS_FEATURE_MIDI`.

---

## 3. `<ui>` и `DecentSamplerUiState`

В Decent Sampler сохранённые значения элементов интерфейса применяются к параметрам при загрузке пресета. `DecentSamplerUiState.apply(topElement, unsupported)` проходит по всем элементам внутри `<ui>` (`ui.getElementsByTagName("*")`), отбирая теги из `CONTROLS`:
- `control` (используется и для слайдеров, и для кастомных контролов), `labeled-knob`, `menu`, `button`.

### 3.1. Извлечение значения контрола (`applyControl`)
- Читаются `minValue` (default `0`), `maxValue` (default `1`), `value` (default `0`).
- Для **`menu`**: ищутся прямые дочерние `<option>`; индекс = `(int) value - 1` (1-based; при `0` или выходе за границы не применяется ничего). Биндинги берутся из выбранного `<option>`.
- Для **`button`**: ищутся прямые дочерние `<state>`; индекс = `(int) value` (0-based). Биндинги берутся из выбранного `<state>`.
- Для **`control` / `labeled-knob`**: если `max >= min`, значение зажимается `Math.clamp(value, min, max)`. Биндинги берутся непосредственно из самого элемента контрола.
- Каждый дочерний `<binding>` пропускается, если `isFalse(enabled)` или `isFalse(triggerOnLoad)` (`"false"`, `"0"`, `"0.0"`).

### 3.2. Режимы трансляции значения (`translate`)
1. `translation="fixed_value"` -> возвращается строка из `translationValue` без числовых вычислений.
2. `input = value * factor` (`factor` по умолчанию `1`).
3. `translation="table"` -> кусочно-линейная интерполяция по `translationTable` (`"x0,y0;x1,y1;..."`, минимум 2 пары, строго монотонно возрастающие `x`; вне диапазона зажимается к `y[0]` и `y[n-1]`).
4. `translation=""` или `"linear"`:
   - Если отсутствуют `translationOutputMin`, `translationOutputMax` и `translationReversed` не `true`, передаётся `Double.toString(input)`.
   - Иначе требуется `max > min`: `position = Math.clamp((input - min) / (max - min), 0, 1)`; при `translationReversed="true"` `position = 1 - position`; результат `outputMin + position * (outputMax - outputMin)` (где `outputMin`/`outputMax` по умолчанию `min`/`max`).
5. Любой другой `translation` вызывает `IllegalArgumentException` -> логируется `IDS_DS_FEATURE_CONTROL`.

### 3.3. Маппинг `<binding>` по `type`, `level` и `parameter` (`applyBinding`)

| `type` | `level` | Поддерживаемые `parameter` | Целевые XML-элементы и запись атрибута |
|---|---|---|---|
| `amp` или `general` | `tag` | `AMP_VOLUME` / `TAG_VOLUME` -> `volume`; `ENABLED` / `TAG_ENABLED` -> `enabled`; `TAG_POLYPHONY` -> `polyphony` | `<tag>` с именем из `identifier` (или `tags`); если тега или `<tags>` ещё нет в DOM, они создаются динамически! |
| `amp` или `general` | `instrument` или `group` | `AMP_VOLUME` -> `globalVolume` / `groupVolume`; `PAN` -> `globalPan` / `groupPan`; `OUTPUT_(\d+)_(VOLUME\|TARGET)` -> `outputNVolume` / `outputNTarget`; таблица `AMP_PARAMETERS`: `ENV_ATTACK`, `ENV_DECAY`, `ENV_SUSTAIN`, `ENV_RELEASE`, `ENV_ATTACK_CURVE`, `ENV_DECAY_CURVE`, `ENV_RELEASE_CURVE`, `GLOBAL_TUNING`, `GROUP_TUNING`, `PITCH_KEY_TRACK`, `AMP_VEL_TRACK`, `ENABLED`, `AMP_ENV_ENABLED`, `SILENCING_MODE`, `SILENCING_DECAY` | При `instrument` — элемент `<groups>`; при `group` — `<group>`, выбранные по `groupTags`/`tags` или по 0-based `groupIndex`/`position` (default `0`). |
| `effect` | `instrument` или `group` | `ENABLED` -> `enabled`; `FX_FILTER_FREQUENCY` -> `frequency`; `FX_FILTER_RESONANCE` -> `resonance`; `FX_MIX` -> `mix`; `FX_WET_LEVEL` / `FX_REVERB_WET_LEVEL` -> `wetLevel`; `FX_IR_FILE` -> `irFile`; `FX_PITCH_SHIFT` -> `pitchShift`; `LEVEL` -> `level` (плюс принудительно выставляет `levelUnit="linear"`) | `<effect>` внутри `<effects>` корневого `<DecentSampler>` (`instrument`) или выбранных `<group>` (`group`, по `groupTags`/`groupIndex`), далее отбор эффектов по `effectTags`/`tags` или `effectIndex`/`position`. Неизвестные `parameter` эффектов (напр. delay/chorus) возвращают `true` (их обрабатывает `checkPlaybackSupport`). |
| `modulator` | (любой) | `MOD_AMOUNT` -> `modAmount`; `FREQUENCY` -> `frequency` | Дочерние элементы `<modulators>`, отбор по `modulatorTags`/`tags` или 0-based `position` (см. quirk в матрице: `modulatorIndex` тут не проверяется!). |

Типизация записываемого в DOM значения:
- **Boolean** (`BOOLEAN_ATTRIBUTES`: `enabled`, `ampEnvEnabled`): `"true"` / `"false"` (истина, если не `isFalse(value)` и (`"true"` или конечное число `!= 0`)).
- **Text** (`TEXT_ATTRIBUTES`: `irFile`, `silencingMode`, а также любые `*Target`): записывается как текст без изменений.
- **Integer** (`polyphony`): `Long.toString(Math.round(finite(value)))`.
- **Float / Double** (все прочие: громкость, панорама, огибающие, тюнинг, частота, резонанс, `modAmount`, `pitchKeyTrack`, `ampVelTrack`, `silencingDecay`): `Double.toString(finite(value))`.
- Если целевых элементов по индексу/тегам не найдено (`targets.isEmpty()`), `applyBinding` возвращает `true` (без предупреждения).

---

## 4. Механики воспроизведения: Round Robin, Choke-теги, Range, Loops, Envelopes

### 4.1. Round Robin (`seqMode`, `seqPosition`, `seqLength`)
- Атрибут `seqMode` (наследуется `<sample>` -> `<group>` -> `<groups>`):
  - `always` (или отсутствие/неизвестное значение) -> `PlayLogic.ALWAYS`
  - `round_robin` -> `PlayLogic.ROUND_ROBIN`
  - `random` или `true_random` -> `PlayLogic.RANDOM`
- Атрибут `seqPosition`: считывается только если `seqMode` задан и не равен `always`; при `seqPosition >= 1` записывается в `sampleZone.setSequencePosition(seqPosition)`.
- `seqLength` объявлен как константа в `DecentSamplerTag.SEQ_LENGTH`, но не входит в `ATTRIBUTES` и не используется в логике чтения `DecentSamplerDetector`.

### 4.2. Choke-группы (`silencedByTags`, `silencingMode`, `silencingDecay`, `tags`) и Keyswitches
- В `readExclusiveGroups`: для каждого не-пропущенного сэмпла объединяются теги из `tags` элементов `<groups>`, `<group>`, `<sample>`, и считываются `silencedByTags` (наследуется `<sample>` -> `<group>` -> `<groups>`).
- Поскольку целевая модель `ISampleZone.setExclusiveGroup(int)` поддерживает только **взаимные** (mutual) группы глушения, тег `T` превращается в эксклюзивную группу (нумерация `1, 2, ...` в порядке обхода) **только при соблюдении условий**:
  1. У сэмпла ровно один тег в `silencedByTags` (`silencedBy.size() == 1`).
  2. Каждый сэмпл, который несёт тег `T`, имеет `silencedByTags = T`.
  3. Каждый сэмпл, у которого `silencedByTags = T`, сам несёт тег `T`.
- При невыполнении (невзаимное глушение или несколько тегов в `silencedByTags`) логируется `IDS_DS_FEATURE_SILENCING`.
- Если `silencingMode` не пуст и не `"fast"`, или `silencingDecay` не пуст и не `isFalse(...)`, логируется `IDS_DS_FEATURE_SILENCING_FADE` (поддерживается только мгновенная остановка).
- **Keyswitches**: явная обработка клавишных переключателей в `DecentSamplerDetector` отсутствует; альтернативные артикуляции/киты в разных `<group>` переключаются либо через начальное состояние UI (`DecentSamplerUiState`), либо извлекаются все вместе при включении опции `isMultisamplePerGroup()`.

### 4.3. Диапазоны клавиш и velocity, парсинг нот (`NoteParser`)
- `rootNote` (default `-1`), `loNote` (default `0`), `hiNote` (default `127`) парсятся через `NoteParser.parseNote(...)`.
- **`NoteParser`**:
  - Таблица `KEY_MAP` для MIDI `0..127`, где **Middle C = C3 (= 60)** (формула октавы: `note / 12 - 2`, т.е. диапазон от `C-2` (0) до `G8` (127)).
  - Поддерживаемые представления:
    - Латинские диезы `C`, `C#`, ..., `B`; немецкая нотация `H` вместо `B`.
    - Латинские/немецкие бемоли в `KEY_MAP` (`Db`, `Eb`, `Gb`, `Ab`, `Bb`), **но** см. нюанс в матрице ограничений!
    - Числа MIDI `"0".."127"` и трёхзначные с ведущими нулями `"000".."099"`.
  - Если `rootNote` не задан (`-1`), `WavFileSampleData.addZoneData` / `AiffFileSampleData.addZoneData` берут корневую ноту (и дробный detune в `[-0.5..0.5]` полутона) из `smpl` / `INST` чанка аудиофайла.
- **Диапазон velocity**: `loVel`, `hiVel` читаются как `double` с приведением к `int` (default `-1`). Значения записываются в зону только при условии `velLow > 0` / `velHigh > 0` (дефолты `DefaultSampleZone`: `1..127`).
- **Позиции сэмпла**: `start` (default `0`), `end` (default `-1`). После чтения `audioMetadata` (`lastFrame = numberOfSamples - 1`), `stop` выставляется в `stop < 0 ? lastFrame : Math.min(stop, lastFrame)` (индексы включительные).
- **Ключевой трекинг и триггер**: `pitchKeyTrack` (default `1`), `ampVelTrack` (default `1`), `trigger` -> `TriggerType.valueOf(...)` (`ATTACK`, `RELEASE`, `FIRST`, `LEGATO`; по умолчанию `ATTACK`).

### 4.4. Петли (Loops) и One-Shot
- **One-Shot**: определяется атрибутом `ampEnvEnabled` (наследуется `<sample>` -> `<group>` -> `<groups>`): `isOneShot = DecentSamplerUiState.isFalse(ampEnvEnabled)`. Если `ampEnvEnabled` отсутствует — `isOneShot = false`.
- **Петли**:
  - `loopStart` (default `-1`), `loopEnd` (default `-1`), `loopCrossfade` (default `0`), `loopEnabled`.
  - Если `isFalse(loopEnabled)` — петли полностью отключены, и при вызове `sampleData.addZoneData(sampleZone, ..., !isLoopDisabled)` игнорируются даже петли из WAV `smpl` / AIFF `INST` чанков.
  - Если петля не выключена и задан хотя бы один из `loopStart >= 0`, `loopEnd >= 0`, `loopCrossfade > 0`, либо `isTrue(loopEnabled)` (`"true"` / `"1"`):
    - Используются границы из XML, а при их отсутствии — из первой встроенной петли аудиофайла (или `0..lastFrame`), с ограничением `end <= lastFrame`; тип петли наследуется от встроенной петли (по умолчанию `LoopType.FORWARDS`).
    - При `loop.getStart() < loop.getEnd()` создаётся `DefaultSampleLoop` с `crossfadeInSamples = loopCrossfade` (если `loopCrossfade > 0`, логируется `IDS_DS_FEATURE_LOOP_CROSSFADE`); при `start >= end` петля отбрасывается и логируется `IDS_DS_FEATURE_INVALID_LOOP`.

### 4.5. Огибающие (`convertVolumeEnvelope` и `convertEnvelope`)
- Для амплитудной огибающей (`convertVolumeEnvelope`):
  - Если не задан ни один из атрибутов `attack`, `decay`, `sustain`, `release`, `attackCurve`, `decayCurve`, `releaseCurve`, огибающая остаётся unset (чтобы применялась дефолтная огибающая категории).
  - Иначе времена/уровень читаются с default `-1`, а кривые делятся на `100.0` с дефолтами Decent Sampler: `attackCurve = -100` (`-1.0`, логарифмическая), `decayCurve = 100` (`+1.0`, экспоненциальная), `releaseCurve = 100` (`+1.0`, экспоненциальная).
- Для модуляторных огибающих фильтра/питча (`convertEnvelope`): кривые по умолчанию `0` (линейные), делятся на `100.0`.

---

## 5. Матрица ограничений и edge cases

| Категория / Фича | Статус | Детали реализации и edge cases в `DecentSamplerDetector` / `DecentSamplerUiState` / `NoteParser` |
|---|---|---|
| Архив `.dslibrary` и папка `.dsbundle` | Точно | Читаются все `.dspreset` внутри ZIP-архива со сбросом состояния между пресетами; `.dsbundle` отрезается из выходного `subPath`. |
| Аудио внутри `.dslibrary` | Ограничено | `AbstractDetector.loadSampleData(ZipFile, File)` поддерживает только `.wav`, `.aiff`/`.aif`, `.caf` (в `decent_extract` оставлены WAV и AIFF); OGG/FLAC внутри ZIP не декодируются. Поиск в ZIP чувствителен к регистру (убирается только ведущий `/` и `\` заменяется на `/`). |
| Аудио на ФС (`.dspreset`) | Ограничено | `DecentSamplerDetector` передаёт `new File(basePath, path)` без рекурсивного поиска `findSampleFile`; путь с обратными слэшами нормализуется (`\` -> `/`), но регистр имени на case-sensitive ФС должен совпадать. |
| Битый XML в ручных пресетах | Точно | Удаляются комментарии/текст до `<?xml`; удаляются повторяющиеся атрибуты на одном теге с сохранением **первого** значения (поведение JUCE) и сохранением переносов строк для точных номеров строк в ошибках; удаляется UTF-8 BOM. |
| Состояние UI (`<ui>`) | Приблизительно / Ограничено | Применяются `control`, `labeled-knob`, `menu` (1-based `option`), `button` (0-based `state`) с `translation` (`linear`, `table`, `fixed_value`, `factor`, `translationReversed`, `translationOutputMin/Max`). Не поддерживаются прочие режимы трансляции, динамические/скриптовые изменения во время игры и изображения/скины UI. |
| **Quirk**: `modulatorIndex` в UI vs MIDI | Баг / Ограничение | `DecentSamplerDetector.isBindingTarget` для MIDI CC1 проверяет `modulatorIndex` или `position`, тогда как `DecentSamplerUiState.applyBinding` для `type="modulator"` передаёт в `select(...)` только `BINDING_POSITION` (игнорируя `modulatorIndex` — при отсутствии `modulatorTags` и `position` обновится модулятор с индексом `0`). |
| **Quirk**: `NoteParser.parseNote` с бемолями | Баг / Ограничение | `KEY_MAP` содержит ключи с маленькой `b` (`Db3`, `Eb3`, `Bb3`), а `parseNote` делает `noteValue.toUpperCase(Locale.US)` -> `"DB3"`, из-за чего бемольные строковые ноты возвращают `-1` (работают диезы `C#3`, натуральные ноты `C3`, немецкие `H3` и числа `60`/`060`). |
| **Quirk**: `loVel="0"` и имя `<sample name="...">` | Ограничение | `convertSampleZone` ставит `velocityLow`/`velocityHigh` только при `> 0`, поэтому `loVel="0"` игнорируется (остаётся default `1`). Имя `<sample name="...">` разрешено в `ATTRIBUTES`, но имя зоны всегда берётся из имени файла сэмпла. |
| **Quirk**: Перезапись группового фильтра глобальным | Ограничение | В `parseMetadataFile` сначала вызывается `parseGroups` (ставит фильтр группы в `sampleZone.setFilter`), а затем `parseEffects` вызывает `multisampleSource.setGlobalFilter(...)`, который перезаписывает фильтр **всех** зон, если на верхнем уровне `<DecentSampler>` есть включённый фильтр. |
| Цепочки фильтров и эффекты | Ограничено | Из `<effects>` берётся только первый включённый фильтр и сумма `gain`-эффектов. Второй+ фильтр вызывает `IDS_DS_FEATURE_FILTER_CHAIN`. Слышимые `reverb`, `delay`, `chorus`, `convolution`, `pitch_shift` (`!= 0`) и др. не конвертируются и логируются (`IDS_DS_FEATURE_EFFECT`). |
| Многоканальные выходы (`output1`..`output8`) | Ограничено | Конвертируются и суммируются только выходы на `MAIN_OUTPUT`. Если заданы другие ненулевые выходы (`!= NO_OUTPUT`), логируется `IDS_DS_FEATURE_OUTPUTS`. |
| Round Robin и `seqLength` | Ограничено | `seqMode` (`always`, `round_robin`, `random`, `true_random`) и `seqPosition` (>= 1) конвертируются; `seqLength` объявлен в `DecentSamplerTag`, но не входит в `ATTRIBUTES` и игнорируется при чтении. |
| Silencing tags / Choke groups | Ограничено | Конвертируются в `exclusiveGroup` только **строго взаимные** одиночные теги с `silencingMode="fast"` (или пустым) и без `silencingDecay`. Несимметричное глушение, множественные теги в `silencedByTags` и fade-out глушение логируются как неподдерживаемые. |
| Модуляторы и MIDI CC | Ограничено | Конвертируются только `<envelope>` -> `FX_FILTER_FREQUENCY` / `GROUP_TUNING` и `<lfo>` -> `GROUP_TUNING` / `GLOBAL_TUNING` / `FX_FILTER_FREQUENCY` / `AMP_VOLUME` (только при `frequencyFormat=""` или `"hz"`), плюс CC #1 (Mod Wheel) -> `MOD_AMOUNT` этих LFO. Прочие MIDI CC, кроссфейды по CC, `buses`, `arpeggiator`, `noteSequences`, `triangle`/tempo-synced LFO не поддерживаются. |
| Альтернативные киты / отключённые группы | Точно (опционально) | По умолчанию отключённые группы (`enabled="false"`) и отключённые теги пропускаются; при опции `isMultisamplePerGroup()` каждая группа (включая отключённые) выгружается как отдельный `IMultisampleSource`, а пресеты без единой сыгранной зоны логируются (`IDS_DS_EMPTY_PRESET`). |
