package app.ytmdesk.android.catalog

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.YearMonth

internal data class LocalRecap(val plays: Long, val tracks: List<String>, val artists: List<String>)
internal data class TrackStat(val trackId: String, val title: String, val artist: String, val plays: Long)
internal data class ArtistStat(val artist: String, val plays: Long)
internal data class DetailedRecap(
    val monthPlays: Long,
    val yearPlays: Long,
    val totalPlays: Long,
    val uniqueTracks: Int,
    val topTracks: List<TrackStat>,
    val topArtists: List<ArtistStat>,
)

internal class LocalRecapStore(context: Context) : SQLiteOpenHelper(context, "listening-recap.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE listens(
            month TEXT NOT NULL, trackId TEXT NOT NULL, title TEXT NOT NULL, artist TEXT NOT NULL,
            plays INTEGER NOT NULL, PRIMARY KEY(month, trackId))""")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    suspend fun record(track: Track) = withContext(Dispatchers.IO) {
        val month = YearMonth.now()
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("INSERT OR IGNORE INTO listens VALUES(?, ?, ?, ?, 0)",
                arrayOf(month.toString(), track.id, track.title, track.artist))
            db.execSQL("UPDATE listens SET plays = plays + 1, title = ?, artist = ? WHERE month = ? AND trackId = ?",
                arrayOf(track.title, track.artist, month.toString(), track.id))
            db.delete("listens", "month < ?", arrayOf(month.minusMonths(23).toString()))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    suspend fun summary(quarter: Boolean): LocalRecap = withContext(Dispatchers.IO) {
        val now = YearMonth.now()
        val firstMonth = if (quarter) (now.monthValue - 1) / 3 * 3 + 1 else 1
        val range = arrayOf(now.withMonth(firstMonth).toString(), now.toString())
        val db = readableDatabase
        val plays = db.rawQuery("SELECT COALESCE(SUM(plays), 0) FROM listens WHERE month BETWEEN ? AND ?", range)
            .use { cursor -> cursor.moveToFirst(); cursor.getLong(0) }
        val tracks = db.rawQuery("""SELECT title FROM listens WHERE month BETWEEN ? AND ?
            GROUP BY trackId ORDER BY SUM(plays) DESC, title LIMIT 5""", range)
            .use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getString(0)) } }
        val artists = db.rawQuery("""SELECT artist FROM listens WHERE month BETWEEN ? AND ? AND artist <> ''
            GROUP BY artist ORDER BY SUM(plays) DESC, artist LIMIT 5""", range)
            .use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getString(0)) } }
        LocalRecap(plays, tracks, artists)
    }

    suspend fun detailed(): DetailedRecap = withContext(Dispatchers.IO) {
        val now = YearMonth.now()
        val monthStr = now.toString()
        val yearStart = now.withMonth(1).toString()
        val db = readableDatabase
        val monthPlays = db.rawQuery("SELECT COALESCE(SUM(plays), 0) FROM listens WHERE month = ?", arrayOf(monthStr))
            .use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
        val yearPlays = db.rawQuery("SELECT COALESCE(SUM(plays), 0) FROM listens WHERE month >= ?", arrayOf(yearStart))
            .use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
        val totalPlays = db.rawQuery("SELECT COALESCE(SUM(plays), 0) FROM listens", null)
            .use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
        val uniqueTracks = db.rawQuery("SELECT COUNT(DISTINCT trackId) FROM listens", null)
            .use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        val topTracks = db.rawQuery(
            """SELECT trackId, MAX(title), MAX(artist), SUM(plays) AS total
               FROM listens GROUP BY trackId ORDER BY total DESC LIMIT 10""",
            null,
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(TrackStat(c.getString(0), c.getString(1), c.getString(2), c.getLong(3)))
            }
        }
        val topArtists = db.rawQuery(
            """SELECT artist, SUM(plays) AS total
               FROM listens WHERE artist <> '' GROUP BY artist ORDER BY total DESC LIMIT 8""",
            null,
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(ArtistStat(c.getString(0), c.getLong(1)))
            }
        }
        DetailedRecap(monthPlays, yearPlays, totalPlays, uniqueTracks, topTracks, topArtists)
    }
}
