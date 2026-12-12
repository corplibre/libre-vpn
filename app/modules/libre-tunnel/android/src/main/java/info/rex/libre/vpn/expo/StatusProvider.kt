package info.rex.libre.vpn.expo

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import info.rex.libre.vpn.core.Snapshot
import info.rex.libre.vpn.core.TunnelController
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Lets the Libre Corp phone app show whether this app is connected. One row, one column:
 * `state`. Nothing can be changed through it.
 */
class StatusProvider : ContentProvider() {
  private var listening = false

  override fun onCreate() = true

  override fun query(
    uri: Uri,
    projection: Array<out String>?,
    selection: String?,
    selectionArgs: Array<out String>?,
    sortOrder: String?,
  ): Cursor {
    if (callingPackage !in READERS) throw SecurityException("caller_not_allowed")
    val context = requireNotNull(context)
    val controller = TunnelController.get(context)
    listen(controller)
    var snapshot: Snapshot? = null
    val done = CountDownLatch(1)
    controller.snapshot {
      snapshot = it
      done.countDown()
    }
    done.await(5, TimeUnit.SECONDS)
    return MatrixCursor(arrayOf("state")).apply {
      snapshot?.let { addRow(arrayOf(it.state.name.lowercase())) }
      setNotificationUri(context.contentResolver, STATUS)
    }
  }

  // Tells observers to ask again. Registered once somebody is interested.
  @Synchronized
  private fun listen(controller: TunnelController) {
    if (listening) return
    listening = true
    val resolver = requireNotNull(context).contentResolver
    var last: String? = null
    controller.addListener {
      val state = it.state.name
      if (state != last) {
        last = state
        resolver.notifyChange(STATUS, null)
      }
    }
  }

  override fun getType(uri: Uri): String? = null

  override fun insert(uri: Uri, values: ContentValues?): Uri? = null

  override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

  override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

  private companion object {
    val STATUS: Uri = Uri.parse("content://info.rex.libre.vpn.status/state")
    val READERS = setOf("info.rex.libre.phone")
  }
}
