package com.secureqr.android

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.ZonedDateTime
import java.time.ZoneOffset

internal data class ExpiryChoice(val enabled: Boolean = false, val amount: Int = 1, val unit: Int = 1) {
    fun deadline(): Long {
        if (!enabled) return 0
        require(amount in 1..2400 && unit in 0..2)
        val now = ZonedDateTime.now(ZoneOffset.UTC)
        return when(unit) { 0 -> now.plusHours(amount.toLong()); 1 -> now.plusDays(amount.toLong()); else -> now.plusMonths(amount.toLong()) }.toInstant().toEpochMilli()
    }
}
internal object MessageSettings {
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("message-settings-v1", Context.MODE_PRIVATE)
    fun level(context: Context) = if (prefs(context).getInt("kem",768)==1024) 1024 else 768
    fun setLevel(context: Context, value: Int) { require(value==768 || value==1024); check(prefs(context).edit().putInt("kem",value).commit()) }
    fun expiry(context: Context): ExpiryChoice = prefs(context).let {
        ExpiryChoice(it.getBoolean("expires",false),it.getInt("amount",1).coerceIn(1,2400),it.getInt("unit",1).coerceIn(0,2))
    }
    fun saveExpiry(context: Context, value: ExpiryChoice) {
        check(prefs(context).edit().putBoolean("expires",value.enabled).putInt("amount",value.amount).putInt("unit",value.unit).commit())
    }
}
@Composable internal fun SettingsScreen(onLock:()->Unit,onEncryption:()->Unit,onExpiry:()->Unit) {
    ScreenHeading(R.string.settings_title)
    OutlinedAction(R.string.app_lock_title,onClick=onLock)
    OutlinedAction(R.string.encryption_level,onClick=onEncryption)
    OutlinedAction(R.string.expiry_title,onClick=onExpiry)
}
@Composable internal fun EncryptionSettingsScreen() {
    val context=LocalContext.current
    var selected by remember { mutableIntStateOf(MessageSettings.level(context)) }
    var failed by remember { mutableStateOf(false) }
    ScreenHeading(R.string.encryption_level)
    for(level in listOf(768,1024)) XqrAction(if(level==768)R.string.kem768 else R.string.kem1024,
        Modifier.fillMaxWidth(),primary=selected==level,onClick={
            try { MessageSettings.setLevel(context,level); selected=level; failed=false } catch(_:Exception){failed=true}
        })
    if(failed) StatusMessage(R.string.settings_error,true)
}
@Composable internal fun ExpirySettingsScreen(initial:ExpiryChoice,onSave:(ExpiryChoice)->Unit) {
    var enabled by remember { mutableStateOf(initial.enabled) }
    var unit by remember { mutableIntStateOf(initial.unit) }
    val amount=remember { TextFieldState(initial.amount.toString()) }
    var failed by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            ScreenHeading(R.string.expiry_title)
            Row { Checkbox(checked=enabled,onCheckedChange={enabled=it}); Text(stringResource(R.string.expiry_enable)) }
            if(enabled) {
                XqrTextField(amount,R.string.expiry_amount,true,80.dp,TextFieldLineLimits.SingleLine,
                    InputTransformation.maxLength(4),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    listOf(R.string.expiry_hours,R.string.expiry_days,R.string.expiry_months).forEachIndexed { i,label ->
                        XqrAction(label,Modifier.weight(1f),primary=unit==i,compact=true,onClick={unit=i})
                    }
                }
            }
            Text(stringResource(R.string.expiry_offline_note),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            if(failed)StatusMessage(R.string.settings_error,true)
        }
        PrimaryAction(R.string.settings_save) {
            val value=amount.text.toString().toIntOrNull()
            if(enabled && (value==null || value !in 1..2400)) failed=true
            else try { onSave(ExpiryChoice(enabled,value?:1,unit)) } catch(_:Exception){failed=true}
        }
    }
}
