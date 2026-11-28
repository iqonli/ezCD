// Copyright (c) 2026 IQ Online Studio. MIT.
package com.iqonli.ezcd.fonts

import android.content.*
import android.graphics.*
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.media.MediaScannerConnection
import android.text.*
import java.io.File
import kotlin.math.ceil

internal data class FontImageConfig(val fontId: String,val text: String,val size: Int,val weight: Int,val italic: Boolean,val foreground: Int,val background: Int,val foregroundDefault: Boolean=true,val backgroundDefault: Boolean=true,val foregroundCustom: Boolean=false,val backgroundCustom: Boolean=false)
internal object FontImageRenderer {
    // Measure actual painted ink before adding the chosen background. Font metrics alone
    // retain ascender/descender whitespace and miss some italic/fallback overhangs.
    fun render(context: Context,c: FontImageConfig): Bitmap {
        require(c.fontId.isEmpty() || FontRuntime.fonts(context).any { it.id==c.fontId }) { "Font was removed" }
        require(c.size in 1..512)
        require(c.text.isNotBlank()) { "No visible text" }
        val p=FontRuntime.paint(context,c.fontId,c.weight,c.italic).apply { textSize=c.size*context.resources.displayMetrics.scaledDensity;color=Color.WHITE }
        val width=ceil(Layout.getDesiredWidth(c.text,p).toDouble()).toInt().coerceAtLeast(1)
        require(width<=32768) { "Image too large" }
        val guard=ceil(p.textSize*2.0).toInt().coerceAtLeast(8)
        val layout=StaticLayout.Builder.obtain(c.text,0,c.text.length,p,width).setIncludePad(false).build()
        val w=width.toLong()+guard*2L;val h=layout.height.toLong()+guard*2L
        require(w<=32768 && h<=32768 && w*h<=16_777_216) { "Image too large" }
        val mask=Bitmap.createBitmap(w.toInt(),h.toInt(),Bitmap.Config.ARGB_8888)
        val bounds=Rect(mask.width,mask.height,0,0)
        try {
            Canvas(mask).apply { translate(guard.toFloat(),guard.toFloat());layout.draw(this) }
            val row=IntArray(mask.width)
            for(y in 0 until mask.height) {
                mask.getPixels(row,0,mask.width,0,y,mask.width,1)
                for(x in row.indices) if(row[x] ushr 24!=0) bounds.union(x,y,x+1,y+1)
            }
            require(!bounds.isEmpty) { "No visible text" }
            return Bitmap.createBitmap(bounds.width(),bounds.height(),Bitmap.Config.ARGB_8888).apply {
                density=Bitmap.DENSITY_NONE
                p.color=c.foreground
                Canvas(this).apply { drawColor(c.background,PorterDuff.Mode.SRC);translate((guard-bounds.left).toFloat(),(guard-bounds.top).toFloat());layout.draw(this) }
            }
        } finally { mask.recycle() }
    }
    fun fileName(name: String,size: Int,weight: Int,italic: Boolean,seconds: Long): String {
        val safe=name.replace(Regex("[\\x00-\\x1F<>:\"/\\\\|?*]"),"_").trim().ifBlank { "font" }
        val bounded=StringBuilder();var bytes=0
        val points=safe.codePoints().iterator()
        while(points.hasNext()) { val part=String(Character.toChars(points.nextInt()));val count=part.toByteArray(Charsets.UTF_8).size;if(bytes+count>160) break;bounded.append(part);bytes+=count }
        val style=if(italic) "-italic" else ""
        return "ezCD-$bounded-$size-$weight$style-$seconds.png"
    }
    fun save(context: Context,bitmap: Bitmap,name: String): Uri {
        if(Build.VERSION.SDK_INT>=29) {
            val resolver=context.contentResolver
            val uri=checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME,name);put(MediaStore.Images.Media.MIME_TYPE,"image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH,Environment.DIRECTORY_PICTURES+"/");put(MediaStore.Images.Media.IS_PENDING,1)
            }))
            try {
                checkNotNull(resolver.openOutputStream(uri,"w")).use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it));it.flush() }
                check(resolver.update(uri,ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING,0) },null,null)>0)
                return uri
            } catch(t: Throwable) { runCatching { resolver.delete(uri,null,null) };throw t }
        }
        @Suppress("DEPRECATION") val folder=Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        check(folder.isDirectory || folder.mkdirs())
        val file=File(folder,name)
        val atomic=android.util.AtomicFile(file);val stream=atomic.startWrite()
        try {
            check(bitmap.compress(Bitmap.CompressFormat.PNG,100,stream));atomic.finishWrite(stream)
            MediaScannerConnection.scanFile(context,arrayOf(file.absolutePath),arrayOf("image/png"),null)
            return Uri.fromFile(file)
        } catch(t: Throwable) { atomic.failWrite(stream);throw t }
    }
}
