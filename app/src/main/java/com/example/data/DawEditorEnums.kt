package com.example.data

/**
 * Clean editor enums for Piano Roll, Compact Pattern Generator, and Step Sequencer.
 */

enum class NoteColorMode(val label: String) {
    REGION("Регион"),
    VELOCITY("Velocity"),
    MIDI_CHANNEL("MIDI-канал");

    companion object {
        fun fromName(name: String?): NoteColorMode =
            entries.firstOrNull { it.name == name } ?: VELOCITY
    }
}

enum class PianoRollToolMode(val label: String) {
    TRIM("Обрезка"),
    PENCIL("Карандаш"),
    BRUSH("Кисть"),
    VELOCITY("Velocity")
}

enum class SessionPlayerType(val label: String) {
    KEYBOARD("Клавиши / Аккорды"),
    BASS("Бас"),
    DRUMS("Ударные");

    companion object {
        fun fromName(name: String?): SessionPlayerType = when (name) {
            "ACOUSTIC_DRUMMER", "ELECTRONIC_DRUMMER", "DRUMS" -> DRUMS
            "BASS" -> BASS
            else -> KEYBOARD
        }
    }
}

enum class SessionPlayerStyle(
    val playerType: SessionPlayerType,
    val label: String
) {
    // Keys / Chords
    KB_BLOCK_CHORDS(SessionPlayerType.KEYBOARD, "Аккорды"),
    KB_ARPEGGIATED(SessionPlayerType.KEYBOARD, "Арпеджио"),
    KB_PAD(SessionPlayerType.KEYBOARD, "Тёплый пэд"),

    // Bass
    BASS_MODERN(SessionPlayerType.BASS, "Современный бас"),
    BASS_808(SessionPlayerType.BASS, "808 Sub"),
    BASS_SYNTH(SessionPlayerType.BASS, "Синт-пульс"),

    // Drums
    DRUM_POP_ROCK(SessionPlayerType.DRUMS, "Поп / Рок"),
    DRUM_HOUSE(SessionPlayerType.DRUMS, "House"),
    DRUM_TRAP(SessionPlayerType.DRUMS, "Trap");

    companion object {
        fun fromName(name: String?): SessionPlayerStyle {
            entries.firstOrNull { it.name == name }?.let { return it }
            return when {
                name == null -> KB_BLOCK_CHORDS
                name.startsWith("EDRUM_TRAP") -> DRUM_TRAP
                name.startsWith("EDRUM_") -> DRUM_HOUSE
                name.startsWith("DRUM_") -> DRUM_POP_ROCK
                name.contains("808") -> BASS_808
                name.startsWith("BASS_") -> BASS_MODERN
                name.contains("ARP") -> KB_ARPEGGIATED
                name.contains("PAD") -> KB_PAD
                else -> KB_BLOCK_CHORDS
            }
        }

        fun stylesFor(type: SessionPlayerType): List<SessionPlayerStyle> =
            entries.filter { it.playerType == type }
    }
}

enum class StepEditMode(val label: String, val shortLabel: String, val page: Int) {
    STEP_ON_OFF("Шаг Вкл/Выкл", "Вкл", 0),
    VELOCITY("Velocity / Знач.", "Vel", 0),
    GATE("Длительность (Gate)", "Gate", 0),
    NOTE("Нота", "Нота", 0),
    OCTAVE("Октава", "Окт", 0),
    TIE("Лига (Tie)", "Лига", 0),
    NOTE_REPEAT("Повтор нот", "Повт", 1),
    LOOP("Границы петли", "Петля", 1),
    CHANCE("Шанс", "Шанс", 1),
    START_OFFSET("Сдвиг старта", "Старт", 1),
    STEP_RATE("Темп шага", "Темп", 1),
    SKIP("Пропуск", "Проп", 1);

    companion object {
        fun fromName(name: String?): StepEditMode =
            entries.firstOrNull { it.name == name } ?: STEP_ON_OFF
    }
}

enum class StepPlaybackDirection(val label: String, val shortSymbol: String) {
    FORWARD("Вперёд", "→"),
    REVERSE("Назад", "←"),
    PING_PONG("Пинг-понг", "⇄"),
    PENDULUM("Маятник", "⇋"),
    WANDER("Блуждание", "↝"),
    SHUFFLE("Перемешать", "🔀"),
    RANDOM("Случайно", "⤨");

    companion object {
        fun fromName(name: String?): StepPlaybackDirection =
            entries.firstOrNull { it.name == name } ?: FORWARD
    }
}

enum class StepAutomationMode(val label: String) {
    STEP("Шаг"),
    SLIDE("Плавно");

    companion object {
        fun fromName(name: String?): StepAutomationMode =
            entries.firstOrNull { it.name == name } ?: STEP
    }
}

enum class StepRateOption(val label: String, val beatsPerStep: Double) {
    R_4("4", 16.0),
    R_2("2", 8.0),
    R_1("1", 4.0),
    R_1_2("/2", 2.0),
    R_1_4("/4", 1.0),
    R_1_8("/8", 0.5),
    R_1_16("/16", 0.25),
    R_1_32("/32", 0.125),
    R_1_64("/64", 0.0625),
    R_1T("1T", 4.0 / 1.5),
    R_2T("2T", 2.0 / 1.5),
    R_4T("4T", 1.0 / 1.5),
    R_8T("8T", 0.5 / 1.5),
    R_16T("16T", 0.25 / 1.5),
    R_32T("32T", 0.125 / 1.5),
    R_4D("4D", 1.5),
    R_8D("8D", 0.75),
    R_16D("16D", 0.375),
    R_32D("32D", 0.1875);

    companion object {
        fun fromName(name: String?): StepRateOption =
            entries.firstOrNull { it.name == name } ?: R_1_16
    }
}
