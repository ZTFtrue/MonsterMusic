package com.ztftrue.music.ui.public

import androidx.compose.ui.platform.LocalConfiguration
import android.os.Bundle
import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import com.ztftrue.music.MusicViewModel
import com.ztftrue.music.R
import com.ztftrue.music.play.manager.MediaCommands
import com.ztftrue.music.sqlData.MusicDatabase
import com.ztftrue.music.sqlData.PlaybackDao
import com.ztftrue.music.sqlData.SavedQueue
import com.ztftrue.music.utils.PlayListType
import com.ztftrue.music.utils.model.AnyListBase
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@UnstableApi
@Composable
internal fun PlaybackTools(vm: MusicViewModel) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    val tools = if (LocalConfiguration.current.locales[0].language == "zh") "智能列表与备份" else "Smart lists & backup"
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.SpaceEvenly) {
        TextButton({ page = 1 }) {
            Icon(Icons.AutoMirrored.Outlined.QueueMusic, null)
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.playback_tools_saved_queues))
        }
        TextButton({ page = 2 }) {
            Icon(Icons.Outlined.BarChart, null)
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.playback_tools_listening_stats))
        }
        TextButton({page=3}) { Text(tools) }
    }
    if (page == 0) return
    val context = LocalContext.current
    val dao = remember(context) { MusicDatabase.getDatabase(context).playback() }
    Dialog({ page = 0 }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(horizontal = 20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (page==3) tools else stringResource(if (page == 1) R.string.playback_tools_saved_queues
                        else R.string.playback_tools_listening_stats),
                        Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                    IconButton({ page = 0 }) {
                        Icon(Icons.Outlined.Close, stringResource(R.string.playback_tools_dismiss_tools))
                    }
                }
                when (page) {
                    1 -> SavedQueues(vm,dao) { page=0 }
                    2 -> ListeningStats(vm,dao)
                    3 -> LibraryTools(vm) { page=0 }
                }
            }
        }
    }
}

private enum class Edit { Create, Rename, Replace, Delete }

@UnstableApi
@Composable
private fun SavedQueues(vm: MusicViewModel, dao: PlaybackDao, close: () -> Unit) {
    val resources = androidx.compose.ui.platform.LocalResources.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val queues by remember(dao) { dao.queues() }.collectAsState(initial = emptyList())
    var edit by remember { mutableStateOf<Edit?>(null) }
    var target by remember { mutableStateOf<SavedQueue?>(null) }
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    fun notify(message: Int, count: Int = 0) {
        Toast.makeText(context, resources.getString(message, count), Toast.LENGTH_SHORT).show()
    }
    fun command(open: Boolean, id: Long, delete: Boolean = false) {
        val browser = vm.browser?.takeIf { it.isConnected }
            ?: return notify(R.string.playback_tools_queue_failed)
        busy = true
        val future = browser.sendCustomCommand(MediaCommands.SAVED_QUEUE, Bundle().apply {
            putString("operation", if (delete) "delete" else if (open) "open" else "save")
            putLong("id", id)
            putString("name", name.trim())
        })
        future.addListener({
            busy = false
            val data = runCatching { future.get().extras }.getOrNull()
            when {
                data == null -> notify(R.string.playback_tools_queue_failed)
                data.getBoolean("duplicate") -> notify(R.string.playback_tools_queue_duplicate)
                data.getBoolean("missing") -> notify(R.string.playback_tools_queue_unavailable)
                delete && data.getBoolean("deleted") -> {
                    if (vm.playListCurrent.value?.let { it.type == PlayListType.Queue && it.id == id } == true)
                        vm.playListCurrent.value = null
                    edit = null
                }
                data.getLong("id") <= 0 -> notify(R.string.playback_tools_queue_failed)
                else -> {
                    vm.playListCurrent.value = AnyListBase(data.getLong("id"), PlayListType.Queue)
                    edit = null
                    if (open) {
                        vm.enableShuffleModel.value = data.getBoolean("shuffle")
                        vm.repeatModel.intValue = data.getInt("repeat")
                        val skipped = data.getInt("skipped")
                        if (skipped > 0) notify(R.string.playback_tools_queue_skipped, skipped)
                        close()
                    } else notify(R.string.playback_tools_queue_saved)
                }
            }
        }, ContextCompat.getMainExecutor(context))
    }
    Button({
        target = null
        name = ""
        edit = Edit.Create
    }, Modifier.fillMaxWidth(), enabled = !busy && vm.musicQueue.isNotEmpty()) {
        Text(stringResource(R.string.playback_tools_new_queue))
    }
    Text(stringResource(if (queues.isEmpty()) R.string.playback_tools_queue_empty_tip
        else R.string.playback_tools_queue_details), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 12.dp))
    LazyColumn {
        items(queues, key = { it.id }) { queue ->
            var menu by remember { mutableStateOf(false) }
            val active = vm.playListCurrent.value?.let { it.type == PlayListType.Queue && it.id == queue.id } == true
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(queue.name, style = MaterialTheme.typography.titleMedium, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, color = if (active) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface)
                    Text(stringResource(R.string.playback_tools_queue_resume_info, queue.size, queue.cursor + 1,
                        DateUtils.formatElapsedTime(queue.positionMs / 1000)),
                        style = MaterialTheme.typography.bodySmall)
                }
                TextButton({ command(true, queue.id) }, enabled = !busy) {
                    Text(stringResource(R.string.playback_tools_queue_open))
                }
                Box {
                    IconButton({ menu = true }, enabled = !busy) {
                        Icon(Icons.Outlined.MoreVert, queue.name)
                    }
                    DropdownMenu(menu, { menu = false }) {
                        for ((action, label) in listOf(
                            Edit.Rename to R.string.playback_tools_queue_rename,
                            Edit.Replace to R.string.playback_tools_queue_update,
                            Edit.Delete to R.string.playback_tools_queue_delete
                        )) {
                            DropdownMenuItem(text = { Text(stringResource(label)) },
                                enabled = action != Edit.Replace || vm.musicQueue.isNotEmpty(),
                                onClick = {
                                    target = queue
                                    name = queue.name
                                    edit = action
                                    menu = false
                                })
                        }
                    }
                }
            }
            HorizontalDivider()
        }
    }
    val action = edit ?: return
    val naming = action == Edit.Create || action == Edit.Rename
    AlertDialog(onDismissRequest = { if (!busy) edit = null },
        title = { Text(stringResource(when (action) {
            Edit.Create -> R.string.playback_tools_new_queue
            Edit.Rename -> R.string.playback_tools_queue_rename
            Edit.Delete -> R.string.playback_tools_queue_delete
            Edit.Replace -> R.string.playback_tools_queue_update
        })) },
        text = {
            if (naming) OutlinedTextField(name, { name = it.take(80) }, singleLine = true,
                label = { Text(stringResource(R.string.playback_tools_queue_name)) })
            else Text(stringResource(if (action == Edit.Delete) R.string.playback_tools_queue_delete_confirm
                else R.string.playback_tools_queue_update_confirm, name))
        },
        confirmButton = {
            TextButton(enabled = !busy && (!naming || name.isNotBlank()), onClick = {
                val id = target?.id ?: 0
                when (action) {
                    Edit.Create, Edit.Replace -> command(false, id)
                    Edit.Delete -> command(false, id, true)
                    else -> scope.launch {
                        busy = true
                        try {
                            if (dao.rename(id, name.trim()) != 1) {
                                notify(R.string.playback_tools_queue_duplicate)
                                return@launch
                            }
                            edit = null
                        } catch (_: android.database.sqlite.SQLiteException) {
                            notify(R.string.playback_tools_queue_failed)
                        } finally { busy = false }
                    }
                }
            }) { Text(stringResource(R.string.confirm)) }
        },
        dismissButton = { TextButton({ edit = null }, enabled = !busy) { Text(stringResource(R.string.cancel)) } })
}

