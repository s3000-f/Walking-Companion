package com.soroushfathi.walkingcompanion.session

import android.content.Context
import android.util.Log
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable

/**
 * Sends finished sessions to the phone app as Data Layer items ("/session/<id>"). The Data Layer queues them
 * while the phone is away and delivers on reconnect; re-sending an unchanged record is a no-op.
 * Without a paired phone (or Play services) this just logs and the watch keeps working on its own.
 */
fun sendToPhone(context: Context, records: List<SessionRecord>) {
    val client = Wearable.getDataClient(context.applicationContext)
    records.forEach { r ->
        val request = PutDataMapRequest.create("$SYNC_PATH/${r.id}").apply {
            dataMap.putString(SYNC_KEY_JSON, historyJson.encodeToString(r))
        }.asPutDataRequest().setUrgent()
        runCatching { client.putDataItem(request).addOnFailureListener { Log.w("PhoneSync", "Send failed", it) } }
            .onFailure { Log.w("PhoneSync", "Data Layer unavailable", it) }
    }
}
