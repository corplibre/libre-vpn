package info.rex.libre.vpn.core

import android.content.Context
import android.content.RestrictionsManager
import android.os.Bundle
import android.os.Parcelable

/** Reads the application restrictions as plain maps and lists. */
internal fun readRestrictions(context: Context): Map<String, Any?> {
    val manager = context.getSystemService(Context.RESTRICTIONS_SERVICE) as? RestrictionsManager
    return manager?.applicationRestrictions?.toPlainMap().orEmpty()
}

@Suppress("DEPRECATION")
private fun Bundle.toPlainMap(): Map<String, Any?> = keySet().associateWith { plain(get(it)) }

private fun plain(value: Any?): Any? = when (value) {
    is Bundle -> value.toPlainMap()
    is Array<*> -> if (value.all { it is Parcelable }) value.map(::plain) else value.toList()
    else -> value
}
