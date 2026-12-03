package com.egglytics.ui

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.egglytics.BuildConfig

/** Private, per-member draft including the operation ID for a retry after process death. */
@Composable
internal fun financeDraft(scope: String, field: String, initial: () -> String): MutableState<String> {
    val context = LocalContext.current
    return remember(scope, field) {
        val prefs = context.getSharedPreferences("finance_drafts_" + BuildConfig.BUSINESS_ID, Context.MODE_PRIVATE)
        val key = scope + "/" + field
        val valueState = mutableStateOf(prefs.getString(key, null) ?: initial())
        object : MutableState<String> {
            override var value: String
                get() = valueState.value
                set(value) {
                    valueState.value = value
                    prefs.edit().putString(key, value).apply()
                }
            override fun component1() = value
            override fun component2(): (String) -> Unit = { value = it }
            init { prefs.edit().putString(key, valueState.value).apply() }
        }
    }
}