@Composable
private fun ListeningStats(vm: MusicViewModel, dao: PlaybackDao) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(context.getSharedPreferences("listening_privacy", 0)
        .getBoolean("enabled", true)) }
    var confirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    fun change(erase: Boolean) {
        val browser = vm.browser?.takeIf { it.isConnected } ?: return
        busy = true
        val future = browser.sendCustomCommand(MediaCommands.SAVED_QUEUE, Bundle().apply {
            putString("operation", if (erase) "erase" else "history")
            putBoolean("enabled", !enabled)
        })
        future.addListener({
            busy = false
            val data = runCatching { future.get().extras }.getOrNull()
            if (data?.containsKey("enabled") == true) enabled = data.getBoolean("enabled")
            else Toast.makeText(context, R.string.playback_tools_queue_failed, Toast.LENGTH_SHORT).show()
        }, ContextCompat.getMainExecutor(context))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.history_record), Modifier.weight(1f))
        Switch(enabled, { change(false) }, enabled = !busy)
        TextButton({ confirm = true }, enabled = !busy) { Text(stringResource(R.string.history_clear)) }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        text = { Text(stringResource(R.string.history_confirm)) },
        confirmButton = { TextButton({ confirm = false; change(true) }) { Text(stringResource(R.string.confirm)) } },
        dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.cancel)) } })
    var range by rememberSaveable { mutableIntStateOf(0) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val since = remember(range) {
        if (range == 2) 0L else System.currentTimeMillis() - (if (range == 0) 7L else 30L)*86400000
    }
    val totals by remember(since) { dao.totals(since) }.collectAsState(initial = null)
    val rankings by remember(since, tab) {
        if (tab == 1) dao.artists(since) else dao.songs(since, tab == 2)
    }.collectAsState(initial = emptyList())
    val date = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(R.string.playback_tools_stats_week, R.string.playback_tools_stats_month,
            R.string.playback_tools_stats_all).forEachIndexed { i, res ->
            FilterChip(range == i, { range = i }, label = { Text(stringResource(res)) })
        }
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Card(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                Column(Modifier.padding(18.dp)) {
                    val seconds = (totals?.duration ?: 0L) / 1000
                    Text(stringResource(R.string.playback_tools_stats_duration, seconds/3600,
                        seconds/60%60, seconds%60), style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(R.string.playback_tools_stats_summary, totals?.plays ?: 0L,
                        totals?.tracks ?: 0), style = MaterialTheme.typography.bodyMedium)
                }
            }
            Text(stringResource(R.string.playback_tools_stats_note), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(R.string.playback_tools_stats_tracks, R.string.playback_tools_stats_artists,
                    R.string.playback_tools_stats_recent).forEachIndexed { i, res ->
                    FilterChip(tab == i, { tab = i }, label = { Text(stringResource(res)) })
                }
            }
            if (rankings.isEmpty()) Text(stringResource(R.string.playback_tools_stats_empty),
                Modifier.padding(vertical = 24.dp))
        }
        items(rankings) { row ->
            Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(row.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium)
                    val detail = if (tab == 2) date.format(Date(row.latest)) else row.subtitle
                    if (detail.isNotBlank()) Text(detail, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(DateUtils.formatElapsedTime(row.duration/1000))
                    Text(stringResource(R.string.playback_tools_stats_plays, row.plays),
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            HorizontalDivider()
        }
    }
}
