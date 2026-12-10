package com.example.app

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import android.webkit.WebView
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

object WebTransferHelper {

    fun handleDownload(
        context: Context,
        webView: WebView?,
        url: String,
        userAgent: String,
        contentDisposition: String?,
        mimeType: String?,
        onError: (String) -> Unit
    ) {
        when {
            url.startsWith("blob:") -> {
                if (webView == null) return
                val safeUrl = url.replace("'", "")
                val safeMime = (mimeType ?: "application/octet-stream").replace("'", "")
                val js = "(function(){fetch('" + safeUrl + "').then(r=>r.blob()).then(b=>{var rd=new FileReader();rd.onloadend=function(){BliteDownloader.saveBase64(rd.result,'" + safeMime + "');};rd.readAsDataURL(b);});})();"
                webView.evaluateJavascript(js, null)
            }
            url.startsWith("data:") -> {
                saveDataUri(context, url, mimeType, onError)
            }
            else -> {
                enqueueStandardDownload(context, url, userAgent, contentDisposition, mimeType, onError)
            }
        }
    }

    private fun enqueueStandardDownload(
        context: Context,
        url: String,
        userAgent: String,
        contentDisposition: String?,
        mimeType: String?,
        onError: (String) -> Unit
    ) {
        try {
            val req = DownloadManager.Request(Uri.parse(url))
            val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
            val cookie = CookieManager.getInstance().getCookie(url)
            if (!cookie.isNullOrBlank()) req.addRequestHeader("Cookie", cookie)
            req.addRequestHeader("User-Agent", userAgent)
            if (!mimeType.isNullOrBlank()) req.setMimeType(mimeType)
            req.setTitle(fileName)
            req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(req)
            Toast.makeText(context, "Descargando $fileName", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            onError("Error descarga: ${e.message}")
        }
    }

    fun saveDataUri(context: Context, dataUrl: String, fallbackMime: String?, onError: (String) -> Unit) {
        try {
            val commaIdx = dataUrl.indexOf(",")
            if (commaIdx == -1) return
            val header = dataUrl.substring(0, commaIdx)
            val base64Part = dataUrl.substring(commaIdx + 1)
            val detectedMime = header.substringAfter("data:", "").substringBefore(";").ifBlank {
                fallbackMime ?: "application/octet-stream"
            }
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(detectedMime) ?: "bin"
            val fileName = "Blite_${System.currentTimeMillis()}.$ext"
            val bytes = Base64.decode(base64Part, Base64.DEFAULT)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, detectedMime)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                }
            } else {
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!dir.exists()) dir.mkdirs()
                FileOutputStream(File(dir, fileName)).use { it.write(bytes) }
            }
            Toast.makeText(context, "Guardado: $fileName", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            onError("Error guardando archivo: ${e.message}")
        }
    }

    fun createCameraFileUri(context: Context): Uri? {
        return try {
            val imgFile = File.createTempFile("BLITE_CAM_${System.currentTimeMillis()}_", ".jpg", context.cacheDir)
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", imgFile)
        } catch (_: Exception) {
            null
        }
    }

    fun buildFileChooserIntent(
        acceptTypes: Array<String>?,
        allowMultiple: Boolean,
        cameraUri: Uri?
    ): Intent {
        val cleanTypes = acceptTypes?.filter { it.isNotBlank() }?.toTypedArray() ?: emptyArray()
        val contentIntent = Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = if (cleanTypes.size == 1) cleanTypes[0] else "*/*"
            if (cleanTypes.size > 1) {
                putExtra(Intent.EXTRA_MIME_TYPES, cleanTypes)
            }
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, allowMultiple)
        }

        val initialIntents = mutableListOf<Intent>()
        if (cameraUri != null) {
            val camIntent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                putExtra(MediaStore.EXTRA_OUTPUT, cameraUri)
                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            initialIntents.add(camIntent)
        }

        return Intent.createChooser(contentIntent, "Adjuntar archivo o foto").apply {
            if (initialIntents.isNotEmpty()) {
                putExtra(Intent.EXTRA_INITIAL_INTENTS, initialIntents.toTypedArray())
            }
        }
    }

    class BlobBridge(private val context: Context, private val onError: (String) -> Unit) {
        @JavascriptInterface
        fun saveBase64(dataUrl: String, mimeType: String) {
            saveDataUri(context, dataUrl, mimeType, onError)
        }
    }
}
