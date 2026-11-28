package com.iqonli.ezcd.widget
import android.app.Application
import android.content.*
import android.content.pm.ProviderInfo
import android.database.*
import android.graphics.*
import android.net.Uri
import android.os.*
import android.view.*
import android.widget.*
import com.iqonli.ezcd.R
import com.iqonli.ezcd.fonts.*
import com.iqonli.ezcd.data.BackupArchiveService
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.io.File
import java.time.Duration
import java.util.concurrent.*
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33])
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FontImageUiTest {
 private val context get()=RuntimeEnvironment.getApplication() as Application
 private fun all(v: View): List<View> = listOf(v)+if(v is ViewGroup)(0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
 private fun flush() { repeat(3) { val l=CountDownLatch(1);FontIo.submit({ l.countDown() }) {};assertTrue(l.await(20,TimeUnit.SECONDS));Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(30)) } }
 private fun config(text: String="Ágj",fg: Int=Color.BLACK,bg: Int=Color.TRANSPARENT)=FontImageConfig("",text,80,400,false,fg,bg)
 @Test fun pngBoundsTouchEveryEdgeAndPreserveTransparentBackground() {
  for(text in listOf("Ágj","  Ágj  ","Ág\nj","中文😀")) for(italic in listOf(false,true)) {
   val b=FontImageRenderer.render(context,config(text).copy(italic=italic,weight=if(italic) 900 else 400))
   try {
    assertTrue((0 until b.width).any { b.getPixel(it,0) ushr 24>0 });assertTrue((0 until b.width).any { b.getPixel(it,b.height-1) ushr 24>0 })
    assertTrue((0 until b.height).any { b.getPixel(0,it) ushr 24>0 });assertTrue((0 until b.height).any { b.getPixel(b.width-1,it) ushr 24>0 })
    val bytes=java.io.ByteArrayOutputStream();assertTrue(b.compress(Bitmap.CompressFormat.PNG,100,bytes))
    val decoded=BitmapFactory.decodeByteArray(bytes.toByteArray(),0,bytes.size());assertTrue(b.sameAs(decoded));decoded.recycle()
   } finally { b.recycle() }
  }
  val transparent=FontImageRenderer.render(context,config(fg=0,bg=0x80123456.toInt()))
  try { assertTrue((0 until transparent.width).all { x -> (0 until transparent.height).all { y -> transparent.getPixel(x,y) ushr 24==128 } }) } finally { transparent.recycle() }
  assertThrows(IllegalArgumentException::class.java) { FontImageRenderer.render(context,config(" \n")) }
 }
 @Test fun filenameUsesRequestedSeparatorsAndUnixSeconds() {
  assertEquals("ezCD-Noto Sans-100-523-1795860000.png",FontImageRenderer.fileName("Noto Sans",100,523,false,1795860000))
  assertEquals("ezCD-Noto Sans-100-523-italic-1795860000.png",FontImageRenderer.fileName("Noto Sans",100,523,true,1795860000))
  assertFalse(FontImageRenderer.fileName("a/b\\c",80,400,false,1).contains('/'))
 }
 class Images: ContentProvider() {
  lateinit var file: File;var values: ContentValues?=null;var published=false;var fail=false
  override fun onCreate(): Boolean { file=File(context!!.cacheDir,"saved-font.png");return true }
  override fun insert(uri: Uri,v: ContentValues?): Uri { values=ContentValues(v);return Uri.parse("content://media/external/images/media/1") }
  override fun update(uri: Uri,v: ContentValues?,s: String?,a: Array<out String>?): Int { published=v?.getAsInteger("is_pending")==0;return 1 }
  override fun openFile(uri: Uri,mode: String): ParcelFileDescriptor { if(fail) error("Write rejected");return ParcelFileDescriptor.open(file,ParcelFileDescriptor.parseMode(mode)) }
  override fun delete(uri: Uri,s: String?,a: Array<out String>?): Int { file.delete();return 1 }
  override fun getType(uri: Uri)="image/png"
  override fun query(uri: Uri,p: Array<out String>?,s: String?,a: Array<out String>?,o: String?): Cursor?=null
 }
 @Test fun generatePageSavesToPicturesAndRemembersOnlySuccessfulSettingsOutsideBackup() {
  FontStore(context).switchStorage(FontStorageMode.REFERENCE)
  val f=File(context.cacheDir,"Regular.ttf");javaClass.getResourceAsStream("/font-fixtures/Regular.ttf")!!.use { input -> f.outputStream().use { input.copyTo(it) } }
  FontImporter(context).import(listOf(Uri.fromFile(f)))
  val font=FontRuntime.fonts(context).first()
  val provider=Images();provider.attachInfo(context,ProviderInfo().apply { authority="media";exported=true })
  org.robolectric.shadows.ShadowContentResolver.registerProviderInternal("media",provider)
  val prefs=context.getSharedPreferences("font_image_export",0)
  Robolectric.buildActivity(FontPreviewActivity::class.java,FontPreviewActivity.intent(context,font.id)).setup().use { c ->
   flush();all(c.get().window.decorView).filterIsInstance<Button>().first { it.text==c.get().getString(R.string.ez_font_image) }.performClick()
   assertEquals(FontImageActivity::class.java.name,Shadows.shadowOf(c.get()).nextStartedActivity.component!!.className)
  }
  Robolectric.buildActivity(FontImageActivity::class.java,Intent(context,FontImageActivity::class.java).putExtra(FontPreviewActivity.EXTRA_FONT_ID,font.id)).setup().use { c ->
   flush();val a=c.get();val input=all(a.window.decorView).filterIsInstance<EditText>().first()
   assertEquals(a.getString(R.string.ez_font_image_text),input.text.toString())
   input.setText("UNIQUE_IMAGE_TEXT");flush();assertFalse(prefs.contains("text"))
   assertTrue(all(a.window.decorView).filterIsInstance<CheckBox>().any { it.text.toString().contains(a.getString(R.string.ez_font_italic)) })
   val size=all(a.window.decorView).filterIsInstance<EditText>().first { it.contentDescription==a.getString(R.string.ez_font_custom_size_hint) }
   size.setText("72");flush()
   val slider=all(a.window.decorView).filterIsInstance<SeekBar>().first()
   assertEquals(71,slider.progress)
   val save=all(a.window.decorView).filterIsInstance<Button>().first { it.text==a.getString(R.string.ez_font_image_save) }
   size.setText("0");assertFalse(save.isEnabled)
   size.setText("72");flush()
   assertTrue(save.isEnabled);save.performClick();flush()
   assertEquals(72,prefs.getInt("size",0))
   assertEquals("Pictures/",provider.values!!.getAsString("relative_path"));assertTrue(provider.published)
   assertTrue(provider.values!!.getAsString("_display_name").matches(Regex("ezCD-.+-[0-9]+-[0-9]+\\.png")))
   assertEquals("UNIQUE_IMAGE_TEXT",prefs.getString("text",null))
   assertFalse(BackupArchiveService(context).export().contains("UNIQUE_IMAGE_TEXT"))
   input.setText("FAILURE_DRAFT");flush();provider.fail=true;save.performClick();flush();assertEquals("UNIQUE_IMAGE_TEXT",prefs.getString("text",null))
  }
 }
}
