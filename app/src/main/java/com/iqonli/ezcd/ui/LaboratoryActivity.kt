// Copyright (c) 2026 IQ Online Studio. MIT.
package com.iqonli.ezcd.ui
import android.Manifest
import android.content.pm.PackageManager
import android.os.*
import android.view.Gravity
import android.widget.*
import com.iqonli.ezcd.R
import com.iqonli.ezcd.model.OpaqueColor
import com.iqonli.ezcd.widget.CrazyMode
class LaboratoryActivity: BaseActivity() {
 private lateinit var toggle: Switch
 private var updating=false
 override fun onCreate(state: Bundle?) {
  super.onCreate(state);title=getString(R.string.ez_laboratory)
  val body=NativeUi.page(this);NativeUi.label(body,getString(R.string.ez_theme_color))
  val selected=ThemeColors.custom(this)
  body.addView(EventColorChoices(this,selected ?: OpaqueColor.BLUE,isDefault=selected==null,defaultColor=OpaqueColor.BLUE) { color,default -> ThemeColors.save(this,if(default) null else color);ThemeColors.apply(this);invalidateOptionsMenu() },LinearLayout.LayoutParams(-1,-2))
  NativeUi.label(body,getString(R.string.ez_crazy_name))
  val row=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL }
  row.addView(TextView(this).apply { text=getString(R.string.ez_crazy_description);textSize=16f;setPadding(NativeUi.dp(context,4),NativeUi.dp(context,8),NativeUi.dp(context,12),NativeUi.dp(context,8)) },LinearLayout.LayoutParams(0,-2,1f))
  toggle=Switch(this).apply { contentDescription=getString(R.string.ez_crazy_name);isChecked=CrazyMode.enabled(this@LaboratoryActivity);minWidth=NativeUi.dp(context,48);minHeight=NativeUi.dp(context,48);setOnCheckedChangeListener { _,checked -> if(!updating) change(checked) } }
  row.addView(toggle,LinearLayout.LayoutParams(-2,-2));body.addView(row)
 }
 override fun onResume() { super.onResume();updating=true;toggle.isChecked=CrazyMode.enabled(this);updating=false }
 private fun change(enabled: Boolean) {
  CrazyMode.setEnabled(this,enabled)
  if(!CrazyMode.sync(this) && enabled) { CrazyMode.setEnabled(this,false);updating=true;toggle.isChecked=false;updating=false;NativeUi.message(this,getString(R.string.ez_crazy_start_failed));return }
  if(enabled && Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),19)
 }
}
