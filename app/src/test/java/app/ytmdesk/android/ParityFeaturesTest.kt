package app.ytmdesk.android

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import app.ytmdesk.android.core.AppUpdateChecker
import app.ytmdesk.android.lyrics.LrcParser
import app.ytmdesk.android.lyrics.transliterateCyrillic
import app.ytmdesk.android.playback.AutoEqRepository
import app.ytmdesk.android.playback.DeskDspAudioProcessor
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

class ParityFeaturesTest {
    @Test
    fun lrcDuetAndBackgroundMarkersParsed() {
        val raw = """
            [00:05.00]v1:Lead vocal line
            [00:10.00]v2:Duet reply line
            [00:12.00][bg:(Ooh yeah)]
            [00:15.00]bg:Harmonies fade
        """.trimIndent()
        val lyrics = LrcParser.parse(raw, "test")
        assertEquals(4, lyrics.lines.size)
        assertEquals("v1", lyrics.lines[0].voice)
        assertFalse(lyrics.lines[0].background)
        assertEquals("v2", lyrics.lines[1].voice)
        assertEquals("(Ooh yeah)", lyrics.lines[2].text)
        assertTrue(lyrics.lines[2].background)
        assertEquals("Harmonies fade", lyrics.lines[3].text)
        assertTrue(lyrics.lines[3].background)
    }

    @Test
    fun cyrillicTransliterationWorksOffline() {
        assertEquals("Privet mir", transliterateCyrillic("Привет мир"))
    }

    @Test
    fun autoEqIndexAndCurveParsing() {
        val md = """
            - [Sony WH-1000XM4](./oratory1990/harman_over-ear_2018/Sony%20WH-1000XM4) by oratory1990 on GRAS 45BC-10
            - [Sennheiser HD 650](./oratory1990/harman_over-ear_2018/Sennheiser%20HD%20650) by oratory1990
        """.trimIndent()
        val entries = AutoEqRepository.parseIndex(md)
        assertEquals(2, entries.size)
        assertEquals("Sony WH-1000XM4", entries[0].name)
        assertEquals("GRAS 45BC-10", entries[0].rig)
        assertNull(entries[1].rig)

        val eqTxt = """
            Preamp: -4.2 dB
            Filter 1: ON PK Fc 31 Hz Gain -2.5 dB Q 1.41
            Filter 2: ON PK Fc 62 Hz Gain -1.0 dB Q 1.41
            Filter 3: ON PK Fc 125 Hz Gain 1.5 dB Q 1.41
            Filter 4: ON PK Fc 250 Hz Gain 0.5 dB Q 1.41
            Filter 5: ON PK Fc 500 Hz Gain -0.5 dB Q 1.41
            Filter 6: ON PK Fc 1000 Hz Gain 2.0 dB Q 1.41
            Filter 7: ON PK Fc 2000 Hz Gain 3.0 dB Q 1.41
            Filter 8: ON PK Fc 4000 Hz Gain 1.2 dB Q 1.41
            Filter 9: ON PK Fc 8000 Hz Gain -1.5 dB Q 1.41
            Filter 10: ON PK Fc 16000 Hz Gain 0.0 dB Q 1.41
        """.trimIndent()
        val curve = AutoEqRepository.parseFixedBandEq(eqTxt)
        assertNotNull(curve)
        assertEquals(-420, curve!!.preamp)
        assertEquals(10, curve.bands.size)
        assertEquals(-250, curve.bands[0])
        assertEquals(300, curve.bands[6])
    }

    @Test
    fun semVerComparison() {
        val v140 = AppUpdateChecker.parseSemVer("v1.4.0")
        val v139 = AppUpdateChecker.parseSemVer("1.3.9")
        val v140beta = AppUpdateChecker.parseSemVer("v1.4.0-beta.1")
        assertTrue(AppUpdateChecker.compareSemVer(v140, v139) > 0)
        assertEquals(0, AppUpdateChecker.compareSemVer(v140, v140beta))
    }

    @Test
    fun vocalRemovalAttenuatesCenterVocals() {
        val dsp = DeskDspAudioProcessor { DeskOptions(vocalRemoval = true, loudnessNormalization = false) }
        dsp.configure(AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))
        dsp.flush()
        // High-frequency identical L==R center signal should be strongly attenuated
        val frames = 256
        val input = ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val v = if (i % 4 < 2) 12000.toShort() else (-12000).toShort()
            input.putShort(v)
            input.putShort(v)
        }
        input.flip()
        dsp.queueInput(input)
        val out = dsp.output
        out.order(ByteOrder.LITTLE_ENDIAN)
        var maxOut = 0
        while (out.hasRemaining()) {
            maxOut = maxOf(maxOut, abs(out.short.toInt()))
        }
        assertTrue("Expected center vocal energy attenuated, maxOut=$maxOut", maxOut < 6000)
    }
}
