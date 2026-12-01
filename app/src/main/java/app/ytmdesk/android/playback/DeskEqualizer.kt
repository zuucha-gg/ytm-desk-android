package app.ytmdesk.android.playback

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.ln
import kotlin.math.roundToInt

internal val EQ_FREQUENCIES = listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
internal val EQ_GAIN_RANGE = -1200..1200
internal val EQ_PREAMP_RANGE = -2400..2400

internal data class EqualizerCurve(
    val bands: List<Int> = List(EQ_FREQUENCIES.size) { 0 },
    val preamp: Int = 0,
    val autoHeadroom: Boolean = true,
    val balance: Int = 0,
)

internal data class EqualizerPreset(val name: String, val preamp: Int, val bands: List<Int>)
internal val EQ_PRESETS = listOf(
    eqPreset("平直", 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0),
    eqPreset("ACG 二次元", -3.0, 3.0, 2.0, 0.5, -1.0, 1.0, 2.0, 3.0, 4.0, 3.0, 2.0),
    eqPreset("日系女声", -3.0, -1.0, -1.0, 0.0, 1.0, 3.0, 4.5, 4.0, 2.5, 1.5, 1.0),
    eqPreset("Live 现场", -3.0, 3.5, 2.5, 1.0, -1.0, 0.0, 1.5, 2.0, 3.5, 4.0, 3.0),
    eqPreset("纯净 Hi-Fi", -2.0, 1.5, 1.0, 0.0, 0.0, 0.5, 1.0, 1.5, 2.0, 2.5, 2.0),
    eqPreset("深夜护耳", -2.0, 2.0, 2.0, 1.5, 1.0, 0.5, 0.0, -1.0, -2.0, -3.0, -4.0),
    eqPreset("低音增强", -4.0, 6.0, 5.0, 4.0, 2.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0),
    eqPreset("重低音", -5.0, 7.0, 6.0, 3.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0),
    eqPreset("凸显人声", -3.0, -2.0, -1.0, 0.0, 2.0, 4.0, 4.0, 3.0, 1.0, 0.0, -1.0),
    eqPreset("清晰高音", -4.0, -1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 2.0, 4.0, 5.0, 6.0),
    eqPreset("流行", -3.0, -1.0, 1.0, 3.0, 4.0, 3.0, 1.0, -1.0, 1.0, 3.0, 4.0),
    eqPreset("摇滚", -4.0, 5.0, 4.0, 2.0, -1.0, -2.0, 0.0, 2.0, 4.0, 5.0, 5.0),
    eqPreset("电子", -4.0, 5.0, 4.0, 1.0, 0.0, -1.0, 1.0, 0.0, 2.0, 4.0, 5.0),
    eqPreset("爵士", -3.0, 3.0, 2.0, 1.0, 1.5, -1.0, -1.0, 0.0, 1.5, 2.5, 3.0),
    eqPreset("R&B 说唱", -4.0, 5.0, 4.5, 3.0, 1.0, -1.0, 0.0, 1.5, 2.0, 2.5, 2.0),
    eqPreset("夜店动感", -4.0, 4.5, 4.0, 2.0, 0.5, 0.0, 1.0, 2.0, 2.5, 3.0, 3.5),
    eqPreset("古典", -3.0, 4.0, 3.0, 2.0, 1.0, -1.0, -1.0, 0.0, 2.0, 3.0, 4.0),
    eqPreset("原声", -3.0, 3.0, 2.0, 1.0, 1.0, 2.0, 2.0, 2.0, 3.0, 3.0, 2.0),
)
private fun eqPreset(name: String, preampDb: Double, vararg db: Double): EqualizerPreset =
    EqualizerPreset(name, (preampDb * 100.0).roundToInt(), db.map { (it * 100.0).roundToInt() })

internal data class EqualizerSlot(val name: String, val curve: EqualizerCurve)
internal data class EqualizerState(
    val enabled: Boolean = false,
    val curve: EqualizerCurve = EqualizerCurve(),
    val slots: List<EqualizerSlot?> = List(5) { null },
)

