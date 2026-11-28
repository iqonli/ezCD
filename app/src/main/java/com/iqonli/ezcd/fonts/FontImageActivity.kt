// Copyright (c) 2026 IQ Online Studio. MIT.
package com.iqonli.ezcd.fonts

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.*
import android.text.*
import android.view.Gravity
import android.view.ViewGroup
import android.widget.*
import com.iqonli.ezcd.R
import com.iqonli.ezcd.ui.*
import com.iqonli.ezcd.widget.AlphaCheckerboard

class FontImageActivity: BaseActivity() {
    private lateinit var config: FontImageConfig
    private lateinit var image: ImageView
    private lateinit var saveButton: Button
    private lateinit var styleBody: LinearLayout
    private lateinit var foregroundChoices: EventColorChoices
    private lateinit var backgroundChoices: EventColorChoices
    private var family: List<ImportedFont> = emptyList()
    private var font: ImportedFont?=null
    private var bitmap: Bitmap?=null
    @Volatile private var generation=0
    private var saving=false
    private var validWeight=true
    private var validSize=true
    private val handler=Handler(Looper.getMainLooper())
    private val redraw=Runnable { render() }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state);title=getString(R.string.ez_font_image)
        val id=intent.getStringExtra(FontPreviewActivity.EXTRA_FONT_ID).orEmpty()
        val prefs=getSharedPreferences(PREFS,MODE_PRIVATE)
        val same=prefs.getString("font",null)==id
        config=FontImageConfig(id,state?.getString("text") ?: prefs.getString("text",null) ?: getString(R.string.ez_font_image_text),
            state?.getInt("size") ?: if(prefs.contains("size")) prefs.getInt("size",100) else intent.getIntExtra("size",100),
            state?.getInt("weight") ?: if(same) prefs.getInt("weight",400) else 400,
            state?.getBoolean("italic") ?: prefs.getBoolean("italic",false),
            state?.getInt("foreground") ?: prefs.getInt("foreground",0xFF000000.toInt()),state?.getInt("background") ?: prefs.getInt("background",0),
            state?.getBoolean("foregroundDefault") ?: prefs.getBoolean("foregroundDefault",true),state?.getBoolean("backgroundDefault") ?: prefs.getBoolean("backgroundDefault",true),
            state?.getBoolean("foregroundCustom") ?: prefs.getBoolean("foregroundCustom",false),state?.getBoolean("backgroundCustom") ?: prefs.getBoolean("backgroundCustom",false))
        val body=NativeUi.page(this)
        image=ImageView(this).apply { setTag(R.id.font_ui_skip,true);setPadding(0,0,0,0);scaleType=ImageView.ScaleType.FIT_XY }
        body.addView(HorizontalScrollView(this).apply {
            setTag(R.id.theme_skip,true);background=AlphaCheckerboard();isHorizontalScrollBarEnabled=false;isFillViewport=false;addView(image,ViewGroup.LayoutParams(-2,-2))
        },LinearLayout.LayoutParams(-1,-2))
        body.addView(EditText(this).apply {
            setText(config.text);contentDescription=getString(R.string.ez_font_image_text)
            inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            watch(this) { config=config.copy(text=it);schedule() }
        },LinearLayout.LayoutParams(-1,-2))
        val sizeRow=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL };body.addView(sizeRow)
        NativeUi.label(sizeRow,getString(R.string.ez_font_custom_size_hint),14f).layoutParams=LinearLayout.LayoutParams(0,-2,1f)
        val sizeField=EditText(this).apply {
            inputType=android.text.InputType.TYPE_CLASS_NUMBER;setSingleLine(true)
            setText(config.size.toString());contentDescription=getString(R.string.ez_font_custom_size_hint)
        }
        sizeRow.addView(sizeField,LinearLayout.LayoutParams(0,-2,1f))
        val sizeSlider=SeekBar(this).apply { max=511;progress=config.size.coerceIn(1,512)-1 };body.addView(sizeSlider)
        watch(sizeField) { raw ->
            val n=raw.toIntOrNull();validSize=n!=null && n in 1..512
            sizeField.error=if(validSize) null else getString(R.string.ez_font_custom_size_error)
            if(n!=null && validSize) { config=config.copy(size=n);sizeSlider.progress=n-1;schedule() }
            else saveButton.isEnabled=false
        }
        sizeSlider.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b: SeekBar?,p: Int,user: Boolean) { if(user) sizeField.setText((p+1).toString()) }
            override fun onStartTrackingTouch(b: SeekBar?)=Unit
            override fun onStopTrackingTouch(b: SeekBar?)=Unit
        })
        styleBody=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL };body.addView(styleBody)
        NativeUi.label(body,getString(R.string.ez_layout_text_color))
        foregroundChoices=EventColorChoices(this,config.foreground,allowAlpha=true,isDefault=config.foregroundDefault,custom=config.foregroundCustom,defaultColor=0xFF000000.toInt()) { value,default -> config=config.copy(foreground=value,foregroundDefault=default,foregroundCustom=foregroundChoices.customSelected);schedule() };body.addView(foregroundChoices)
        NativeUi.label(body,getString(R.string.ez_font_image_background))
        backgroundChoices=EventColorChoices(this,config.background,pastel=true,allowAlpha=true,isDefault=config.backgroundDefault,custom=config.backgroundCustom,defaultColor=0) { value,default -> config=config.copy(background=value,backgroundDefault=default,backgroundCustom=backgroundChoices.customSelected);schedule() };body.addView(backgroundChoices)
        saveButton=NativeUi.button(body,getString(R.string.ez_font_image_save)) { save() }.apply { isEnabled=false }
        val app=applicationContext
        FontIo.submit({ FontRuntime.preview(app,id).first to FontRuntime.fonts(app) }) { result ->
            if(isDestroyed || isFinishing) return@submit
            result.onSuccess { (f,fonts) ->
                font=f;family=FontRuntime.family(fonts,id)
                if(state==null && !same) config=config.copy(weight=FontStyle.weight(f),italic=if(prefs.contains("italic")) config.italic else FontStyle.italic(f))
                buildStyle();schedule()
            }.onFailure { NativeUi.message(this,getString(R.string.ez_font_load_error)) }
        }
    }
    private fun buildStyle() {
        validWeight=true;styleBody.removeAllViews()
        val match=FontRuntime.match(family,config.weight,config.italic)
        val upright=family.any { !FontStyle.italic(it) || it.metadata.axes.any { a -> a.tag in setOf("ital","slnt") && 0f in a.minimum..a.maximum } }
        if(!upright) config=config.copy(italic=true)
        styleBody.addView(CheckBox(this).apply {
            text=getString(if(config.italic && match?.syntheticItalic==true) R.string.ez_font_italic_synthetic else R.string.ez_font_italic)
            isChecked=config.italic;isEnabled=upright
            setOnCheckedChangeListener { _,v -> config=config.copy(italic=v);buildStyle();schedule() }
        })
        val row=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL };styleBody.addView(row)
        NativeUi.label(row,getString(R.string.ez_layout_weight),14f).layoutParams=LinearLayout.LayoutParams(0,-2,1f)
        val axis=match?.font?.metadata?.axes?.firstOrNull { it.tag=="wght" }
        if(axis==null) {
            val weights=family.filter { FontStyle.italic(it)==config.italic }.ifEmpty { family }.map(FontStyle::weight).distinct().sorted()
            if(weights.isEmpty()) return
            config=config.copy(weight=weights.minBy { kotlin.math.abs(it-config.weight) })
            NativeUi.spinner(row,weights.map(Int::toString)).apply {
                layoutParams=LinearLayout.LayoutParams(0,-2,1f);setSelection(weights.indexOf(config.weight))
                onItemSelectedListener=SimpleItemSelectedListener { config=config.copy(weight=weights[selectedItemPosition]);schedule() }
            }
        } else {
            val min=axis.minimum.toInt().coerceIn(1,1000);val max=axis.maximum.toInt().coerceIn(min,1000)
            config=config.copy(weight=config.weight.coerceIn(min,max))
            val field=EditText(this).apply { inputType=android.text.InputType.TYPE_CLASS_NUMBER;setSingleLine(true);setText(config.weight.toString());contentDescription=getString(R.string.ez_layout_weight) }
            NativeUi.button(row,"-100") { field.setText((config.weight-100).coerceAtLeast(min).toString()) }.layoutParams=LinearLayout.LayoutParams(0,-2,1f)
            row.addView(field,LinearLayout.LayoutParams(0,-2,1f))
            NativeUi.button(row,"+100") { field.setText((config.weight+100).coerceAtMost(max).toString()) }.layoutParams=LinearLayout.LayoutParams(0,-2,1f)
            val slider=SeekBar(this).apply { this.max=max-min;progress=config.weight-min };styleBody.addView(slider)
            watch(field) { raw ->
                val n=raw.toIntOrNull();validWeight=n!=null && n in min..max;saveButton.isEnabled=validWeight && validSize && bitmap!=null && !saving;field.error=if(n==null || n !in min..max) "$min–$max" else null
                if(n!=null && n in min..max) { config=config.copy(weight=n);slider.progress=n-min;schedule() }
            }
            slider.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(b: SeekBar?,p: Int,user: Boolean) { if(user) field.setText((p+min).toString()) }
                override fun onStartTrackingTouch(b: SeekBar?)=Unit
                override fun onStopTrackingTouch(b: SeekBar?)=Unit
            })
        }
    }
    private fun schedule() { if(font==null) return;generation++;saveButton.isEnabled=false;handler.removeCallbacks(redraw);handler.postDelayed(redraw,16) }
    private fun render() {
        val token=generation;val snapshot=config;val app=applicationContext
        FontIo.submit({ if(token!=generation) null else FontImageRenderer.render(app,snapshot) }) { result ->
            if(isDestroyed || token!=generation) { result.getOrNull()?.recycle();return@submit }
            val old=bitmap;bitmap=result.getOrNull()
            image.setImageBitmap(bitmap);image.layoutParams=image.layoutParams.apply { width=bitmap?.width ?: 1;height=bitmap?.height ?: 1 };old?.recycle()
            saveButton.isEnabled=bitmap!=null && !saving && validWeight && validSize
        }
    }
    private fun save() {
        if(saving || bitmap==null || !validWeight || !validSize) return
        if(Build.VERSION.SDK_INT<29 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)!=PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),71);return
        }
        val snapshot=config;val selected=font ?: return;val app=applicationContext
        saving=true;saveButton.isEnabled=false
        FontIo.submit({
            val rendered=FontImageRenderer.render(app,snapshot)
            try {
                val name=FontImageRenderer.fileName(selected.metadata.family,snapshot.size,snapshot.weight,snapshot.italic,System.currentTimeMillis()/1000)
                FontImageRenderer.save(app,rendered,name)
                // Export settings are local UI state, deliberately absent from BackupArchiveService.
                check(app.getSharedPreferences(PREFS,MODE_PRIVATE).edit().putString("font",snapshot.fontId).putString("text",snapshot.text)
                    .putInt("size",snapshot.size).putInt("weight",snapshot.weight).putBoolean("italic",snapshot.italic)
                    .putInt("foreground",snapshot.foreground).putInt("background",snapshot.background)
                    .putBoolean("foregroundDefault",snapshot.foregroundDefault).putBoolean("backgroundDefault",snapshot.backgroundDefault)
                    .putBoolean("foregroundCustom",snapshot.foregroundCustom).putBoolean("backgroundCustom",snapshot.backgroundCustom).commit())
            } finally { rendered.recycle() }
        }) { result ->
            if(isDestroyed) return@submit
            saving=false;saveButton.isEnabled=bitmap!=null && validWeight && validSize
            NativeUi.message(this,getString(if(result.isSuccess) R.string.ez_font_image_saved else R.string.ez_font_image_error))
        }
    }
    @Deprecated("Native permission API") override fun onRequestPermissionsResult(request: Int,permissions: Array<out String>,results: IntArray) {
        super.onRequestPermissionsResult(request,permissions,results)
        if(request==71) { if(results.firstOrNull()==PackageManager.PERMISSION_GRANTED) save() else NativeUi.message(this,getString(R.string.ez_font_image_error)) }
    }
    override fun onSaveInstanceState(out: Bundle) {
        out.putString("text",config.text);out.putInt("size",config.size);out.putInt("weight",config.weight);out.putBoolean("italic",config.italic)
        out.putBoolean("foregroundDefault",config.foregroundDefault);out.putBoolean("backgroundDefault",config.backgroundDefault)
        out.putBoolean("foregroundCustom",config.foregroundCustom);out.putBoolean("backgroundCustom",config.backgroundCustom)
        out.putInt("foreground",config.foreground);out.putInt("background",config.background);super.onSaveInstanceState(out)
    }
    override fun onDestroy() { generation++;handler.removeCallbacksAndMessages(null);image.setImageDrawable(null);bitmap?.recycle();bitmap=null;super.onDestroy() }
    companion object {
        private const val PREFS="font_image_export"
        private fun watch(field: EditText,changed: (String)->Unit) { field.addTextChangedListener(object: TextWatcher {
            override fun beforeTextChanged(s: CharSequence?,start: Int,count: Int,after: Int)=Unit
            override fun onTextChanged(s: CharSequence?,start: Int,before: Int,count: Int) { changed(s?.toString().orEmpty()) }
            override fun afterTextChanged(s: Editable?)=Unit
        }) }
    }
}
