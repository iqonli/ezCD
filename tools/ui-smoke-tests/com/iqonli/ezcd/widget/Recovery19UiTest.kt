package com.iqonli.ezcd.widget
import android.app.*
import android.appwidget.*
import android.content.*
import android.graphics.Color
import android.os.*
import android.view.*
import android.widget.*
import com.iqonli.ezcd.R
import com.iqonli.ezcd.ui.*
import com.iqonli.ezcd.data.*
import com.iqonli.ezcd.countdown.*
import com.iqonli.ezcd.model.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.time.*
import java.util.concurrent.*
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33])
@LooperMode(LooperMode.Mode.PAUSED)
class Recovery19UiTest {
 private val c get()=RuntimeEnvironment.getApplication() as Application
 private fun all(v: View): List<View> = listOf(v)+if(v is ViewGroup)(0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
 private fun flush() { repeat(3) { val l=CountDownLatch(1);CountdownIo.execute { l.countDown() };assertTrue(l.await(10,TimeUnit.SECONDS));Shadows.shadowOf(Looper.getMainLooper()).idle() } }
 private fun bind() {
  flush();val e=CountdownEvent("recovery19","Date",LocalDate.now().minusDays(2),EventType.EVENT,createdAt=Instant.EPOCH);CountdownRepository(c).save(listOf(e))
  Shadows.shadowOf(AppWidgetManager.getInstance(c)).addBoundWidget(191,AppWidgetProviderInfo().apply { provider=ComponentName(c,CountdownWidgetProvider::class.java) })
  WidgetPreferences(c).save(191,e.id,WidgetAppearance.LIGHT,WidgetBackground.CLASSIC,WidgetEventSelection.FIXED);CountdownWidgetProvider.updateAllWidgets(c)
 }
 private fun service()=Robolectric.buildService(CrazyRefreshService::class.java).create().also { it.startCommand(0,1);flush() }
 @Test fun labEntryAndExactDescriptionAndPalette() {
  flush();Robolectric.buildActivity(SettingsActivity::class.java).setup().use { a -> val b=all(a.get().window.decorView).filterIsInstance<Button>();val index=b.indexOfFirst { it.text==a.get().getString(R.string.ez_laboratory) };assertTrue(index>=0);assertEquals(a.get().getString(R.string.ez_about),b[index+1].text.toString()) }
  Robolectric.buildActivity(LaboratoryActivity::class.java).setup().use { a -> assertFalse(all(a.get().window.decorView).filterIsInstance<Switch>().single().isChecked);assertEquals(1,all(a.get().window.decorView).filterIsInstance<EventColorChoices>().size) }
  for(tag in listOf("zh-Hans","zh-Hant","en")) { val local=c.createConfigurationContext(android.content.res.Configuration(c.resources.configuration).apply { setLocale(java.util.Locale.forLanguageTag(tag)) });assertEquals("Crazy Mode",local.getString(R.string.ez_crazy_name));if(tag=="zh-Hans") assertEquals("开启后，将以最高规格刷新桌面小组件",local.getString(R.string.ez_crazy_description)) }
 }
 @Test fun defaultModeDoesNotStartExperimentalService() { bind();WidgetUpdateScheduler.ensureScheduled(c);flush();assertFalse(CrazyMode.enabled(c));assertNull(Shadows.shadowOf(c).nextStartedService) }
 @Test fun pollRecoversDateEvenWithoutTimeBroadcast() {
  bind();CrazyMode.setEnabled(c,true);val s=service()
  try { WidgetMidnightRefresh.rendered(c,CountdownTimeSnapshot(LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault())));Shadows.shadowOf(Looper.getMainLooper()).idleFor(5,TimeUnit.SECONDS);flush();assertFalse(WidgetMidnightRefresh.stale(c,CountdownTime.snapshot()));assertTrue(CrazyRefreshService.active);assertNotNull(Shadows.shadowOf(s.get()).lastForegroundNotification);assertNull(Shadows.shadowOf(c).nextStartedActivity) }
  finally { s.destroy();CrazyMode.setEnabled(c,false) }
 }
 @Test fun screenOffPausesAndScreenOnCatchesUp() {
  bind();CrazyMode.setEnabled(c,true);val s=service()
  try { Shadows.shadowOf(c.getSystemService(PowerManager::class.java)).setIsInteractive(false);c.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF));flush();WidgetMidnightRefresh.rendered(c,CountdownTimeSnapshot(LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault())));Shadows.shadowOf(Looper.getMainLooper()).idleFor(10,TimeUnit.SECONDS);flush();assertTrue(WidgetMidnightRefresh.stale(c,CountdownTime.snapshot()));Shadows.shadowOf(c.getSystemService(PowerManager::class.java)).setIsInteractive(true);c.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON));flush();assertFalse(WidgetMidnightRefresh.stale(c,CountdownTime.snapshot())) }
  finally { s.destroy();CrazyMode.setEnabled(c,false) }
 }
 @Test fun shutdownLeavesBaselineJobAndRemovesForegroundNotification() { bind();CrazyMode.setEnabled(c,true);val s=service();s.destroy();CrazyMode.setEnabled(c,false);flush();assertFalse(CrazyRefreshService.active);assertTrue(Shadows.shadowOf(s.get()).isForegroundStopped);assertNotNull(c.getSystemService(android.app.job.JobScheduler::class.java).getPendingJob(WidgetRefreshJob.JOB_ID)) }
 @Test fun themeRestoresDefaultAndDoesNotLoseDraft() {
  Robolectric.buildActivity(LaboratoryActivity::class.java).setup().use { a -> val root=all(a.get().window.decorView).filterIsInstance<Switch>().single().parent as LinearLayout;val input=EditText(a.get()).apply { setText("draft");backgroundTintList=android.content.res.ColorStateList.valueOf(Color.MAGENTA) };root.addView(input);ThemeColors.apply(a.get());ThemeColors.save(c,Color.RED);ThemeColors.apply(a.get());assertEquals(Color.RED,input.backgroundTintList!!.defaultColor);assertEquals("draft",input.text.toString());ThemeColors.save(c,null);ThemeColors.apply(a.get());assertEquals(Color.MAGENTA,input.backgroundTintList!!.defaultColor) }
 }
 @Test fun lightThemeControlsRemainVisible() { Robolectric.buildActivity(LaboratoryActivity::class.java).setup().use { a -> val toggle=all(a.get().window.decorView).filterIsInstance<Switch>().single();for(color in listOf(Color.WHITE,Color.YELLOW)) { ThemeColors.save(c,color);ThemeColors.apply(a.get());val tint=toggle.thumbTintList!!.getColorForState(intArrayOf(android.R.attr.state_enabled,android.R.attr.state_checked),Color.WHITE);assertNotEquals(color,tint);assertEquals(color,ThemeColors.custom(c)) };ThemeColors.save(c,null) } }
 @Test @Config(sdk=[26]) fun foregroundServiceRunsOnAndroidEight() { bind();CrazyMode.setEnabled(c,true);val s=service();try { assertNotNull(Shadows.shadowOf(s.get()).lastForegroundNotification) } finally { s.destroy();CrazyMode.setEnabled(c,false) } }
 @Test @Config(sdk=[35]) fun foregroundServiceDeclaresRecentAndroidType() { bind();CrazyMode.setEnabled(c,true);val s=service();try { assertEquals(android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,s.get().foregroundServiceType) } finally { s.destroy();CrazyMode.setEnabled(c,false) } }
}
