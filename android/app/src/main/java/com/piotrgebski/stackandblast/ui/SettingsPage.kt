package com.piotrgebski.stackandblast.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.piotrgebski.stackandblast.AppContainer
import com.piotrgebski.stackandblast.R
import com.piotrgebski.stackandblast.game.POWER_UP_GOLD
import com.piotrgebski.stackandblast.game.hint
import com.piotrgebski.stackandblast.model.BoosterType
import com.piotrgebski.stackandblast.model.GameConstants
import com.piotrgebski.stackandblast.model.PowerUpType

private const val SITE = "https://geba89.github.io/stackandblast-web"

/** Everything the player can choose, short explanations, and the legal links. */
@Composable
fun SettingsPage(app: AppContainer, onBack: () -> Unit, onSkins: () -> Unit) = Page(R.string.settings, onBack) {
    val settings = app.settings
    val context = LocalContext.current
    fun open(link: String) {
        val uri = Uri.parse(link)
        // "mailto:" with SENDTO opens mail apps only
        val intent = Intent(if (uri.scheme == "mailto") Intent.ACTION_SENDTO else Intent.ACTION_VIEW, uri)
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            // No browser or mail app: nothing sensible to do
        }
    }
    PageColumn {
        Column(Modifier.candyCard().padding(vertical = 6.dp)) {
            Toggle(Icons.AutoMirrored.Rounded.VolumeUp, R.string.sound, settings.sound) { settings.sound = it }
            Toggle(Icons.Rounded.MusicNote, R.string.music, settings.music) {
                settings.music = it
                app.audio.updateMusic()
            }
            Toggle(Icons.Rounded.Vibration, R.string.haptics, settings.haptics) { settings.haptics = it }
            Toggle(Icons.Rounded.Visibility, R.string.color_blind, settings.colorBlind) { settings.colorBlind = it }
            Toggle(Icons.Rounded.Notifications, R.string.reminder, settings.reminder, rememberReminderSwitch(app))
        }
        Column(Modifier.candyCard().padding(16.dp), Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.GridView, null, Modifier.size(22.dp), Crown)
                GameText(stringResource(R.string.grid_size), 16.sp)
            }
            Row(Modifier.selectableGroup(), Arrangement.spacedBy(8.dp)) {
                for (size in GameConstants.gridSizes) {
                    val isSelected = settings.gridSize == size
                    Box(
                        Modifier.weight(1f).background(if (isSelected) Gold else Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                            .selectable(isSelected, role = Role.RadioButton) { settings.gridSize = size }.heightIn(min = 48.dp).padding(horizontal = 6.dp),
                        Alignment.Center,
                    ) { GameText("$size×$size", 15.sp, color = if (isSelected) Cocoa else Color.White, maxLines = 1, fit = true) }
                }
            }
            GameText(stringResource(R.string.grid_size_note), 13.sp, color = Muted, weight = FontWeight.Bold)
        }
        WideButton(stringResource(R.string.skins_button), Icons.Rounded.Palette, ButtonColors.Purple, onClick = onSkins)
        Column(Modifier.candyCard().padding(16.dp), Arrangement.spacedBy(12.dp)) {
            Heading(R.string.boosters, R.string.boosters_note)
            for (booster in BoosterType.entries) {
                Legend(stringResource(booster.label), stringResource(booster.hint)) { Icon(booster.icon, null, Modifier.size(26.dp), Color.White) }
            }
        }
        Column(Modifier.candyCard().padding(16.dp), Arrangement.spacedBy(12.dp)) {
            Heading(R.string.power_ups, R.string.power_ups_note)
            for (type in PowerUpType.entries) {
                val (name, text) = when (type) {
                    PowerUpType.COLOR_BOMB -> R.string.color_bomb to R.string.color_bomb_text
                    PowerUpType.ROW_BLAST -> R.string.row_blast to R.string.row_blast_text
                    PowerUpType.COLUMN_BLAST -> R.string.column_blast to R.string.column_blast_text
                }
                Legend(stringResource(name), stringResource(text)) { CandyBlock(POWER_UP_GOLD, 30.dp, symbol = type.symbol) }
            }
        }
        Column(Modifier.candyCard().padding(vertical = 6.dp)) {
            LinkRow(Icons.Rounded.Star, R.string.rate) { open("market://details?id=${context.packageName}") }
            LinkRow(Icons.Rounded.Policy, R.string.privacy_policy) { open("$SITE/privacy") }
            LinkRow(Icons.Rounded.Description, R.string.terms) { open("$SITE/terms") }
            LinkRow(Icons.AutoMirrored.Rounded.HelpOutline, R.string.faq) { open("$SITE/faq") }
            LinkRow(Icons.Rounded.MailOutline, R.string.contact) { open("mailto:piotr@gebski.cloud") }
            if (app.ads.needsPrivacyOptions) LinkRow(Icons.Rounded.PrivacyTip, R.string.privacy_choices, app.ads::showPrivacyOptions)
        }
        val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
        GameText(stringResource(R.string.version, version), 13.sp, Modifier.fillMaxWidth(), Muted, FontWeight.Bold, TextAlign.Center)
    }
}

