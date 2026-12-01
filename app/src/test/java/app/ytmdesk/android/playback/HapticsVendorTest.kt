package app.ytmdesk.android.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HapticsVendorTest {
    @Test fun xiaomiFamiliesCanProbeTheirFirmware() {
        assertTrue(supportsXiaomiHapticsProbe("Xiaomi", "Redmi"))
        assertTrue(supportsXiaomiHapticsProbe(" POCO ", "POCO"))
        assertTrue(supportsXiaomiHapticsProbe("unknown", "Redmi"))
    }

    @Test fun otherAndUnidentifiedManufacturersDoNotUseXiaomiApi() {
        for (vendor in listOf("Samsung", "OPPO", "OnePlus", "vivo", "Google", "Motorola")) {
            assertFalse(supportsXiaomiHapticsProbe(vendor, vendor))
        }
        assertFalse(supportsXiaomiHapticsProbe("Samsung", "Redmi"))
        assertFalse(supportsXiaomiHapticsProbe("unknown", "unknown"))
    }
}
