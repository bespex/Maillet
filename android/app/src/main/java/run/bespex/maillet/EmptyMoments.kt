package run.bespex.maillet

import android.content.Context
import androidx.compose.ui.graphics.vector.addPathNodes
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

/** What the empty inbox shows: a saying of one or two sentences with its motif, some with a place and one sentence of knowledge. */
data class Moment(
    val id: String,
    /** Stroked paths on a 24 x 24 grid. */
    val icon: List<String>,
    private val de: List<String>,
    private val en: List<String>,
    private val place: Pair<String, String>?,
    private val fact: Pair<String, String>?,
) {
    fun text(lang: String = Locale.getDefault().language) = if (lang == "de") de else en
    fun place(lang: String = Locale.getDefault().language) = place?.let { if (lang == "de") it.first else it.second }
    fun fact(lang: String = Locale.getDefault().language) = fact?.let { if (lang == "de") it.first else it.second }
}

/** Days with moments of their own. [only]: they replace the general ones (festivals); else they join them (the core of summer and winter). */
class MomentPeriod(val only: Boolean, val moments: List<Moment>, private val covers: (LocalDate) -> Boolean) {
    fun covers(day: LocalDate) = covers.invoke(day)
}

class MomentList(val updated: String, val always: List<Moment>, val periods: List<MomentPeriod>) {
    /** The moments that may appear on a day; it depends on the date alone, never on where the phone is. */
    fun on(day: LocalDate): List<Moment> {
        val now = periods.filter { it.covers(day) }
        val festivals = now.filter { it.only }
        return if (festivals.isNotEmpty()) festivals.flatMap { it.moments } else always + now.flatMap { it.moments }
    }
}

/**
 * The sayings of the repository `Data` (`empty-moments/v1/moments.json`, shared with the desktop): the file shipped with the app, a
 * copy in the cache and the fresh one from the `main` branch, at most once a day; the newer valid one counts. A failed or broken
 * download changes nothing. Only the fixed address of the file is fetched, nothing about the user.
 */
object EmptyMoments {
    private const val URL_RAW = "https://raw.githubusercontent.com/bespex/Data/main/empty-moments/v1/moments.json"
    private const val MAX_SIZE = 512 * 1024
    private const val DAY_MS = 24 * 60 * 60 * 1000L
    private val PATH = Regex("[Mm][MmLlHhVvCcSsQqTtAaZz0-9 ,.+-]+")

    @Volatile private var current: MomentList? = null

    /** The list at hand, without the network. */
    fun list(c: Context): MomentList? = current ?: synchronized(this) {
        current ?: newest(
            runCatching { c.assets.open("empty-moments.json").use { it.readBytes().decodeToString() } }.getOrNull(),
            runCatching { cacheFile(c).takeIf { it.exists() }?.readText() }.getOrNull(),
        )?.also { current = it }
    }

    /** The newest usable list; missing and broken files are passed over. Null when none is left: the screen then shows its plain words. */
    fun newest(vararg files: String?): MomentList? = files.mapNotNull { it?.let(::parse) }.maxByOrNull { it.updated }

    /** Loads the file from the net when the copy at hand is older than a day. */
    fun refresh(c: Context) {
        val cache = cacheFile(c)
        if (System.currentTimeMillis() - cache.lastModified() < DAY_MS) return
        runCatching {
            val con = URL(URL_RAW).openConnection() as HttpURLConnection
            con.connectTimeout = 8000; con.readTimeout = 8000
            con.setRequestProperty("Accept", "application/json")
            con.setRequestProperty("User-Agent", "Maillet")
            val text = con.inputStream.use { it.readNBytes(MAX_SIZE + 1) }.takeIf { it.size <= MAX_SIZE }?.decodeToString() ?: return
            val fresh = parse(text) ?: return
            cache.writeText(text)
            if (fresh.updated > (list(c)?.updated ?: "")) current = fresh
        }
    }

