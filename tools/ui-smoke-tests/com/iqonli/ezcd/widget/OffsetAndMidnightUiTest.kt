package com.iqonli.ezcd.widget

import android.app.*
import android.app.job.*
import android.appwidget.*
import android.content.*
import android.graphics.*
import android.os.*
import android.text.InputType
import android.view.*
import android.widget.*
import com.iqonli.ezcd.R
import com.iqonli.ezcd.countdown.*
import com.iqonli.ezcd.data.*
import com.iqonli.ezcd.model.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadow.api.Shadow
import org.robolectric.util.ReflectionHelpers
import java.time.*
import java.util.concurrent.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33],shadows=[WidgetConfigActivityUiTest.FrameworkTabHost::class,WidgetConfigActivityUiTest.FrameworkTabSpec::class,OffsetAndMidnightUiTest.FaultyManager::class])
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OffsetAndMidnightUiTest {
    @Implements(AppWidgetManager::class)
    class FaultyManager: org.robolectric.shadows.ShadowAppWidgetManager() {
        companion object { var failId=-1 }
        @Implementation override fun updateAppWidget(id: Int,views: RemoteViews) {
            if(id==failId) throw IllegalStateException("Simulated launcher failure")
            super.updateAppWidget(id,views)
        }
    }
    private val context get()=RuntimeEnvironment.getApplication() as Application
    private fun flush() { repeat(3) { val l=CountDownLatch(1);CountdownIo.execute { l.countDown() };assertTrue(l.await(10,TimeUnit.SECONDS));Shadows.shadowOf(Looper.getMainLooper()).idle() } }
    private fun all(v: View): List<View> = listOf(v)+if(v is ViewGroup)(0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
    private fun bind(): Pair<AppWidgetManager,CountdownEvent> {
        flush();val event=CountdownEvent("midnight18","Date",LocalDate.now().minusDays(2),EventType.EVENT,createdAt=Instant.EPOCH)
        CountdownRepository(context).save(listOf(event));val manager=AppWidgetManager.getInstance(context)
        Shadows.shadowOf(manager).addBoundWidget(181,AppWidgetProviderInfo().apply { provider=ComponentName(context,CountdownWidgetProvider::class.java) })
        WidgetPreferences(context).save(181,event.id,WidgetAppearance.LIGHT,WidgetBackground.CLASSIC,WidgetEventSelection.FIXED)
        return manager to event
    }
    private fun before()=CountdownTimeSnapshot(LocalDate.now().minusDays(1).atTime(23,59).atZone(ZoneId.systemDefault()))
    @Test fun persistedJobRefreshesTheDesktopWhenTheMidnightAlarmWasMissed() {
        val (manager,_)=bind();CountdownWidgetProvider.updateAllWidgets(context,before())
        ShadowAlarmManager.setCanScheduleExactAlarms(false);WidgetUpdateScheduler.ensureScheduled(context)
        val alarms=context.getSystemService(AlarmManager::class.java)
        Shadows.shadowOf(alarms).scheduledAlarms.toList().forEach { it.operation?.let(alarms::cancel) }
        val scheduler=context.getSystemService(JobScheduler::class.java)
        val job=scheduler.getPendingJob(WidgetRefreshJob.JOB_ID)!!;assertTrue(job.isPersisted);assertEquals(60_000L,job.minLatencyMillis)
        val service=Robolectric.buildService(WidgetRefreshJob::class.java).create()
        service.get().onStartJob(Shadow.newInstanceOf(JobParameters::class.java));flush()
        assertTrue(all(Shadows.shadowOf(manager).getViewFor(181)).filterIsInstance<TextView>().any { it.text.toString()=="2" })
        assertFalse(WidgetMidnightRefresh.stale(context,CountdownTime.snapshot()))
        val next=scheduler.getPendingJob(WidgetRefreshJob.JOB_ID)!!.extras.getLong("target")
        assertEquals(WidgetMidnightRefresh.nextMillis(CountdownTime.snapshot()),next)
        assertNull(Shadows.shadowOf(context).nextStartedActivity);service.destroy()
    }
    @Test fun liveProcessBoundaryCallbackRefreshesWithoutAnActivityOrAlarm() {
        val (manager,_)=bind();CountdownWidgetProvider.updateAllWidgets(context,before())
        WidgetBoundaryClock.arm(context,System.currentTimeMillis()+1000);Shadows.shadowOf(Looper.getMainLooper()).idleFor(1100,TimeUnit.MILLISECONDS);flush()
        assertTrue(all(Shadows.shadowOf(manager).getViewFor(181)).filterIsInstance<TextView>().any { it.text.toString()=="2" })
        assertEquals("boundary",context.getSharedPreferences("widget_date",0).getString("last_source",null))
        assertNull(Shadows.shadowOf(context).nextStartedActivity)
    }
    @Test fun aSingleWidgetRefreshCannotHideOtherStaleWidgets() {
        val (manager,event)=bind()
        Shadows.shadowOf(manager).addBoundWidget(182,AppWidgetProviderInfo().apply { provider=ComponentName(context,CountdownWidgetProvider::class.java) })
        WidgetPreferences(context).save(182,event.id,WidgetAppearance.LIGHT,WidgetBackground.CLASSIC,WidgetEventSelection.FIXED)
        CountdownWidgetProvider.updateAllWidgets(context,before())
        CountdownWidgetProvider.updateWidget(context,manager,181)
        assertTrue(WidgetMidnightRefresh.stale(context,CountdownTime.snapshot()))
        assertTrue(all(Shadows.shadowOf(manager).getViewFor(182)).filterIsInstance<TextView>().any { it.text.toString()=="1" })
        WidgetMidnightRefresh.refreshIfStale(context,"test-catchup")
        assertFalse(WidgetMidnightRefresh.stale(context,CountdownTime.snapshot()))
        assertTrue(all(Shadows.shadowOf(manager).getViewFor(182)).filterIsInstance<TextView>().any { it.text.toString()=="2" })
    }
    @Test fun manualClockChangeRebasesElapsedJobDelayEvenWithinTheSameDate() {
        bind();val early=CountdownTimeSnapshot(LocalDate.now().atStartOfDay(ZoneId.systemDefault()))
        WidgetMidnightRefresh.rendered(context,early);WidgetUpdateScheduler.ensureScheduled(context,early)
        val scheduler=context.getSystemService(JobScheduler::class.java);val old=scheduler.getPendingJob(WidgetRefreshJob.JOB_ID)!!
        context.sendBroadcast(Intent(Intent.ACTION_TIME_CHANGED).setComponent(ComponentName(context,WidgetRefreshReceiver::class.java)));flush()
        val fresh=scheduler.getPendingJob(WidgetRefreshJob.JOB_ID)!!
        assertNotSame(old,fresh);assertEquals(old.extras.getLong("target"),fresh.extras.getLong("target"))
        assertTrue(fresh.minLatencyMillis<old.minLatencyMillis)
    }
    @Test fun oneBrokenWidgetDoesNotBlockOtherWidgetsOrFutureScheduling() {
        val (manager,event)=bind()
        Shadows.shadowOf(manager).addBoundWidget(182,AppWidgetProviderInfo().apply { provider=ComponentName(context,CountdownWidgetProvider::class.java) })
        WidgetPreferences(context).save(182,event.id,WidgetAppearance.LIGHT,WidgetBackground.CLASSIC,WidgetEventSelection.FIXED)
        CountdownWidgetProvider.updateAllWidgets(context,before())
        FaultyManager.failId=181
        try {
            context.sendBroadcast(Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).setComponent(ComponentName(context,CountdownWidgetProvider::class.java)).putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS,intArrayOf(181,182)))
            flush()
            assertTrue(all(Shadows.shadowOf(manager).getViewFor(182)).filterIsInstance<TextView>().any { it.text.toString()=="2" })
            assertTrue(WidgetMidnightRefresh.stale(context,CountdownTime.snapshot()))
            assertNotNull(context.getSystemService(JobScheduler::class.java).getPendingJob(WidgetRefreshJob.JOB_ID))
            assertTrue(Shadows.shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.any { Shadows.shadowOf(it.operation).savedIntent.action==WidgetUpdateScheduler.ACTION_DAILY_REFRESH })
        } finally { FaultyManager.failId=-1 }
    }
    @Test fun cancellingRemovesBothTheAlarmAndThePersistedJob() {
        bind();WidgetUpdateScheduler.ensureScheduled(context)
        assertNotNull(context.getSystemService(JobScheduler::class.java).getPendingJob(WidgetRefreshJob.JOB_ID))
        WidgetUpdateScheduler.cancel(context);flush()
        assertNull(context.getSystemService(JobScheduler::class.java).getPendingJob(WidgetRefreshJob.JOB_ID))
        assertFalse(Shadows.shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.any { Shadows.shadowOf(it.operation).savedIntent.action==WidgetUpdateScheduler.ACTION_DAILY_REFRESH })
    }
    @Test fun nativeAndBitmapBoxesTranslateWithoutChangingSizeAndClipAtWidgetEdges() {
        val doc=WidgetLayoutStore(context).defaults();val base=doc.layouts.getValue("small")
        val e=WidgetTextElement("marker","custom",content="I",top=50.0,width=20.0,height=40.0,maxSize=20.0,color="#000000")
        var baseline: IntRange?=null
        for(offset in listOf(0.0,-25.0,25.0,-100.0,100.0)) {
            val element=e.copy(offsetX=offset)
            val layout=base.copy(background="#FFFFFF",elements=base.elements.map { it.copy(visible=false) }+element)
            val px=(100*context.resources.displayMetrics.density).toInt()
            val box=NativeWidgetRenderer.box(element,px,px);assertEquals((px*.2).toInt(),box.width())
            val view=NativeWidgetRenderer.remoteViews(context,null,LocalDate.now(),layout,100,100).apply(context,FrameLayout(context))
            view.measure(View.MeasureSpec.makeMeasureSpec(px,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(px,View.MeasureSpec.EXACTLY));view.layout(0,0,px,px)
            val tv=view.findViewById<TextView>(R.id.nativeText);assertEquals(box.left,tv.left);assertEquals(box.width(),tv.width)
            val bitmap=BitmapWidgetRenderer.render(context,null,LocalDate.now(),layout,100,100)
            val xs=mutableListOf<Int>();for(y in 0 until bitmap.height) for(x in 0 until bitmap.width) if(Color.alpha(bitmap.getPixel(x,y))>200 && Color.red(bitmap.getPixel(x,y))<100) xs+=x
            if(offset==0.0) { assertTrue(xs.isNotEmpty());baseline=xs.min()..xs.max() }
            else if(kotlin.math.abs(offset)==100.0) assertTrue(xs.isEmpty())
            else { val dx=(px*offset/100).toInt();assertEquals(baseline!!.first+dx,xs.min());assertEquals(baseline!!.last+dx,xs.max()) }
            val native=Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888);view.draw(Canvas(native))
            if(kotlin.math.abs(offset)==100.0) assertTrue((0 until px).all { x -> (0 until px).all { y -> Color.alpha(native.getPixel(x,y))<=200 || Color.red(native.getPixel(x,y))>=100 } })
            native.recycle();bitmap.recycle()
        }
    }
    @Test @Config(sdk=[26]) fun nativeAndBitmapOffsetAlsoMatchOnAndroidEight() {
        nativeAndBitmapBoxesTranslateWithoutChangingSizeAndClipAtWidgetEdges()
    }
    @Test fun libraryEditorSharesOffsetControlsAndSavesWithoutAnEvent() {
        flush();val store=WidgetLibraryStore(context);val entry=store.create(WidgetLayoutStore(context).defaults())
        val intent=Intent(context,WidgetLibraryEditorActivity::class.java).putExtra(WidgetConfigActivity.EXTRA_LIBRARY_ID,entry.id)
        Robolectric.buildActivity(WidgetLibraryEditorActivity::class.java,intent).setup().use { c ->
            flush();val a=c.get()
            val field=all(a.window.decorView).filterIsInstance<EditText>().single { it.contentDescription==a.getString(R.string.ez_layout_offset_x) }
            assertTrue(field.isEnabled);assertEquals("0",field.text.toString());field.setText("42")
            val menu=PopupMenu(a,View(a)).menu;a.onCreateOptionsMenu(menu);a.onOptionsItemSelected(menu.findItem(R.id.widget_save_action));flush()
            assertEquals(42.0,store.get(entry.id)!!.document.layouts.getValue("small").elements.first().offsetX,0.0)
        }
    }
    @Test fun signedEditorValueSurvivesAlignmentRotationTabsAndSaving() {
        val (_,event)=bind()
        val intent=Intent(context,WidgetConfigActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,181)
        Robolectric.buildActivity(WidgetConfigActivity::class.java,intent).setup().use { c ->
            flush();var a=c.get()
            fun field()=all(a.window.decorView).filterIsInstance<EditText>().single { it.contentDescription==a.getString(R.string.ez_layout_offset_x) }
            var f=field();assertEquals("0",f.text.toString());assertTrue(f.inputType and InputType.TYPE_NUMBER_FLAG_SIGNED!=0)
            f.setText("-25.5");assertNull(f.error)
            val slider=all(a.window.decorView).filterIsInstance<SeekBar>().single { it.contentDescription==a.getString(R.string.ez_layout_offset_x) }
            assertEquals(2000,slider.max);assertEquals(745,slider.progress)
            val toggle=all(a.window.decorView).filterIsInstance<ToggleButton>().first();toggle.performClick();assertSame(f,field())
            f.setText("-101");assertNotNull(f.error);f.setText("-25.5")
            c.recreate();flush();a=c.get();f=field();assertEquals("-25.5",f.text.toString())
            val host=(a.findViewById<View>(android.R.id.tabs).parent.parent as TabHost)
            host.setCurrentTabByTag("medium");assertEquals("0",field().text.toString());field().setText("100")
            host.setCurrentTabByTag("small");assertEquals("-25.5",field().text.toString())
            val menu=PopupMenu(a,View(a)).menu;a.onCreateOptionsMenu(menu);a.onOptionsItemSelected(menu.findItem(R.id.widget_save_action));flush()
            val saved=WidgetLayoutStore(context).load(181,event.id)
            assertEquals(-25.5,saved.layouts.getValue("small").elements.first().offsetX,0.0)
            assertEquals(100.0,saved.layouts.getValue("medium").elements.first().offsetX,0.0)
        }
    }
    @Test fun offsetSurvivesLibraryDuplicationAndFrozenPinRequest() {
        bind();val base=WidgetLayoutStore(context).defaults()
        val doc=base.copy(layouts=base.layouts.mapValues { (_,l) -> l.copy(elements=l.elements.map { it.copy(offsetX=-34.5) }) })
        val store=WidgetLibraryStore(context);val entry=store.create(doc);val copy=store.duplicate(entry.id)
        assertEquals(doc,copy.document)
        val attempt=WidgetPinRequestSnapshot.create(WidgetPinning.NO_EVENT_ID,WidgetStyleSelection(WidgetAppearance.LIGHT,WidgetBackground.CLASSIC)).copy(customLayout=true)
        WidgetPinAttemptStore.document(context,attempt.requestToken,copy.document)
        val callback=WidgetPinRequestSnapshot.fromCallbackData(attempt.callbackData())!!
        assertEquals(WidgetPinFinalizeResult.APPLIED,WidgetPinFinalizer.finalize(context,182,callback))
        assertEquals(doc,WidgetLayoutStore(context).load(182,null))
        WidgetPinAttemptStore.clear(context,attempt.requestToken)
    }
    @Test fun invalidOffsetInBackupDoesNotModifyExistingEventsOrLibrary() {
        bind();val doc=WidgetLayoutStore(context).defaults().let { it.copy(layouts=it.layouts.mapValues { (_,l) -> l.copy(elements=l.elements.map { e -> e.copy(offsetX=20.0) }) }) }
        WidgetLibraryStore(context).create(doc)
        val service=BackupArchiveService(context);val original=service.export()
        val raw=org.json.JSONObject(original)
        val entries=raw.getJSONObject("widgetLibrary").getJSONArray("entries")
        val item=(0 until entries.length()).map { entries.getJSONObject(it) }.first { it.getJSONObject("layout").getInt("version")==4 }
        item.getJSONObject("layout").getJSONObject("layouts").getJSONObject("small").getJSONArray("elements").getJSONObject(0).put("offsetX",-101)
        assertThrows(Exception::class.java) { service.apply(raw.toString()) }
        assertEquals(original,service.export())
    }
}
