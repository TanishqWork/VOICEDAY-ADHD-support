package dev.voiceday.capture

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import java.util.concurrent.FutureTask

/** Runs settings and pop-up requests in the process that owns the overlay window. */
class FloatingMicProvider : ContentProvider() {
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val owner = requireNotNull(context)
        val data = extras ?: Bundle.EMPTY
        if (Looper.myLooper() == Looper.getMainLooper()) return FloatingMic.handleRequest(owner, method, data)
        val request = FutureTask { FloatingMic.handleRequest(owner, method, data) }
        main.post(request)
        return request.get()
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
