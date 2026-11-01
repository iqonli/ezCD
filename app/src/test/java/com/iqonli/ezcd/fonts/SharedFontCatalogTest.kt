package com.iqonli.ezcd.fonts
import org.junit.Assert.*
import org.junit.Test
class SharedFontCatalogTest {
 @Test fun relativePathsRejectTraversalAbsoluteAndAmbiguousSegments() { for(p in listOf("../font.ttf","/root/font.ttf","fonts/../font.ttf","fonts\\font.ttf","fonts//font.ttf","fonts/.","fonts/..","fonts/f\n.ttf")) assertThrows(IllegalArgumentException::class.java) { SharedFontCatalog.segments(p) };assertEquals(listOf("字体目录","字体.ttf"),SharedFontCatalog.segments("字体目录/字体.ttf")) }
 @Test fun variableAxesAndStableIdentitiesArePublished() {
  val font=ImportedFont("${"a".repeat(64)}:1","a".repeat(64),"variable.ttc",FontMetadata(1,mapOf(1 to "Family",2 to "Regular",4 to "Family Regular"),400,false,listOf(FontAxis("wght",100f,400f,900f))))
  val paths=mapOf(font.blob to ("fonts/data.ttc" to 123L))
  val a=SharedFontCatalog.encode("writer",listOf(font),paths,true);val b=SharedFontCatalog.encode("writer",listOf(font),paths,true)
  assertEquals(a.getString("revision"),b.getString("revision"));val row=a.getJSONArray("fonts").getJSONObject(0);assertEquals(font.id,row.getString("id"));assertEquals(1,row.getInt("faceIndex"));assertEquals(100.0,row.getJSONArray("axes").getJSONObject(0).getDouble("min"),0.0);assertEquals(900.0,row.getJSONArray("axes").getJSONObject(0).getDouble("max"),0.0)
 }
 @Test fun retirementNeverLeaksStaleRows() { val result=SharedFontCatalog.encode("writer",emptyList(),emptyMap(),false);assertEquals("retired",result.getString("status"));assertEquals(0,result.getJSONArray("fonts").length()) }
}
