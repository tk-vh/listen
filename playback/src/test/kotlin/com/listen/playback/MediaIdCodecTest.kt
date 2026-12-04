package com.listen.playback

import com.listen.domain.QueueEntry
import com.listen.domain.QueueEntryId
import com.listen.domain.TrackId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaIdCodecTest {
    @Test fun roundTripsWithoutConflatingOccurrencesOfTheSameFile() {
        val entries = listOf(
            QueueEntry(QueueEntryId(0), TrackId(0)),
            QueueEntry(QueueEntryId(1), TrackId(42)),
            QueueEntry(QueueEntryId(Long.MAX_VALUE), TrackId(42)),
            QueueEntry(QueueEntryId(73), TrackId(Long.MAX_VALUE)),
        )
        for (entry in entries) assertEquals(entry, MediaIdCodec.decode(MediaIdCodec.encode(entry)))
        assertNotEquals(MediaIdCodec.encode(entries[1]), MediaIdCodec.encode(entries[2]))
        assertEquals("1:42", MediaIdCodec.encode(entries[1]))
    }

    @Test fun rejectsMissingFieldsForeignIdsSentinelsAndOverflow() {
        for (id in listOf("", "1", ":2", "1:", "1::2", "1:2:3", "file:///2", "12:three", "-1:0", "1:-3",
                "+1:2", "1:+2", "1: 2", "1:٢", "9223372036854775808:1", "1:9223372036854775808")) {
            assertNull(id, MediaIdCodec.decode(id))
        }
    }
}
