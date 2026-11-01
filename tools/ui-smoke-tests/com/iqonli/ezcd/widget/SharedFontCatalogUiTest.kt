package com.iqonli.ezcd.widget
import android.app.Application
import android.content.pm.ProviderInfo
import android.net.Uri
import android.provider.DocumentsContract as DC
import com.iqonli.ezcd.fonts.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.*
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33])
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SharedFontCatalogUiTest {
 private val c get()=RuntimeEnvironment.getApplication() as Application
 private val store get()=FontStore(c)
 private fun flush() { val l=CountDownLatch(1);FontIo.submit({ l.countDown() }) {};assertTrue(l.await(15,TimeUnit.SECONDS)) }
 private fun parent(name: String="shared")=File(c.cacheDir,name).apply { mkdirs() }
 private fun choose(p: File=parent()): File { flush();store.switchStorage(FontStorageMode.DIRECTORY,Uri.fromFile(p).toString());return p }
 private fun manifest(p: File)=JSONObject(File(p,SharedFontCatalog.FILE_NAME).readText())
 private fun input(name: String="Regular.ttf")=File(c.cacheDir,name).also { f -> javaClass.getResourceAsStream("/font-fixtures/$name")!!.use { i -> f.outputStream().use { i.copyTo(it) } } }
 private fun install(name: String="Regular.ttf") { val report=FontImporter(c).import(listOf(Uri.fromFile(input(name))));assertEquals(report.issues.toString(),0,report.issues.size) }
 private fun disk(uri: String)=File(Uri.parse(uri).path!!)
 private fun drive(): Pair<FontStorageUiTest.Drive,String> {
  val provider=FontStorageUiTest.Drive();val authority="ezcd.shared.fonts.documents"
  provider.attachInfo(c,ProviderInfo().apply { this.authority=authority;exported=true;grantUriPermissions=true;readPermission="android.permission.MANAGE_DOCUMENTS";writePermission=readPermission })
  provider.docs["root"]=FontStorageUiTest.Drive.Item(null,"Drive",parent("drive"));ShadowContentResolver.registerProviderInternal(authority,provider)
  return provider to DC.buildTreeDocumentUri(authority,"root").toString()
 }
 @Test fun selectedParentHasFixedEmptyCatalogAndUnrelatedFilesAreUntouched() {
  val p=parent();File(p,"keep.txt").writeText("keep");choose(p)
  val m=manifest(p);assertEquals("ezcd-font-catalog",m.getString("format"));assertEquals(1,m.getInt("version"));assertEquals("active",m.getString("status"));assertEquals(0,m.getJSONArray("fonts").length());assertEquals("keep",File(p,"keep.txt").readText())
 }
 @Test fun independentReaderUsesRelativePathAndFaceIndexWithoutInternalState() {
  val p=choose();install("Family.ttc");val m=manifest(p);val rows=m.getJSONArray("fonts");assertEquals(2,rows.length())
  val paths=(0 until rows.length()).map { rows.getJSONObject(it).getString("path") };assertEquals(1,paths.distinct().size)
  for(i in 0 until rows.length()) { val row=rows.getJSONObject(i);val f=File(p,row.getString("path"));assertTrue(f.isFile);assertEquals(row.getString("sha256"),FontFiles.hex(MessageDigest.getInstance("SHA-256").digest(f.readBytes())));assertNotNull(android.graphics.Typeface.Builder(f).setTtcIndex(row.getInt("faceIndex")).build());assertFalse(row.toString().contains("file://"));assertFalse(row.toString().contains("content://")) }
 }
 @Test fun unchangedSyncDoesNotInvalidateFontCachesOrRewriteCatalog() {
  val p=choose();install();val revision=FontRuntime.revision();val before=File(p,SharedFontCatalog.FILE_NAME).readBytes()
  assertEquals(0,store.syncSharing().pendingSharing);assertEquals(revision,FontRuntime.revision());assertArrayEquals(before,File(p,SharedFontCatalog.FILE_NAME).readBytes())
 }
 @Test fun aBatchPublishesOnceAndDoesNotExposeIntermediateFontLists() {
  val p=choose();val before=File(p,SharedFontCatalog.FILE_NAME).readText()
  store.batchSharing {
   store.install(input(),"Regular.ttf");assertEquals(1,store.fonts().size)
   assertEquals(before,File(p,SharedFontCatalog.FILE_NAME).readText())
   store.install(input("Bold.ttf"),"Bold.ttf");assertEquals(2,store.fonts().size)
   assertEquals(before,File(p,SharedFontCatalog.FILE_NAME).readText())
  }
  assertEquals(2,manifest(p).getJSONArray("fonts").length());assertEquals(0,store.pendingSharing())
 }
 @Test fun duplicateImportKeepsRevisionAndExistingConsumerPaths() {
  val p=choose();install();val before=File(p,SharedFontCatalog.FILE_NAME).readText();install();assertEquals(before,File(p,SharedFontCatalog.FILE_NAME).readText())
 }
 @Test fun collectionFaceDeletionRetainsSharedFileUntilLastFaceIsRemoved() {
  val p=choose();install("Family.ttc");val rows=manifest(p).getJSONArray("fonts");val f=File(p,rows.getJSONObject(0).getString("path"));val fonts=store.fonts();store.delete(setOf(fonts.first().id));assertTrue(f.exists());assertEquals(1,manifest(p).getJSONArray("fonts").length());store.delete(setOf(fonts.last().id));assertEquals(0,manifest(p).getJSONArray("fonts").length());assertFalse(f.exists())
 }
 @Test fun movingDirectoriesRetiresOldIndexAndPublishesNewPaths() {
  val a=choose(parent("a"));install();val old=File(a,manifest(a).getJSONArray("fonts").getJSONObject(0).getString("path"));val b=choose(parent("b"));assertEquals("retired",manifest(a).getString("status"));assertEquals(0,manifest(a).getJSONArray("fonts").length());assertFalse(old.exists());assertTrue(File(b,manifest(b).getJSONArray("fonts").getJSONObject(0).getString("path")).isFile)
 }
 @Test fun leavingDirectoryForReferencesKeepsBytesButRetiresPublicRecords() {
  val p=choose();install();val f=File(p,manifest(p).getJSONArray("fonts").getJSONObject(0).getString("path"));store.switchStorage(FontStorageMode.REFERENCE,deleteDirectory=false);assertTrue(f.isFile);assertEquals("retired",manifest(p).getString("status"));assertEquals(0,manifest(p).getJSONArray("fonts").length())
 }
 @Test fun upgradeFrom19PublishesWithoutMovingExistingFontFiles() {
  val p=choose();install();val before=store.fonts().single().source!!.uri;File(p,SharedFontCatalog.FILE_NAME).delete()
  val index=File(c.filesDir,"fonts/catalog.json");val state=JSONObject(index.readText());state.remove("sharePending");index.writeText(state.toString())
  assertEquals(before,FontStore(c).fonts().single().source!!.uri);assertTrue(File(p,manifest(p).getJSONArray("fonts").getJSONObject(0).getString("path")).isFile)
 }
 @Test fun explicitRefreshRepairsAnExternallyRemovedCatalog() { val p=choose();install();val before=manifest(p).getString("revision");File(p,SharedFontCatalog.FILE_NAME).delete();assertEquals(0,store.syncSharing().pendingSharing);assertEquals(before,manifest(p).getString("revision")) }
 @Test fun unrelatedCatalogCollisionIsRejectedBeforeMovingFonts() {
  flush();store.switchStorage(FontStorageMode.INTERNAL);install();val original=store.fonts().single().source!!.uri;val p=parent();File(p,SharedFontCatalog.FILE_NAME).writeText("user data")
  assertThrows(Exception::class.java) { store.switchStorage(FontStorageMode.DIRECTORY,Uri.fromFile(p).toString()) };assertEquals(FontStorageMode.INTERNAL,store.storage().mode);assertEquals(original,store.fonts().single().source!!.uri);assertEquals("user data",File(p,SharedFontCatalog.FILE_NAME).readText())
 }
 @Test fun safReadersResolveNamesAndDoNotNeedManagerContentUris() {
  flush();val (provider,tree)=drive();store.switchStorage(FontStorageMode.DIRECTORY,tree);install()
  val index=provider.docs.values.single { it.name==SharedFontCatalog.FILE_NAME };val row=JSONObject(index.file.readText()).getJSONArray("fonts").getJSONObject(0);val names=SharedFontCatalog.segments(row.getString("path"));val dir=provider.docs.entries.single { it.value.parent=="root" && it.value.name==names[0] };val f=provider.docs.values.single { it.parent==dir.key && it.name==names[1] }.file;assertArrayEquals(input().readBytes(),f.readBytes());assertTrue(row.isNull("size"))
 }
 @Test fun failedRetirementDefersDeletionAndRetriesAfterProviderReturns() {
  flush();val (provider,tree)=drive();store.switchStorage(FontStorageMode.DIRECTORY,tree);install();val old=store.fonts().single().source!!.uri;val id=DC.getDocumentId(Uri.parse(old));val oldFile=provider.docs.getValue(id).file
  provider.failWrites=true;val result=store.switchStorage(FontStorageMode.INTERNAL);assertTrue(result.pendingSharing>0);assertTrue(oldFile.exists());assertNotNull(store.typeface(store.fonts().single()))
  provider.failWrites=false;FontStore(c).fonts();assertFalse(oldFile.exists());assertEquals("retired",JSONObject(provider.docs.values.single { it.name==SharedFontCatalog.FILE_NAME }.file.readText()).getString("status"))
 }
 @Test fun interruptedSafWriteIsRepairedUsingDurableOwnershipClaim() {
  flush();val (provider,tree)=drive();store.switchStorage(FontStorageMode.DIRECTORY,tree);install();val index=provider.docs.values.single { it.name==SharedFontCatalog.FILE_NAME }.file;index.writeText("{incomplete");assertEquals(0,store.syncSharing().pendingSharing);assertEquals(1,JSONObject(index.readText()).getJSONArray("fonts").length())
 }
}
