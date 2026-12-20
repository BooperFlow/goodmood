package dev.goodmood.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Тот же пример, что проверялся в вебе (src/lib/samsung.js) — результаты должны совпадать */
class HealthImportTest {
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
        val n = HealthImport.nightsFromZip(ByteArrayInputStream(bytes))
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

    private val zepp = """date,deepSleepTime,shallowSleepTime,wakeTime,start,stop,REMTime,naps
2026-12-18,0,0,0,2026-12-18 00:00:00+0000,2026-12-18 00:00:00+0000,0,
2026-12-19,98,280,5,2026-12-18 20:42:00+0000,2026-12-19 04:15:00+0000,72,
2026-12-20,60,300,12,2026-12-19 21:10:00+0000,2026-12-20 03:50:00+0000,40,
"""

    /** Те же значения выдал веб (src/lib/healthImport.js) */
    @Test
    fun parsesZeppCsvAndZip() {
        val fromCsv = HealthImport.nightsFromFile(ByteArrayInputStream(zepp.toByteArray()))
        assertEquals(2, fromCsv.size)
        assertEquals("2026-12-19", fromCsv[0].day)
        assertEquals("2026-12-18T20:42:00Z", fromCsv[0].start)
        assertEquals("2026-12-19T04:15:00Z", fromCsv[0].end)
        assertEquals(450, fromCsv[0].asleepMin)
        assertEquals(98, fromCsv[0].deepMin); assertEquals(280, fromCsv[0].lightMin); assertEquals(72, fromCsv[0].remMin); assertEquals(5, fromCsv[0].awakeMin)
        assertEquals("Zepp Life", fromCsv[0].source)
        assertEquals(400, fromCsv[1].asleepMin)

        val zip = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { z ->
                z.putNextEntry(ZipEntry("1234_1700000000/SLEEP/SLEEP_1700000000.csv")); z.write(zepp.toByteArray()); z.closeEntry()
                z.putNextEntry(ZipEntry("1234_1700000000/ACTIVITY/ACTIVITY_1.csv")); z.write("date,steps\n".toByteArray()); z.closeEntry()
            }
        }.toByteArray()
        assertEquals(listOf("2026-12-19", "2026-12-20"), HealthImport.nightsFromFile(ByteArrayInputStream(zip)).map { it.day })

        zip[6] = (zip[6].toInt() or 1).toByte()
        val err = runCatching { HealthImport.nightsFromFile(ByteArrayInputStream(zip)) }.exceptionOrNull()
        assertEquals(true, err?.message?.contains("под паролем"))
    }
}