    /** One of today's moments, fixed for the day; a saying returns only when the others of the day have had their turn. */
    fun pick(c: Context, prefs: Prefs, day: LocalDate = LocalDate.now()): Moment? {
        val pool = list(c)?.on(day).orEmpty()
        if (pool.isEmpty()) return null
        val kept = prefs.momentToday?.split(' ', limit = 2)
        if (kept?.getOrNull(0) == day.toString()) pool.firstOrNull { it.id == kept[1] }?.let { return it }
        var seen = prefs.momentsSeen
        var left = pool.filter { it.id !in seen }
        if (left.isEmpty()) {
            val last = seen.lastOrNull()
            seen = seen - pool.map { it.id }.toSet()
            left = pool.filter { it.id != last }.ifEmpty { pool }
        }
        return left.random().also {
            prefs.momentsSeen = (seen + it.id).takeLast(400)
            prefs.momentToday = "$day ${it.id}"
        }
    }

    private fun cacheFile(c: Context) = File(c.cacheDir, "empty-moments.json")

    /** Checks what the screen relies on, as `moments.schema.json` and `moments.check.py` do; null when the file is not usable. */
    fun parse(text: String): MomentList? = runCatching {
        val root = JSONObject(text)
        require(root.getInt("schema") == 1)
        val iconsJson = root.getJSONObject("icons")
        val icons = iconsJson.keys().asSequence().associateWith { k ->
            strings(iconsJson.getJSONArray(k)).onEach { require(PATH.matches(it)); addPathNodes(it) }.also { require(it.isNotEmpty()) }
        }
        val ids = HashSet<String>()
        fun both(o: JSONObject?) = o?.let { it.getString("de") to it.getString("en") }
        fun moments(a: JSONArray) = objects(a).map { m ->
            val t = m.getJSONObject("text")
            val de = strings(t.getJSONArray("de")); val en = strings(t.getJSONArray("en"))
            require(ids.add(m.getString("id")) && de.size in 1..2 && en.size in 1..2)
            Moment(m.getString("id"), icons.getValue(m.getString("icon")), de, en, both(m.optJSONObject("place")), both(m.optJSONObject("fact")))
        }
        val always = moments(root.getJSONArray("always")).also { require(it.isNotEmpty()) }
        val periods = objects(root.getJSONArray("periods")).map { p ->
            val use = p.getString("use").also { require(it == "only" || it == "mix") }
            MomentPeriod(use == "only", moments(p.getJSONArray("moments")).also { require(it.isNotEmpty()) }, days(p))
        }
        MomentList(root.getString("updated"), always, periods)
    }.getOrNull()

    /** When a period is: the same days every year (also across the new year), days around Easter, or the days of each year. */
    private fun days(p: JSONObject): (LocalDate) -> Boolean {
        p.optJSONObject("yearly")?.let { r ->
            val from = r.getString("from"); val to = r.getString("to")
            return { d -> d.toString().substring(5).let { if (from <= to) it in from..to else it >= from || it <= to } }
        }
        p.optJSONObject("easter")?.let { r ->
            val range = r.getLong("from")..r.getLong("to")
            return { d -> ChronoUnit.DAYS.between(easter(d.year), d) in range }
        }
        val ranges = p.optJSONArray("dates")?.let(::objects).orEmpty().map { LocalDate.parse(it.getString("from"))..LocalDate.parse(it.getString("to")) }
        return { d -> ranges.any { d in it } }
    }

    /** Easter Sunday (western). */
    fun easter(y: Int): LocalDate {
        val a = y % 19; val b = y / 100; val c = y % 100
        val h = (19 * a + b - b / 4 - (b - (b + 8) / 25 + 1) / 3 + 15) % 30
        val l = (32 + 2 * (b % 4) + 2 * (c / 4) - h - c % 4) % 7
        val n = h + l - 7 * ((a + 11 * h + 22 * l) / 451) + 114
        return LocalDate.of(y, n / 31, n % 31 + 1)
    }

    private fun strings(a: JSONArray) = (0 until a.length()).map { a.getString(it) }
    private fun objects(a: JSONArray) = (0 until a.length()).map { a.getJSONObject(it) }
}
