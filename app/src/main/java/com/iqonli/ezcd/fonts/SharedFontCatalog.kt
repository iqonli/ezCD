// Copyright (c) 2026 IQ Online Studio. MIT.
package com.iqonli.ezcd.fonts

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/** Public, read-only interchange; no private content URIs or app storage paths. */
internal object SharedFontCatalog {
    const val FILE_NAME="ezcd-fonts.json"
    const val FORMAT="ezcd-font-catalog"
    const val MAX_BYTES=8*1024*1024
    fun segments(path: String): List<String> {
        require(path.isNotEmpty() && !path.startsWith('/') && '\\' !in path)
        return path.split('/').also { p -> require(p.size==2 && p.all { it.isNotEmpty() && it!="." && it!=".." && it.none(Char::isISOControl) }) }
    }
    fun encode(writerId: String,fonts: List<ImportedFont>,paths: Map<String,Pair<String,Long?>>,active: Boolean): JSONObject {
        val payload=JSONObject().put("format",FORMAT).put("version",1).put("writerId",writerId)
            .put("status",if(active) "active" else "retired")
            .put("fonts",JSONArray().apply { if(active) fonts.sortedBy { it.id }.forEach { f ->
                val (path,size)=paths.getValue(f.blob);segments(path)
                put(JSONObject().put("id",f.id).put("sha256",f.blob).put("path",path).put("size",size ?: JSONObject.NULL)
                    .put("fileName",f.fileName).put("faceIndex",f.metadata.faceIndex).put("fullName",f.metadata.fullName)
                    .put("family",f.metadata.family).put("familyKey",f.metadata.familyKey).put("subfamily",f.metadata.subfamily)
                    .put("weight",FontStyle.weight(f)).put("italic",FontStyle.italic(f))
                    .put("axes",JSONArray().apply { f.metadata.axes.forEach { a -> put(JSONObject().put("tag",a.tag).put("min",a.minimum).put("default",a.default).put("max",a.maximum)) } }))
            } })
        val revision=FontFiles.hex(MessageDigest.getInstance("SHA-256").digest(payload.toString().toByteArray(Charsets.UTF_8)))
        return payload.put("revision",revision).put("updatedAt",System.currentTimeMillis())
    }
}

/** Physical files are atomic. SAF providers have no universal atomic-replace primitive;
 * clients validate complete JSON and keep their previous snapshot during a write. */
