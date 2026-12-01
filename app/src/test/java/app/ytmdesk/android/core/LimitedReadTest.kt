package app.ytmdesk.android.core

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException

class LimitedReadTest {
    @Test fun exactLimitIsAccepted() { assertEquals(8192, ByteArrayInputStream(ByteArray(8192)).readLimited(8192).size) }
    @Test(expected = IOException::class) fun oversizedInputIsRejected() { ByteArrayInputStream(ByteArray(8193)).readLimited(8192) }
    @Test fun emptyInputIsAccepted() { assertTrue(ByteArrayInputStream(byteArrayOf()).readLimited(10).isEmpty()) }
}
