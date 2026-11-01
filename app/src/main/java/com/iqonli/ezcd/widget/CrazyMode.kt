// Copyright (c) 2026 IQ Online Studio. MIT.
package com.iqonli.ezcd.widget
import android.content.*
import android.appwidget.AppWidgetManager
import android.os.*
internal object CrazyMode {
 private val main=Handler(Looper.getMainLooper())
 fun enabled(c: Context)=c.getSharedPreferences("ezcd_lab",0).getBoolean("crazy",false)
 fun setEnabled(c: Context,v: Boolean) { c.getSharedPreferences("ezcd_lab",0).edit().putBoolean("crazy",v).apply() }
 fun hasWidgets(c: Context)=AppWidgetManager.getInstance(c).getAppWidgetIds(ComponentName(c,CountdownWidgetProvider::class.java)).isNotEmpty()
 fun sync(c: Context,refreshNotification: Boolean=false): Boolean {
  val app=c.applicationContext;val intent=Intent(app,CrazyRefreshService::class.java)
  if(!enabled(app) || !hasWidgets(app)) { app.stopService(intent);return true }
  return runCatching {
   if(!CrazyRefreshService.active) app.startForegroundService(intent)
   else if(refreshNotification) app.startService(intent.setAction(CrazyRefreshService.ACTION_LANGUAGE))
   true
  }.getOrElse { WidgetMidnightRefresh.failure(app,"crazy-start",it);false }
 }
 fun syncOnMain(c: Context) { main.post { sync(c) } }
}
internal class CrazyRefreshPolicy {
 private var wall: Long?=null;private var elapsed=0L;private var key: String?=null;private var rendered: Long?=null
 fun clockChanged(now: Long,uptime: Long): Boolean { val old=wall;val changed=old!=null && kotlin.math.abs((now-old)-(uptime-elapsed))>2000;wall=now;elapsed=uptime;return changed }
 fun shouldRender(dateKey: String,uptime: Long,stale: Boolean,force: Boolean)=force || stale || key!=dateKey || rendered==null || uptime-rendered!!>=RENDER_INTERVAL
 fun rendered(dateKey: String,uptime: Long) { key=dateKey;rendered=uptime }
 companion object { const val CHECK_INTERVAL=5000L;const val RENDER_INTERVAL=60000L }
}
