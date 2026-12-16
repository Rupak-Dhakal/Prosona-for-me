package app.dinle.core.backup

/*
 * v1.3 backup contract (docs/specs/v1-3-backup-restore.md §5.2, adapted to the real v3/v4 schema: see
 * docs/specs/v1-3-implementation-plan.md §2). Pure Kotlin: :app maps Room rows and Settings to these and back.
 * Every timestamp is epoch milliseconds; every book reference is the EPUB's full SHA-256 (64 lowercase hex).
 */

/** Envelope constants. A file whose [FORMAT] differs, or whose schemaVersion is above [SCHEMA_VERSION], is refused. */
object BackupFormat {
    /**
     * The envelope id. Not a brand name: Dinle (≤ 1.5.3) and Prosona (1.5.4+) backups share it, so renaming it would
     * turn every existing .dinle.json / .dinle.zip into "not a backup".
     */
    const val FORMAT: String = "app.dinle.backup"
    const val SCHEMA_VERSION: Int = 1
    const val DB_SCHEMA_VERSION: Int = 5
    const val MANIFEST_ENTRY: String = "manifest.json"

    /** v1.5.4: the names export suggests. Restore reads by header bytes, so the name only tells people what it is. */
    const val JSON_EXTENSION: String = ".prosona.json"
    const val ZIP_EXTENSION: String = ".prosona.zip"

    /** What Dinle (≤ 1.5.3) wrote: the same envelope and layout, restored as they are. */
    const val LEGACY_JSON_EXTENSION: String = ".dinle.json"
    const val LEGACY_ZIP_EXTENSION: String = ".dinle.zip"

    /** `[0-9a-f]{64}`: the only form of contentHash (and of a custom font's sha256) the app writes or accepts. */
    val CONTENT_HASH: Regex = Regex("^[0-9a-f]{64}$")

    /** Custom-font file extensions (v1.4): taken from the font's magic bytes at import, never from its name. */
    val FONT_EXTENSIONS: Set<String> = setOf("ttf", "otf")

    /** Largest custom font accepted anywhere (import, backup entry, restore): 15 MiB, spec v1.4 §4.2. */
    const val FONT_MAX_BYTES: Long = 15L * 1024 * 1024

    /** BookId is the first 16 hex chars of the content hash (PLAN §2.2), so a pending row gets the id its EPUB will have. */
    fun bookIdFor(contentHash: String): String = contentHash.take(16)
}

data class BackupEnvelope(
    val format: String = BackupFormat.FORMAT,
    val schemaVersion: Int = BackupFormat.SCHEMA_VERSION,
    val appVersion: String,
    val dbSchemaVersion: Int = BackupFormat.DB_SCHEMA_VERSION,
    /** ISO-8601 UTC, e.g. "2026-12-09T12:57:00Z". */
    val exportedAt: String,
    val exportedAtEpochMs: Long,
    val includesEpubs: Boolean,
    /** SHA-256 hex of the canonical compact UTF-8 bytes of [data]; filled in by BackupCodec.encode. */
    val payloadSha256: String = "",
    val data: BackupData,
)

data class BackupData(
    val books: List<BackupBook> = emptyList(),
    val shelves: List<BackupShelf> = emptyList(),
    val bookShelves: List<BackupBookShelf> = emptyList(),
    val bookmarks: List<BackupBookmark> = emptyList(),
    val readingSessions: List<BackupReadingSession> = emptyList(),
    val pronunciationRules: List<BackupPronunciationRule> = emptyList(),
    /** Null when the export left preferences out (never today) or the file had none. */
    val preferences: BackupPreferences? = null,
    /** v1.4 reader settings; null for a v1.3 file. Written only when non-null, so v1.3-shaped data hashes as before. */
    val readerPreferences: BackupReaderPreferences? = null,
    /**
     * v1.4 custom fonts (metadata only; the files travel as `fonts/<sha256>.<ext>` in a .prosona.zip). Empty for a
     * v1.3 file. Written only when non-empty; at most one entry per sha256 (the first wins on both encode and decode).
     */
    val customFonts: List<BackupCustomFont> = emptyList(),
    /**
     * v1.5 book casts (user state only, spec v1.5.0 §3.4). Empty for older files. Written only when non-empty; at most
     * one entry per contentHash (the first wins on both encode and decode).
     */
    val bookCasts: List<BackupBookCast> = emptyList(),
)

/** A chapter skeleton: lets a pending book show progress and keeps saved offsets meaningful before its EPUB returns. */
data class BackupChapter(
    val index: Int,
    val href: String,
    val title: String,
    val charCount: Int,
    val startCharInBook: Int,
)

data class BackupBook(
    val contentHash: String,
    val title: String,
    val author: String?,
    /** BookLanguage tag: "en" or "tr". */
    val language: String,
    /** TEXT_PIPELINE_VERSION the chapter lengths and offsets were computed with. */
    val textVersion: Int,
    /** ShelfStatus.name. */
    val shelfStatus: String,
    val finishedAtEpochMs: Long?,
    val addedAtEpochMs: Long,
    val estimatedChars: Long,
    /** The saved place; null when the book was never opened. Offsets only, never segment indices (CLAUDE.md). */
    val chapterIndex: Int?,
    val charOffset: Int?,
    /** PositionSource.name of the saved place. */
    val positionSource: String?,
    /** 0.0..1.0, informational (computed at export); the merge never reads it. */
    val progressFraction: Double,
    /** The saved place's updatedAtMillis, or addedAtEpochMs when there is none. Decides the position/status merge. */
    val updatedAtEpochMs: Long,
    val chapters: List<BackupChapter> = emptyList(),
)

