// Copyright (c) 2026 IQ Online Studio. MIT.
package com.iqonli.ezcd.ui
import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.view.*
import android.widget.*
import com.iqonli.ezcd.R
import com.iqonli.ezcd.model.OpaqueColor
import java.util.WeakHashMap
/** Preserve native default tints; apply arbitrary RGB without regenerating resource themes. */
internal object ThemeColors {
 private data class Saved(val bg: ColorStateList?,val text: ColorStateList?,val button: ColorStateList?,val thumb: ColorStateList?,val track: ColorStateList?,val progress: ColorStateList?,val secondary: ColorStateList?,val progressBg: ColorStateList?,val indeterminate: ColorStateList?,val image: ColorStateList?,var token: Int?=null,var applied: Boolean=false)
 private val views=WeakHashMap<View,Saved>();private val windows=WeakHashMap<Window,Boolean>()
 fun custom(c: Context): Int?=c.getSharedPreferences("ezcd_lab",0).let { if(it.contains("theme_color")) it.getInt("theme_color",OpaqueColor.BLUE) else null }
 fun accent(c: Context)=custom(c) ?: OpaqueColor.BLUE
 fun save(c: Context,color: Int?) { c.getSharedPreferences("ezcd_lab",0).edit().apply { if(color==null) remove("theme_color") else putInt("theme_color",color or 0xFF000000.toInt()) }.apply() }
 fun actionColor(c: Context)=custom(c)?.let { readable(it,4.5) } ?: 0xFF1976D2.toInt()
 private fun readable(color: Int,minimum: Double): Int {
  var value=color
  repeat(20) {
   val p=OpaqueColor.channels(value).map { (it/255.0).let { v -> if(v<=.04045) v/12.92 else Math.pow((v+.055)/1.055,2.4) } }
   if(1.05/(p[0]*.2126+p[1]*.7152+p[2]*.0722+.05)>=minimum) return value
   value=OpaqueColor.channels(value).let { OpaqueColor.rgb((it[0]*.85).toInt(),(it[1]*.85).toInt(),(it[2]*.85).toInt()) }
  };return value
 }
 private fun states(c: Int)=ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf()),intArrayOf((c and 0xFFFFFF) or 0x61000000,c))
 fun watch(a: Activity) { val w=a.window;if(windows.put(w,true)==null) w.decorView.viewTreeObserver.addOnGlobalLayoutListener { apply(a) };apply(a) }
 fun apply(a: Activity) { val color=custom(a);val bar=color?.let { readable(it,4.5) } ?: 0xFF1976D2.toInt();a.window.statusBarColor=bar;a.window.navigationBarColor=bar;applyTree(a.window.decorView,color) }
 fun applyTree(root: View,color: Int?=custom(root.context)) {
  val control=color?.let { readable(it,3.0) }
  fun visit(v: View) {
   if(v.getTag(R.id.theme_skip)==true || v.getTag(R.id.font_ui_skip)==true) return
   if(v is CompoundButton || v is ProgressBar || v is EditText || v is Button || v.getTag(R.id.theme_fab)==true || v.getTag(R.id.theme_icon)==true || v.getTag(R.id.theme_text)==true) {
    val s=views.getOrPut(v) { Saved(v.backgroundTintList,(v as? TextView)?.textColors,(v as? CompoundButton)?.buttonTintList,(v as? Switch)?.thumbTintList ?: (v as? AbsSeekBar)?.thumbTintList,(v as? Switch)?.trackTintList,(v as? ProgressBar)?.progressTintList,(v as? ProgressBar)?.secondaryProgressTintList,(v as? ProgressBar)?.progressBackgroundTintList,(v as? ProgressBar)?.indeterminateTintList,(v as? ImageView)?.imageTintList) }
    if(!s.applied || s.token!=color) {
     if(color!=null || s.applied) {
      val tint=control?.let(::states)
      when(v) {
       is Switch -> {
        v.thumbTintList=if(control==null) s.thumb else ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf(android.R.attr.state_checked),intArrayOf()),intArrayOf(0xFFDDDDDD.toInt(),control,0xFFBDBDBD.toInt()))
        v.trackTintList=if(control==null) s.track else ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked),intArrayOf()),intArrayOf((control and 0xFFFFFF) or 0x66000000,0x55777777))
       }
       is CompoundButton -> v.buttonTintList=if(control==null) s.button else ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf(android.R.attr.state_checked),intArrayOf()),intArrayOf(0xFFBDBDBD.toInt(),control,0xFF777777.toInt()))
       is ProgressBar -> { v.progressTintList=tint ?: s.progress;v.secondaryProgressTintList=tint ?: s.secondary;v.indeterminateTintList=tint ?: s.indeterminate;v.progressBackgroundTintList=if(control==null) s.progressBg else ColorStateList.valueOf((control and 0xFFFFFF) or 0x33000000);if(v is AbsSeekBar) v.thumbTintList=tint ?: s.thumb }
       is EditText -> v.backgroundTintList=tint ?: s.bg
       is Button -> if(v.id in listOf(android.R.id.button1,android.R.id.button2,android.R.id.button3)) v.setTextColor(if(color==null) s.text else states(readable(color,4.5)))
      }
      if(v.getTag(R.id.theme_fab)==true) { v.backgroundTintList=if(color==null) s.bg else ColorStateList.valueOf(color);if(v is TextView) v.setTextColor(if(color==null) s.text else ColorStateList.valueOf(OpaqueColor.foreground(color))) }
      if(v is ImageView && v.getTag(R.id.theme_icon)==true) v.imageTintList=if(color==null) s.image else states(readable(color,4.5))
      if(v is TextView && v.getTag(R.id.theme_text)==true) v.setTextColor(if(color==null) s.text else states(readable(color,4.5)))
     };s.token=color;s.applied=true
    }
   }
   if(v is ViewGroup) for(i in 0 until v.childCount) visit(v.getChildAt(i))
  };visit(root)
 }
}
