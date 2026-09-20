package com.example.minilauncher

import org.json.JSONException
import org.json.JSONObject
import java.io.File

/*
 * What the launcher knows about a game beyond its file: the title, year and
 * box art that MetadataScraper.kt downloads, kept per console under
 * `<shared>/MiniLauncher/metadata/`. The game list reads the titles from
 * here, the game screen the rest.
 *
 * Layout: `<typeId>.json` maps a ROM file name to its entry, `<typeId>/<rom
 * name>.png` is its box art, `rdb/` holds the downloaded databases. Keyed by
 * file name rather than hash because the file name is what the game list has
 * in hand; a renamed ROM is scraped again. Only a found game is written - a
 * miss is retried next run, which costs nothing once the database is local,
 * so there is no "not found" state to store or explain.
 */

/** One game's entry. [name] is the database name, tags and all; [displayTitle] the shown one. */
data class GameMetadata(
    val name: String,
    /** Which libretro system the entry came from - where its box art is filed. */
    val system: String,
    val year: Int?,
    val developer: String?,
    val publisher: String?,
    val genre: String?,
) {
    val displayTitle: String get() = displayTitle(name)

    /** From the name's tags rather than stored: the database name carries it, the way No-Intro writes it. */
    val region: String? get() = region(name)
}

class MetadataStore {

    companion object {
        val DIR: String
            get() = "$LAUNCHER_DIR/metadata"

        private const val FIELD_NAME = "name"
        private const val FIELD_SYSTEM = "system"
        private const val FIELD_YEAR = "year"
        private const val FIELD_DEVELOPER = "developer"
        private const val FIELD_PUBLISHER = "publisher"
        private const val FIELD_GENRE = "genre"
    }

    // One console's entries, read once and kept: the game list asks for every
    // row's title in a loop, and the scraper writes through it. Synchronized
    // because the scraper writes from its own thread while a list is being
    // built on the main one.
    private val loaded = HashMap<String, MutableMap<String, GameMetadata>>()

    @Synchronized
    fun get(typeId: String, rom: File): GameMetadata? = load(typeId)[rom.name]

    /** Every entry of a console, by ROM file name - a copy, safe to iterate. */
    @Synchronized
    fun entries(typeId: String): Map<String, GameMetadata> = HashMap(load(typeId))

    @Synchronized
    fun put(typeId: String, rom: File, metadata: GameMetadata) {
        val entries = load(typeId)
        entries[rom.name] = metadata
        persist(typeId, entries)
    }

    /** Removes every entry, box art and database, so the next download starts from nothing. */
    @Synchronized
    fun clear() {
        loaded.clear()
        File(DIR).deleteRecursively()
    }

    /** Where [rom]'s box art is, whether or not the file exists yet. */
    fun boxArt(typeId: String, rom: File): File =
        File("$DIR/$typeId", "${rom.nameWithoutExtension}.png")

    /** The local copy of libretro's database for [system], downloaded or not. */
    fun database(system: String): File = File("$DIR/rdb", "$system.rdb")

    private fun load(typeId: String): MutableMap<String, GameMetadata> =
        loaded.getOrPut(typeId) {
            val file = File(DIR, "$typeId.json")
            val entries = HashMap<String, GameMetadata>()
            if (!file.exists()) return@getOrPut entries
            val json = try {
                JSONObject(file.readText())
            } catch (e: JSONException) {
                return@getOrPut entries
            }
            for (romName in json.keys()) {
                val entry = json.optJSONObject(romName) ?: continue
                val name = entry.optString(FIELD_NAME)
                val system = entry.optString(FIELD_SYSTEM)
                if (name.isEmpty() || system.isEmpty()) continue
                entries[romName] = GameMetadata(
                    name = name,
                    system = system,
                    year = entry.optInt(FIELD_YEAR).takeIf { it > 0 },
                    developer = entry.optString(FIELD_DEVELOPER).ifEmpty { null },
                    publisher = entry.optString(FIELD_PUBLISHER).ifEmpty { null },
                    genre = entry.optString(FIELD_GENRE).ifEmpty { null },
                )
            }
            entries
        }

    private fun persist(typeId: String, entries: Map<String, GameMetadata>) {
        val json = JSONObject()
        for ((romName, entry) in entries) {
            json.put(
                romName,
                JSONObject()
                    .put(FIELD_NAME, entry.name)
                    .put(FIELD_SYSTEM, entry.system)
                    .put(FIELD_YEAR, entry.year)
                    .put(FIELD_DEVELOPER, entry.developer)
                    .put(FIELD_PUBLISHER, entry.publisher)
                    .put(FIELD_GENRE, entry.genre)
            )
        }
        val file = File(DIR, "$typeId.json")
        file.parentFile?.mkdirs()
        file.writeText(json.toString())
    }
}