internal class DeskEqualizer(context: Context) {
    private val prefs = context.getSharedPreferences("equalizer", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(EqualizerState(
        enabled = prefs.getBoolean("enabled", false),
        curve = readCurve("current") ?: migrateFiveBands(),
        slots = (0 until 5).map { index ->
            val curve = readCurve("slot.$index")
            curve?.let { EqualizerSlot(prefs.getString("slot.$index.name", null) ?: "存档 ${index + 1}", it) }
        },
    ))
    val state = mutable.asStateFlow()

    fun enable(enabled: Boolean) {
        mutable.value = mutable.value.copy(enabled = enabled)
        prefs.edit().putBoolean("enabled", enabled).apply()
    }

    fun band(index: Int, value: Int) = updateCurve { curve ->
        curve.copy(bands = curve.bands.mapIndexed { i, level -> if (i == index) value.coerceIn(EQ_GAIN_RANGE) else level })
    }
    fun preamp(value: Int) = updateCurve { it.copy(preamp = value.coerceIn(EQ_PREAMP_RANGE)) }
    fun autoHeadroom(enabled: Boolean) = updateCurve { it.copy(autoHeadroom = enabled) }
    fun balance(value: Int) = updateCurve { it.copy(balance = value.coerceIn(-100, 100)) }
    fun preset(preset: EqualizerPreset) {
        updateCurve { it.copy(bands = preset.bands, preamp = preset.preamp) }
        enable(true)
    }
    fun applyCurve(curve: EqualizerCurve) {
        updateCurve { curve }
        enable(true)
    }
    fun reset() = updateCurve { EqualizerCurve() }

    fun saveSlot(index: Int, name: String) {
        if (index !in mutable.value.slots.indices) return
        val slot = EqualizerSlot(name.trim().take(32).ifBlank { "存档 ${index + 1}" }, mutable.value.curve)
        mutable.value = mutable.value.copy(slots = mutable.value.slots.mapIndexed { i, old -> if (i == index) slot else old })
        prefs.edit().putString("slot.$index.name", slot.name).writeCurve("slot.$index", slot.curve).apply()
    }
    fun loadSlot(index: Int) {
        val slot = mutable.value.slots.getOrNull(index) ?: return
        updateCurve { slot.curve }
        enable(true)
    }
    fun clearSlot(index: Int) {
        if (index !in mutable.value.slots.indices) return
        mutable.value = mutable.value.copy(slots = mutable.value.slots.mapIndexed { i, old -> if (i == index) null else old })
        prefs.edit().remove("slot.$index.name").remove("slot.$index.bands").apply()
    }

    private fun updateCurve(change: (EqualizerCurve) -> EqualizerCurve) {
        val next = change(mutable.value.curve)
        mutable.value = mutable.value.copy(curve = next)
        prefs.edit().writeCurve("current", next).apply()
    }
    private fun readCurve(key: String): EqualizerCurve? {
        val bands = prefs.getString("$key.bands", null)?.split(',')?.mapNotNull(String::toIntOrNull)
        if (bands == null || bands.size != EQ_FREQUENCIES.size) return null
        return EqualizerCurve(bands.map { it.coerceIn(EQ_GAIN_RANGE) },
            prefs.getInt("$key.preamp", 0).coerceIn(EQ_PREAMP_RANGE),
            prefs.getBoolean("$key.headroom", true), prefs.getInt("$key.balance", 0).coerceIn(-100, 100))
    }
    private fun android.content.SharedPreferences.Editor.writeCurve(key: String, curve: EqualizerCurve) =
        putString("$key.bands", curve.bands.joinToString(","))
            .putInt("$key.preamp", curve.preamp).putBoolean("$key.headroom", curve.autoHeadroom).putInt("$key.balance", curve.balance)

    private fun migrateFiveBands(): EqualizerCurve {
        val counts = generateSequence(0) { it + 1 }.take(32).takeWhile { prefs.contains("band.$it") }.count()
        if (counts != 5) return EqualizerCurve()
        val old = listOf(60, 230, 910, 3600, 14000)
        val mapped = EQ_FREQUENCIES.map { hz ->
            val high = old.indexOfFirst { it >= hz }
            when (high) {
                -1 -> prefs.getInt("band.4", 0)
                0 -> prefs.getInt("band.0", 0)
                else -> {
                    val t = ln(hz.toDouble() / old[high - 1]) / ln(old[high].toDouble() / old[high - 1])
                    val lo = prefs.getInt("band.${high - 1}", 0)
                    val hi = prefs.getInt("band.$high", 0)
                    (lo + (hi - lo) * t).roundToInt()
                }
            }.coerceIn(EQ_GAIN_RANGE)
        }
        return EqualizerCurve(bands = mapped)
    }
}
