package com.soroushfathi.walkingcompanion.mobile

import android.util.Log
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService
import com.soroushfathi.walkingcompanion.session.SYNC_KEY_JSON
import com.soroushfathi.walkingcompanion.session.SessionRecord
import com.soroushfathi.walkingcompanion.session.WalkSession
import com.soroushfathi.walkingcompanion.session.historyJson

/** Saves sessions the watch app finished into the phone's history. Woken by Play services, even if the app is closed. */
class WatchSyncService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        WalkSession.init(this, WalkService::class.java)
        events.filter { it.type == DataEvent.TYPE_CHANGED }.forEach { e ->
            val json = DataMapItem.fromDataItem(e.dataItem).dataMap.getString(SYNC_KEY_JSON) ?: return@forEach
            // Bad data from the other side must never crash the phone app.
            runCatching { historyJson.decodeFromString<SessionRecord>(json) }
                .onSuccess { WalkSession.import(it) }
                .onFailure { Log.w("WatchSync", "Unreadable session ${e.dataItem.uri}", it) }
        }
    }
}
