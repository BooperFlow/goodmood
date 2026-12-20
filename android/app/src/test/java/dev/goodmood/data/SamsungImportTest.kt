package dev.goodmood.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Тот же пример, что проверялся в вебе (src/lib/samsung.js) — результаты должны совпадать */
class SamsungImportTest {
    private val sleep = """com.samsung.shealth.sleep,6313002,4
original_efficiency,mental_recovery,com.samsung.health.sleep.start_time,sleep_score,com.samsung.health.sleep.end_time,com.samsung.health.sleep.time_offset,com.samsung.health.sleep.datauuid,
,,2026-12-18 20:40:00.000,82,2026-12-19 04:10:00.000,UTC+0300,aaa,
,,2026-12-19 21:30:00.000,,2026-12-20 01:00:00.000,UTC+0300,bbb,
,,2026-12-20 01:30:00.000,,2026-12-20 04:00:00.000,UTC+0300,ccc,
,,2026-12-20 11:00:00.000,,2026-12-20 12:00:00.000,UTC+0300,nap,
"""
    private val stages = """com.samsung.health.sleep_stage,6313002,3
start_time,sleep_id,stage,end_time,time_offset
2026-12-18 20:40:00.000,aaa,40002,2026-12-18 22:40:00.000,UTC+0300
2026-12-18 22:40:00.000,aaa,40003,2026-12-19 00:10:00.000,UTC+0300
2026-12-19 00:10:00.000,aaa,40004,2026-12-19 01:40:00.000,UTC+0300
2026-12-19 01:40:00.000,aaa,40001,2026-12-19 02:00:00.000,UTC+0300
2026-12-19 02:00:00.000,aaa,40002,2026-12-19 04:10:00.000,UTC+0300
"""

    @Test
    fun parsesZip() {
        val bytes = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { z ->
                fun put(n: String, t: String) { z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() }
                put("Samsung Health/samsunghealth_x/com.samsung.shealth.sleep.20261220.csv", sleep)
                put("Samsung Health/samsunghealth_x/jsons/com.samsung.health.sleep_stage.20261220.csv", stages)
                put("Samsung Health/samsunghealth_x/com.samsung.shealth.sleep_combined.20261220.csv", "x")
            }
        }.toByteArray()
        val n = SamsungImport.nightsFromZip(ByteArrayInputStream(bytes))
        assertEquals(2, n.size)
        assertEquals("2026-12-19", n[0].day)
        assertEquals("2026-12-18T20:40:00Z", n[0].start)
        assertEquals(430, n[0].asleepMin)
        assertEquals(90, n[0].deepMin); assertEquals(250, n[0].lightMin); assertEquals(90, n[0].remMin); assertEquals(20, n[0].awakeMin)
        assertEquals(82, n[0].score)
        assertEquals("2026-12-20", n[1].day)
        assertEquals(360, n[1].asleepMin)
        assertNull(n[1].deepMin)
        assertEquals("2026-12-20T04:00:00Z", n[1].end)
    }
}
