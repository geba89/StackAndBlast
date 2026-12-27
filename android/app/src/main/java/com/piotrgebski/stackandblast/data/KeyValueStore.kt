package com.piotrgebski.stackandblast.data

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.edit
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** Small persistent values. An interface, so the rules built on it can be tested without a phone. */
interface KeyValueStore {
    fun getInt(key: String): Int?
    fun getBoolean(key: String): Boolean?
    fun getString(key: String): String?
    fun put(key: String, value: Any)
}

/** [KeyValueStore] on SharedPreferences. */
class PreferencesStore(context: Context) : KeyValueStore {
    private val prefs = context.getSharedPreferences("game", Context.MODE_PRIVATE)
    override fun getInt(key: String) = if (prefs.contains(key)) prefs.getInt(key, 0) else null
    override fun getBoolean(key: String) = if (prefs.contains(key)) prefs.getBoolean(key, false) else null
    override fun getString(key: String): String? = prefs.getString(key, null)
    override fun put(key: String, value: Any) = prefs.edit {
        when (value) {
            is Int -> putInt(key, value)
            is Boolean -> putBoolean(key, value)
            is String -> putString(key, value)
            else -> error("Unsupported type for $key")
        }
    }
}

/** A property that is saved whenever it changes and that Compose can observe. */
class Stored<T : Any>(private val store: KeyValueStore, private val key: String, initial: T) :
    ReadWriteProperty<Any?, T> {
    private val state = mutableStateOf(initial)
    override fun getValue(thisRef: Any?, property: KProperty<*>): T = state.value
    override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
        if (value == state.value) return
        state.value = value
        store.put(key, value)
    }
}

fun KeyValueStore.int(key: String, default: Int = 0) = Stored(this, key, getInt(key) ?: default)
fun KeyValueStore.boolean(key: String, default: Boolean = false) = Stored(this, key, getBoolean(key) ?: default)
fun KeyValueStore.string(key: String, default: String = "") = Stored(this, key, getString(key) ?: default)
