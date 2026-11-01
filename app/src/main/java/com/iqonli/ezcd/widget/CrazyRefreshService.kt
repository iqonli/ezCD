// Copyright (c) 2026 IQ Online Studio. MIT.
package com.iqonli.ezcd.widget
import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.os.*
import com.iqonli.ezcd.R
import com.iqonli.ezcd.countdown.CountdownTime
import com.iqonli.ezcd.data.*
import com.iqonli.ezcd.notification.*
import com.iqonli.ezcd.ui.*
/** Opt-in visible service; no wake lock or rapid wake-up alarms. */
class CrazyRefreshService: Service() {
 private val main=Handler(Looper.getMainLooper());private val policy=CrazyRefreshPolicy()
 @Volatile private var destroyed=false
 private var ready=false;private var working=false;private var forcePending=false;private var rebasePending=false;private var sourcePending: String?=null
 private fun interactive()=getSystemService(PowerManager::class.java).isInteractive
 private val tick=object: Runnable { override fun run() {
  if(destroyed) return
  if(!CrazyMode.enabled(this@CrazyRefreshService) || !CrazyMode.hasWidgets(this@CrazyRefreshService)) { stopSelf();return }
  if(interactive()) { request("poll");main.postDelayed(this,CrazyRefreshPolicy.CHECK_INTERVAL) }
 } }
 private fun arm() { main.removeCallbacks(tick);if(interactive()) main.postDelayed(tick,CrazyRefreshPolicy.CHECK_INTERVAL) }
 private val receiver=object: BroadcastReceiver() { override fun onReceive(c: Context,i: Intent) {
  when(i.action) {
   Intent.ACTION_SCREEN_OFF -> main.removeCallbacks(tick)
   Intent.ACTION_SCREEN_ON,Intent.ACTION_USER_PRESENT -> { request("screen",true);arm() }
   Intent.ACTION_TIME_CHANGED,Intent.ACTION_TIMEZONE_CHANGED,Intent.ACTION_DATE_CHANGED -> { request("time",true,true);arm() }
   Intent.ACTION_LOCALE_CHANGED -> { notification();request("locale",true) }
   else -> if(interactive()) { request("signal");arm() }
  }
 } }
 override fun onCreate() {
  super.onCreate()
  try { notification() } catch(e: Exception) { WidgetMidnightRefresh.failure(this,"crazy-foreground",e);stopSelf();return }
  active=true
  val filter=IntentFilter().apply { listOf(Intent.ACTION_TIME_CHANGED,Intent.ACTION_TIMEZONE_CHANGED,Intent.ACTION_DATE_CHANGED,Intent.ACTION_TIME_TICK,Intent.ACTION_SCREEN_ON,Intent.ACTION_SCREEN_OFF,Intent.ACTION_USER_PRESENT,Intent.ACTION_LOCALE_CHANGED,PowerManager.ACTION_POWER_SAVE_MODE_CHANGED,PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED).forEach(::addAction) }
  // All filter entries are protected system broadcasts; no app control broadcasts.
  registerReceiver(receiver,filter);ready=true
 }
 override fun onStartCommand(i: Intent?,flags: Int,id: Int): Int {
  if(!ready || !CrazyMode.enabled(this) || !CrazyMode.hasWidgets(this)) { stopSelf();return START_NOT_STICKY }
  if(i?.action==ACTION_LANGUAGE) { notification();arm();return START_STICKY }
  request("start",true);arm();return START_STICKY
 }
 private fun request(source: String,force: Boolean=false,rebase: Boolean=false) {
  if(destroyed || !CrazyMode.enabled(this)) return
  sourcePending=source;forcePending=forcePending || force;rebasePending=rebasePending || rebase
  if(working) return
  val reason=sourcePending!!;val forced=forcePending;val rebased=rebasePending
  sourcePending=null;forcePending=false;rebasePending=false;working=true
  CountdownIo.execute {
   try {
    if(!destroyed && CrazyMode.enabled(this) && CrazyMode.hasWidgets(this)) {
     val s=CountdownTime.snapshot();val elapsed=SystemClock.elapsedRealtime()
     val changed=policy.clockChanged(s.now.toInstant().toEpochMilli(),elapsed);val key=s.today.toString()+"@"+s.zone.id
     if(policy.shouldRender(key,elapsed,WidgetMidnightRefresh.stale(this,s),forced || changed)) {
      WidgetMidnightRefresh.attempt(this,"crazy:$reason")
      try { CountdownWidgetProvider.updateAllWidgets(this,s);policy.rendered(key,SystemClock.elapsedRealtime()) }
      finally { if(changed || rebased) WidgetUpdateScheduler.cancel(this);WidgetUpdateScheduler.ensureScheduled(this) }
      val loaded=CountdownRepository(this).loadResult()
      if(loaded is CountdownLoadResult.Success) ArrivalNotifier.reconcileVisibleNotifications(this,loaded.events,s)
      if(changed || rebased) ArrivalNotificationScheduler.invalidatePlan()
      ArrivalNotificationScheduler.ensureScheduled(this,s)
     }
    }
   } catch(e: Exception) { WidgetMidnightRefresh.failure(this,"crazy:$reason",e) }
   finally { main.post { working=false;if(!destroyed && sourcePending!=null) request(sourcePending!!) } }
  }
 }
 private fun notification() {
  val c=LanguageManager.localizedContext(this);val manager=getSystemService(NotificationManager::class.java)
  manager.createNotificationChannel(NotificationChannel("crazy_widget_refresh",c.getString(R.string.ez_crazy_name),NotificationManager.IMPORTANCE_LOW).apply { setSound(null,null);enableVibration(false);setShowBadge(false) })
  val open=PendingIntent.getActivity(this,19001,Intent(this,LaboratoryActivity::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
  val n=Notification.Builder(this,"crazy_widget_refresh").setSmallIcon(R.drawable.ic_event_star).setContentTitle(c.getString(R.string.ez_crazy_name)).setContentText(c.getString(R.string.ez_crazy_notification)).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false).setContentIntent(open).setCategory(Notification.CATEGORY_SERVICE).build()
  if(Build.VERSION.SDK_INT>=34) startForeground(19001,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(19001,n)
 }
 override fun onBind(i: Intent?): IBinder?=null
 override fun onDestroy() { destroyed=true;active=false;main.removeCallbacksAndMessages(null);if(ready) unregisterReceiver(receiver);stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy() }
 companion object { const val ACTION_LANGUAGE="com.iqonli.ezcd.widget.CRAZY_LANGUAGE";@Volatile internal var active=false;private set }
}
