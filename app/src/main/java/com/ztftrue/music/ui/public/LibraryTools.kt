package com.ztftrue.music.ui.public

import androidx.compose.ui.platform.LocalConfiguration
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import com.ztftrue.music.MusicViewModel
import com.ztftrue.music.play.*
import com.ztftrue.music.play.manager.MediaCommands
import com.ztftrue.music.sqlData.MusicDatabase
import com.ztftrue.music.utils.PlayListType
import com.ztftrue.music.utils.model.AnyListBase
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream

@UnstableApi
@Composable
internal fun LibraryTools(vm: MusicViewModel, close: () -> Unit) {
    val context = LocalContext.current
    val zh = LocalConfiguration.current.locales[0].language == "zh"
    fun tr(c: String,e: String) = if (zh) c else e
    val prefs = remember { context.queuePrefs() }
    fun rules() = prefs.all.keys.filter { it.startsWith("rule/") }.sorted()
    var keys by remember { mutableStateOf(rules()) }
    var spread by remember { mutableStateOf(prefs.getBoolean("spread",true)) }
    var name by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var limit by remember { mutableStateOf("100") }
    var kind by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Uri?>(null) }
    var deleting by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun toast(s: String) = Toast.makeText(context,s,Toast.LENGTH_LONG).show()
    fun transfer(uri: Uri, restore: Boolean) {
        busy = true
        scope.launch {
            try {
                val count = withContext(Dispatchers.IO) {
                    val db = MusicDatabase.getDatabase(context)
                    val resolver = context.contentResolver
                    if (restore) {
                        val data = ByteArrayOutputStream()
                        checkNotNull(resolver.openInputStream(uri)).use { input ->
                            val buf = ByteArray(16384)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                require(data.size()+n <= PlaybackBackup.MAX_BYTES)
                                data.write(buf,0,n)
                            }
                        }
                        PlaybackBackup.restore(context,db,data.toByteArray())
                    } else {
                        val bytes = PlaybackBackup.export(context,db)
                        checkNotNull(resolver.openOutputStream(uri,"wt")).use { it.write(bytes) }
                        0
                    }
                }
                keys = rules()
                spread = prefs.getBoolean("spread",true)
                toast(if (restore) tr("已新增 $count 个队列，重启播放服务后应用设置","Added $count queues. Restart playback service to apply settings.")
                      else tr("备份已保存","Backup saved"))
            } catch (e: CancellationException) { throw e }
            catch (_: PlaybackBackup.UnverifiedMedia) { toast(tr("无法唯一匹配曲目，请检查媒体权限、曲库和备份版本","Cannot match tracks uniquely. Check permissions, library and backup version.")) }
            catch (_: Exception) { toast(tr("读写失败，请检查文件格式、大小和权限","Check file format, size and permissions.")) }
            finally { busy = false }
        }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        it?.let { uri -> transfer(uri,false) }
    }
    val importFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { pending = it }
    fun open(key: String) {
        val browser = vm.browser?.takeIf { it.isConnected } ?: return toast(tr("播放服务未连接","Player disconnected"))
        busy = true
        val f = browser.sendCustomCommand(MediaCommands.SAVED_QUEUE,Bundle().apply {
            putString("operation","smart")
            putString("name",key.drop(5))
        })
        f.addListener({
            busy = false
            val data = runCatching { f.get().extras }.getOrNull()
            if ((data?.getInt("size") ?: 0) > 0) {
                vm.playListCurrent.value = AnyListBase(0L,PlayListType.Queue)
                vm.enableShuffleModel.value = false
                close()
            } else toast(if (data?.getBoolean("missing")==true) tr("没有匹配曲目","No matching tracks")
                         else tr("无法生成列表","Could not build playlist"))
        },ContextCompat.getMainExecutor(context))
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(tr("随机播放时尽量分散同一歌手","Separate artists on shuffle"),Modifier.weight(1f))
            Switch(spread,{ spread=it; prefs.edit().putBoolean("spread",it).apply() },enabled=!busy)
        }
        Text(tr("智能播放列表","Smart playlists"),style=MaterialTheme.typography.titleMedium)
        Text(tr("每次打开重新筛选并替换当前播放队列。","Opening a rule refreshes it and replaces the playback queue."))
        val labels = if (zh) listOf("全部","至少 5 分钟","未计次","常听优先","发行年份降序")
                     else listOf("All","5 min or more","No counted plays","Most played","Newest year")
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            labels.forEachIndexed { i,label -> FilterChip(kind==i,{kind=i},{Text(label)}) }
        }
        OutlinedTextField(name,{ name=it.take(64) },singleLine=true,label={Text(tr("列表名称","Name"))})
        OutlinedTextField(text,{ text=it.take(120) },singleLine=true,label={Text(tr("标题、歌手、专辑或流派（可选）","Title, artist, album or genre (optional)"))})
        OutlinedTextField(limit,{limit=it.filter(Char::isDigit).take(5)},singleLine=true,label={Text(tr("最多曲目数","Track limit"))})
        val key = "rule/"+name.trim()
        Button({
            prefs.edit().putString(key,SmartRule(kind,text.trim(),limit.toInt()).encode()).apply()
            keys = rules()
            name=""
        },enabled=!busy && name.isNotBlank() && (limit.toIntOrNull() ?: 0) in 1..10000) {
            Text(if(key in keys) tr("更新同名规则","Update existing rule") else tr("保存规则","Save rule"))
        }
        keys.forEach { k ->
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(k.drop(5),Modifier.weight(1f))
                TextButton({open(k)},enabled=!busy){Text(tr("打开","Open"))}
                TextButton({
                    val rule = SmartRule.parse(prefs.getString(k,null)!!)
                    kind=rule.kind; name=k.drop(5); text=rule.text; limit=rule.limit.toString()
                },enabled=!busy){Text(tr("编辑","Edit"))}
                TextButton({deleting=k},enabled=!busy){Text(tr("删除","Delete"))}
            }
        }
        HorizontalDivider()
        Text(tr("备份已保存队列、规则、播放设置及音频配置。仅适用于同一媒体库，不含音频与收听历史。","Backup includes saved queues, rules, playback settings and profiles. Same media library only. No audio or listening history."))
        Row {
            TextButton({export.launch("MonsterMusic.json")},enabled=!busy){Text(tr("导出 JSON","Export JSON"))}
            TextButton({importFile.launch(arrayOf("application/json","text/*","application/octet-stream"))},enabled=!busy){Text(tr("导入 JSON","Import JSON"))}
        }
        if (busy) LinearProgressIndicator()
    }
    if (pending!=null || deleting!=null) AlertDialog(onDismissRequest={pending=null; deleting=null},
        text={Text(if (pending!=null) tr("导入将覆盖播放设置、同名规则及音频配置。跳过同名队列。继续？","Replace settings, matching rules and profiles? Existing queue names will be skipped.")
            else tr("删除规则 ${deleting?.drop(5)}？","Delete ${deleting?.drop(5)}?"))},
        confirmButton={ TextButton({
            pending?.let { transfer(it,true) }
            deleting?.let { prefs.edit().remove(it).apply(); keys=rules() }
            pending=null; deleting=null
        }) { Text(tr("确认","Confirm")) }},
        dismissButton={TextButton({pending=null; deleting=null}) {Text(tr("取消","Cancel"))}})
}