internal class SharedFontPublisher(private val context: Context) {
    private val resolver get()=context.contentResolver
    private val prefs=context.getSharedPreferences("font-sharing",Context.MODE_PRIVATE)
    private fun writerId(): String = prefs.getString("writerId",null) ?: UUID.randomUUID().toString().also { check(prefs.edit().putString("writerId",it).commit()) }
    private fun children(root: Uri): List<Pair<Uri,String>> {
        val query=DocumentsContract.buildChildDocumentsUriUsingTree(root,DocumentsContract.getDocumentId(root))
        return checkNotNull(resolver.query(query,arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME),android.os.Bundle.EMPTY,null)).use { c ->
            buildList { while(c.moveToNext()) add(DocumentsContract.buildDocumentUriUsingTree(root,c.getString(0)) to c.getString(1)) }
        }
    }
    private fun document(parent: String): Uri { val u=Uri.parse(parent);return if(u.scheme=="file") u else DocumentsContract.buildDocumentUriUsingTree(u,DocumentsContract.getTreeDocumentId(u)) }
    private fun existing(parent: String): Uri? {
        val root=document(parent)
        if(root.scheme=="file") return File(checkNotNull(root.path),SharedFontCatalog.FILE_NAME).takeIf { it.exists() }?.let(Uri::fromFile)
        val matches=children(root).filter { it.second==SharedFontCatalog.FILE_NAME }
        require(matches.size<=1) { "Ambiguous shared font catalog" }
        return matches.firstOrNull()?.first
    }
    private fun read(uri: Uri): JSONObject {
        val bytes=checkNotNull(resolver.openInputStream(uri)).use { input ->
            val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192)
            while(true) { val n=input.read(buffer);if(n<0) break;require(out.size()+n<=SharedFontCatalog.MAX_BYTES);out.write(buffer,0,n) };out.toByteArray()
        }
        val text=Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        com.iqonli.ezcd.widget.StrictLayoutJson.validate(text)
        return JSONObject(text)
    }
    private fun claimKey(parent: String)="owned:"+FontFiles.hex(MessageDigest.getInstance("SHA-256").digest(parent.toByteArray(Charsets.UTF_8)))
    fun validateDestination(parent: String) {
        val uri=existing(parent) ?: return
        val old=runCatching { read(uri) }.getOrNull()
        // An interrupted write is ours only after we durably recorded its claim.
        if(prefs.getBoolean(claimKey(parent),false) && (old==null || old.optString("writerId")==writerId())) return
        require(old!=null && old.optString("format")==SharedFontCatalog.FORMAT && old.optInt("version")==1 && old.optString("writerId")==writerId()) { "Directory contains another shared font catalog" }
    }
    private val detailCache=HashMap<String,Pair<String,Long?>>()
    private fun describe(root: String,font: ImportedFont): Pair<String,Long?> {
        fun details(u: Uri): Pair<String,Long?> = detailCache.getOrPut(u.toString()) {
            if(u.scheme=="file") { val f=File(checkNotNull(u.path));check(f.exists());return@getOrPut f.name to f.length() }
            checkNotNull(resolver.query(u,arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_SIZE),android.os.Bundle.EMPTY,null)).use { c -> check(c.moveToFirst());c.getString(0) to if(c.isNull(1)) null else c.getLong(1) }
        }
        require(font.source?.zipEntry==null)
        val (folder,_)=details(Uri.parse(root));val (name,size)=details(Uri.parse(checkNotNull(font.source).uri))
        val path="$folder/$name";SharedFontCatalog.segments(path);return path to size
    }
    fun isPublished(parent: String): Boolean = runCatching {
        val old=read(existing(parent) ?: return@runCatching false)
        old.optString("format")==SharedFontCatalog.FORMAT && old.optInt("version")==1 && old.optString("writerId")==writerId() &&
            old.optString("status")=="active" && old.optString("revision")==prefs.getString("revision:"+claimKey(parent),null)
    }.getOrDefault(false)
    private fun remember(parent: String,revision: String) { check(prefs.edit().putString("revision:"+claimKey(parent),revision).commit()) }
    fun publish(parent: String,storage: FontStorage,fonts: List<ImportedFont>) {
        validateDestination(parent)
        val active=storage.mode==FontStorageMode.DIRECTORY && storage.directory==parent
        val paths=if(active) fonts.distinctBy { it.blob }.associate { it.blob to describe(checkNotNull(storage.root),it) } else emptyMap()
        val payload=SharedFontCatalog.encode(writerId(),fonts,paths,active)
        val oldUri=existing(parent)
        val old=oldUri?.let { runCatching { read(it) }.getOrNull() }
        if(old?.optString("revision")==payload.getString("revision")) { remember(parent,payload.getString("revision"));return }
        val data=payload.toString(2).toByteArray(Charsets.UTF_8);require(data.size<=SharedFontCatalog.MAX_BYTES)
        val root=document(parent)
        if(root.scheme=="file") {
            val atomic=AtomicFile(File(checkNotNull(root.path),SharedFontCatalog.FILE_NAME))
            check(prefs.edit().putBoolean(claimKey(parent),true).commit())
            val out=atomic.startWrite();try { out.write(data);atomic.finishWrite(out) } catch(e: Exception) { atomic.failWrite(out);throw e }
        } else {
            val uri=oldUri ?: checkNotNull(DocumentsContract.createDocument(resolver,root,"application/json",SharedFontCatalog.FILE_NAME))
            // Providers may silently rename collisions. Never publish an undiscoverable file.
            require(children(root).any { it.first==uri && it.second==SharedFontCatalog.FILE_NAME })
            check(prefs.edit().putBoolean(claimKey(parent),true).commit())
            checkNotNull(resolver.openOutputStream(uri,"wt")).use { it.write(data) }
            check(read(uri).getString("revision")==payload.getString("revision"))
        }
        remember(parent,payload.getString("revision"))
    }
}
