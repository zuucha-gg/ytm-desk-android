package app.ytmdesk.android.playback

import org.junit.Assert.*
import org.junit.Test

class EqualizerTest {
    @Test fun pcPresetUsesTheSameBandCentersAndGain() {
        val rock = EQ_PRESETS.first { it.name == "摇滚" }
        assertEquals(listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000), EQ_FREQUENCIES)
        assertEquals(-400, rock.preamp)
        assertEquals(listOf(500, 400, 200, -100, -200, 0, 200, 400, 500, 500), rock.bands)
        val curve = EqualizerCurve(bands = List(10) { if (it == 5) 600 else 0 })
        val filter = eqFilters(curve, 48_000).single()
        assertEquals(6.0, filter.responseDb(1000.0, 48_000), .001)
        assertTrue(filter.responseDb(100.0, 48_000) < .2)
    }

    @Test fun sampledHeadroomAccountsForBandOverlapAndPreamp() {
        val curve = EqualizerCurve(bands = List(10) { 600 }, preamp = 250)
        val peak = eqResponse(eqFilters(curve, 48_000), 48_000).max()
        assertTrue(peak > 6)
        assertEquals(0.0, peak + eqInputDb(curve, peak), .001)
        assertEquals(2.5, eqInputDb(curve.copy(autoHeadroom = false), peak), .001)
        assertTrue(eqFilters(EqualizerCurve(), 48_000).isEmpty())
    }

    @Test fun excludesFrequenciesAboveTheInputNyquistLimit() {
        assertEquals(8, eqFilters(EqualizerCurve(bands = List(10) { 400 }), 16_000).size)
    }

    @Test fun supportsTwentyFourDbPreampRange() {
        assertEquals(-2400..2400, EQ_PREAMP_RANGE)
        assertEquals(24.0, eqInputDb(EqualizerCurve(preamp = 2400, autoHeadroom = false), 0.0), .001)
    }
}