/**
 * Returns the action of a reminder switch. Turning it on asks for the notification permission; if
 * notifications are blocked, a dialog says where to allow them.
 */
@Composable
fun rememberReminderSwitch(app: AppContainer): (Boolean) -> Unit {
    val context = LocalContext.current
    var isBlocked by remember { mutableStateOf(false) }
    fun turnOnIfAllowed() = if (app.reminders.isAllowed) app.reminders.setEnabled(true) else isBlocked = true
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { turnOnIfAllowed() }
    if (isBlocked) {
        MessageDialog(
            stringResource(R.string.notifications_off), stringResource(R.string.notifications_off_text),
            stringResource(R.string.open_settings), onDismiss = { isBlocked = false },
        ) {
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            )
        }
    }
    return { enabled ->
        when {
            !enabled -> app.reminders.setEnabled(false)
            Build.VERSION.SDK_INT >= 33 && !app.reminders.isAllowed -> ask.launch(Manifest.permission.POST_NOTIFICATIONS)
            else -> turnOnIfAllowed()
        }
    }
}

@Composable
private fun Toggle(icon: ImageVector, title: Int, isOn: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        // The whole row is the switch, for thumbs and for TalkBack
        Modifier.toggleable(isOn, role = Role.Switch, onValueChange = onChange).fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 16.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(22.dp), Crown)
        GameText(stringResource(title), 16.sp, Modifier.weight(1f))
        Switch(
            isOn, onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedTrackColor = Color(0xFF1FBF6B), checkedThumbColor = Color.White,
                uncheckedTrackColor = Color.White.copy(alpha = 0.15f), uncheckedThumbColor = Color.White, uncheckedBorderColor = Color.White.copy(alpha = 0.4f),
            ),
        )
    }
}

@Composable
private fun LinkRow(icon: ImageVector, title: Int, onClick: () -> Unit) {
    Row(
        Modifier.clickable(role = Role.Button, onClick = onClick).fillMaxWidth().heightIn(min = 50.dp).padding(horizontal = 16.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(22.dp), Crown)
        GameText(stringResource(title), 16.sp, Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(22.dp), Muted)
    }
}

@Composable
private fun Heading(title: Int, note: Int) {
    GameText(stringResource(title), 17.sp, Modifier.semantics { heading() })
    GameText(stringResource(note), 14.sp, color = Muted, weight = FontWeight.Bold)
}

@Composable
private fun Legend(title: String, text: String, icon: @Composable () -> Unit) {
    Row(Modifier.semantics(mergeDescendants = true) { }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.size(34.dp), Alignment.Center) { icon() }
        Column {
            GameText(title, 16.sp)
            GameText(text, 14.sp, color = Muted, weight = FontWeight.Bold)
        }
    }
}