data class BackupShelf(
    val name: String,
    val sortOrder: Int,
    val createdAtEpochMs: Long,
)

data class BackupBookShelf(
    val bookContentHash: String,
    val shelfName: String,
)

data class BackupBookmark(
    /** Null: the book was deleted; the quote lives on in the Journal under [bookTitleSnapshot]. */
    val bookContentHash: String?,
    val bookTitleSnapshot: String,
    val chapterTitleSnapshot: String?,
    val chapterIndex: Int,
    val sentenceIndex: Int,
    val charOffset: Int,
    /** The sentence's display text (Room: sentenceText). */
    val quoteText: String,
    /** Room: note. */
    val noteText: String?,
    /** Room: kind == QUOTE (otherwise BOOKMARK). */
    val isQuote: Boolean,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)

data class BackupReadingSession(
    /** Null: the book was deleted (its minutes still count in the Journal). */
    val bookContentHash: String?,
    /** SessionMode.name: LISTEN or READ. */
    val mode: String,
    val startedAtEpochMs: Long,
    val durationSeconds: Int,
    /** ISO yyyy-MM-dd in the phone's zone when counted. */
    val localDate: String,
    /** "tr", "en" or null. */
    val bookLanguage: String?,
)

data class BackupPronunciationRule(
    /** Null: a global rule for [language]. */
    val bookContentHash: String?,
    val language: String,
    val source: String,
    val replacement: String,
    val caseSensitive: Boolean,
    val enabled: Boolean,
    /** Room has only createdAtEpochMs; it is exported here and doubles as the rule's last-change time. */
    val updatedAtEpochMs: Long,
)

/**
 * Device-independent preferences. Model ids are left out (voices are not in a backup); a null field is left
 * untouched on restore. Enum-valued fields carry the :app enum's name.
 */
data class BackupPreferences(
    val readerTheme: String? = null,
    val fontScale: Double? = null,
    val lineHeight: Double? = null,
    val speechRate: Double? = null,
    val pauseScale: Double? = null,
    val followAudio: Boolean? = null,
    val autoEco: Boolean? = null,
    /** GovernorMode == ADAPTIVE. */
    val saveBatteryByLoweringQuality: Boolean? = null,
    val dailyGoalMinutes: Int? = null,
    val libraryViewMode: String? = null,
    /** EngineKind.name. */
    val engine: String? = null,
    /** Speaker ids by "QUALITY"/"ECO" then language tag, e.g. {"QUALITY": {"en": 1, "tr": 0}}. */
    val voices: Map<String, Map<String, Int>> = emptyMap(),
    /**
     * v1.5.2 AppTheme.name ("SYSTEM", "PAPER", "NIGHT" or "AMOLED"); null for a v1.3–v1.5.1 file. Written only when
     * non-null, so older-shaped preferences keep their exact bytes and payloadSha256.
     */
    val appTheme: String? = null,
    /**
     * v1.6.1 AccentPalette.name ("TERRACOTTA", "SLATE_BLUE", ...); null for a file from before v1.6.1. Written only
     * when non-null, like [appTheme].
     */
    val accentPalette: String? = null,
    /**
     * v1.7 ProsodyPreset.name ("CALM", "NATURAL" or "BRISK"); null for a file from before v1.7. Written only when
     * non-null, like [appTheme]. An unknown name is :app's to ignore.
     */
    val prosodyPreset: String? = null,
    /**
     * v1.7 default VoiceCastMode.name ("SINGLE_VOICE" = Sona, "MULTI_VOICE" = Persona); null for a file from before
     * v1.7, which leaves the local default alone. Written only when non-null, like [appTheme].
     */
    val defaultVoiceCastMode: String? = null,
)

/**
 * v1.4 reader preferences (spec v1.4 §7.1). Like [BackupPreferences], a null field is left untouched on restore. The
 * codec checks only JSON types; value ranges (brightness 0.01..1.0, known enum names, font ids) are :app's job.
 */
data class BackupReaderPreferences(
    /** PageFlipMode.name: VERTICAL or HORIZONTAL. */
    val pageFlipMode: String? = null,
    /** "builtin:<name>" or "custom:<sha256>"; an id this device cannot resolve falls back to Literata. */
    val fontId: String? = null,
    val brightnessAuto: Boolean? = null,
    /** Reader window brightness for Paper and Sepia. */
    val lightBrightness: Double? = null,
    /** Reader window brightness for Night and Black. */
    val darkBrightness: Double? = null,
)

/**
 * One row of `filesDir/fonts/index.json`, minus its device-local addedAt. [sha256] is the font file's full SHA-256
 * (64 lowercase hex) and names its archive entry; [ext] is one of [BackupFormat.FONT_EXTENSIONS]; [byteSize] is
 * 0..[BackupFormat.FONT_MAX_BYTES].
 */
data class BackupCustomFont(
    val sha256: String,
    val displayName: String,
    val ext: String,
    val byteSize: Long,
)
