package app.ytmdesk.android.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class EqualizerProcessorTest {
    @Test fun sharedEmptyInputIsIgnoredDuringDrainWithEqualizerOffOrOn() {
        for (enabled in listOf(false, true)) {
            val processor = EqualizerProcessor { EqualizerState(enabled = enabled) }
            processor.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT))
            processor.flush()
            processor.queueInput(AudioProcessor.EMPTY_BUFFER)
            assertFalse(processor.output.hasRemaining())

            val input = ByteBuffer.allocateDirect(4).order(ByteOrder.LITTLE_ENDIAN)
            input.putShort(1234).putShort(-2345).flip()
            processor.queueInput(input)
            val output = processor.output.order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(1234, output.short.toInt())
            assertEquals(-2345, output.short.toInt())

            processor.queueEndOfStream()
            processor.queueInput(AudioProcessor.EMPTY_BUFFER)
            assertFalse(processor.output.hasRemaining())
        }
    }
}
