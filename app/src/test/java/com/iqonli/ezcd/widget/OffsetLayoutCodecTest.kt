package com.iqonli.ezcd.widget

import java.io.File
import java.time.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class OffsetLayoutCodecTest {
    private fun defaults()=WidgetLayoutCodec.decode(listOf(File("src/main/assets/widget-layout-default.json"),File("app/src/main/assets/widget-layout-default.json")).first { it.isFile }.readText())
    private fun shifted(renderer: String="native")=defaults().copy(renderer=renderer,layouts=defaults().layouts.mapValues { (_,l) -> l.copy(elements=l.elements.mapIndexed { i,e -> e.copy(offsetX=listOf(-100.0,-12.3,0.0,100.0)[i]) }) })
    @Test fun allLegacyVersionsMigrateToZeroWithoutChangingVerticalPositions() {
        for(version in 1..3) {
            val root=JSONObject(WidgetLayoutCodec.encode(defaults().copy(renderer=if(version==3) "bitmap" else "native"))).put("version",version)
            if(version==1) root.getJSONObject("layouts").keys().forEach { key ->
                val es=root.getJSONObject("layouts").getJSONObject(key).getJSONArray("elements")
                for(i in 0 until es.length()) es.getJSONObject(i).remove("maxSize")
            }
            val doc=WidgetLayoutCodec.decode(root.toString())
            assertTrue(doc.layouts.values.all { it.elements.all { e -> e.offsetX==0.0 } })
            val first=doc.layouts.getValue("small").elements.first()
            val original=defaults().layouts.getValue("small").elements.first()
            assertEquals(original.top+if(version==1) original.height/2 else 0.0,first.top,0.0)
        }
    }
    @Test fun signedOffsetsRoundTripInEverySizeAndRenderer() {
        for(renderer in listOf("native","bitmap")) {
            val doc=shifted(renderer);val raw=WidgetLayoutCodec.encode(doc)
            assertEquals(4,JSONObject(raw).getInt("version"));assertEquals(doc,WidgetLayoutCodec.decode(raw))
        }
    }
    @Test fun zeroOffsetKeepsOlderCompatibleExportVersions() {
        assertEquals(2,JSONObject(WidgetLayoutCodec.encode(defaults())).getInt("version"))
        assertEquals(3,JSONObject(WidgetLayoutCodec.encode(defaults().copy(renderer="bitmap"))).getInt("version"))
        val reset=shifted().copy(layouts=shifted().layouts.mapValues { (_,l) -> l.copy(elements=l.elements.map { it.copy(offsetX=0.0) }) })
        assertEquals(2,JSONObject(WidgetLayoutCodec.encode(reset)).getInt("version"))
    }
    @Test fun malformedOffsetsAndMissingVersionFourFieldsAreRejected() {
        for(value in listOf<Any>(-100.001,100.001,"0",true,JSONObject.NULL)) {
            val root=JSONObject(WidgetLayoutCodec.encode(shifted()))
            root.getJSONObject("layouts").getJSONObject("medium").getJSONArray("elements").getJSONObject(1).put("offsetX",value)
            assertThrows(Exception::class.java) { WidgetLayoutCodec.decode(root.toString()) }
        }
        val root=JSONObject(WidgetLayoutCodec.encode(shifted()))
        root.getJSONObject("layouts").getJSONObject("small").getJSONArray("elements").getJSONObject(0).remove("offsetX")
        assertThrows(Exception::class.java) { WidgetLayoutCodec.decode(root.toString()) }
    }
    @Test fun oldVersionsCannotSilentlyAcceptANewOffset() {
        val root=JSONObject(WidgetLayoutCodec.encode(defaults()))
        root.getJSONObject("layouts").getJSONObject("small").getJSONArray("elements").getJSONObject(0).put("offsetX",25)
        assertThrows(Exception::class.java) { WidgetLayoutCodec.decode(root.toString()) }
    }
    @Test fun midnightUsesLocalCalendarAcrossDstAndFractionalZones() {
        for(zone in listOf("America/New_York","Asia/Shanghai","Asia/Kathmandu")) for(date in listOf("2026-03-07","2026-10-31")) {
            val now=LocalDate.parse(date).atTime(23,59).atZone(ZoneId.of(zone))
            val next=Instant.ofEpochMilli(WidgetMidnightRefresh.nextMillis(com.iqonli.ezcd.countdown.CountdownTimeSnapshot(now))).atZone(now.zone)
            assertEquals(now.toLocalDate().plusDays(1),next.toLocalDate());assertEquals(LocalTime.of(0,0,1),next.toLocalTime())
        }
    }
}
