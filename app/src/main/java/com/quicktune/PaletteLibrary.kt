package com.quicktune

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@Composable
fun PaletteLibrary(list: List<SavedTheme>, current: SavedTheme, refresh: () -> Unit, apply: (SavedTheme) -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var selection by remember { mutableStateOf(setOf<Int>()) }
    var incoming by remember { mutableStateOf(emptyList<SavedTheme>()) }
    var editing by remember { mutableStateOf<SavedTheme?>(null) }
    var index by remember { mutableStateOf(-1) }
    var name by remember { mutableStateOf("") }
    var batch by remember { mutableStateOf(emptySet<Int>()) }
    var deleting by remember { mutableStateOf(-1) }
    var share by remember { mutableStateOf(false) }
    var outgoing by remember { mutableStateOf(emptyList<SavedTheme>()) }
    fun toast(s: String) = Toast.makeText(c,s,Toast.LENGTH_SHORT).show()
    fun save(items: List<SavedTheme>) {
        Prefs.setSavedThemes(c,items)
        selection = emptySet()
        refresh()
    }
    fun edit(t: SavedTheme, i: Int = -1) {
        name = t.name.ifBlank { "我的配色${list.size+1}" }
        index = i
        editing = t
    }
    val writer = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null && outgoing.isNotEmpty()) scope.launch {
            val data = outgoing
            val send = share
            val ok = withContext(Dispatchers.IO) {
                runCatching { requireNotNull(c.contentResolver.openOutputStream(uri,"wt")).bufferedWriter().use { it.write(encodeThemes(data)) } }.isSuccess
            }
            if (!ok) toast("导出失败") else {
                toast("已导出 ${data.size} 个配色")
                if (send) runCatching {
                    c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                        type = "application/json"
                        putExtra(Intent.EXTRA_STREAM,uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    },"分享配色"))
                }.onFailure { toast("请从文件管理器分享已导出的文件") }
            }
        } else if (uri != null) toast("请重新选择配色导出")
    }
    fun export(data: List<SavedTheme>, send: Boolean = false) {
        outgoing = data
        share = send
        writer.launch((data.singleOrNull()?.name?.replace('/','-') ?: "QuickTune")+".quicktheme.json")
    }
    val reader = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            incoming = withContext(Dispatchers.IO) {
                runCatching { requireNotNull(c.contentResolver.openInputStream(uri)).bufferedReader().use { decodeThemes(it.readText()) } }.getOrDefault(emptyList())
            }
            if (incoming.isEmpty()) toast("文件为空或不是有效的配色文件")
        }
    }
    Text("我的配色 · ${list.size}",style=MaterialTheme.typography.titleMedium)
    OutlinedButton({ edit(current) }) { Text("保存当前配色") }
    Row {
        TextButton({reader.launch(arrayOf("*/*"))}) { Text("导入") }
        val chosen = if (selection.isEmpty()) list else selection.sorted().mapNotNull { list.getOrNull(it) }
        TextButton({export(chosen)},enabled=chosen.isNotEmpty()) { Text(if(selection.isEmpty()) "导出全部" else "导出 ${chosen.size} 项") }
        TextButton({export(chosen,true)},enabled=chosen.isNotEmpty()) { Text("导出并分享") }
    }
    if (list.isNotEmpty()) {
        OutlinedTextField(query,{query=it},label={Text("搜索配色")},singleLine=true,modifier=Modifier.fillMaxWidth())
        val visible = remember(list,query) { list.indices.filter { list[it].name.contains(query,true) } }
        if (selection.isNotEmpty()) {
            Row {
                TextButton({selection=emptySet()}) { Text("取消选择") }
                TextButton({batch=selection}) { Text("删除所选（${selection.size}）",color=MaterialTheme.colorScheme.error) }
            }
        }
        LazyVerticalGrid(GridCells.Adaptive(142.dp),modifier=Modifier.fillMaxWidth().heightIn(max=430.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            items(visible) { i ->
                val t = list[i]
                var menu by remember { mutableStateOf(false) }
                Card(onClick={apply(t)}) {
                    Row {
                        Checkbox(i in selection,{ selection = if(it) selection+i else selection-i })
                        Spacer(Modifier.weight(1f))
                        Box {
                            TextButton({menu=true}) { Text("更多") }
                            DropdownMenu(menu,{menu=false}) {
                                listOf("应用","重命名","用当前配色更新","复制","导出","分享","删除").forEachIndexed { action,label ->
                                    DropdownMenuItem(text={Text(label)},onClick={
                                        menu=false
                                        when(action) {
                                            0 -> apply(t)
                                            1 -> edit(t,i)
                                            2 -> edit(current.copy(name=t.name),i)
                                            3 -> edit(t.copy(name=t.name+" 副本"))
                                            4 -> export(listOf(t))
                                            5 -> export(listOf(t),true)
                                            6 -> deleting=i
                                        }
                                    })
                                }
                            }
                        }
                    }
                    Row(Modifier.padding(horizontal=10.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                        val hues=remember(t){
                            val book=Recipe.parse(t.recipe)
                            val palette=spectra.find { it.id==t.preset }?.hues(t.mode=="dark")
                            val seed=com.quicktune.ui.theme.THEME_PRESETS.find { it.id==t.preset }?.seed ?: t.color
                            val base=palette ?: (listOf(seed)+t.colors.filterIndexed { j,rgb -> j!=1 && rgb>=0 })
                            (book.overrides.values.flatMap { it.stops }+base).distinct().take(5)
                        }
                        hues.forEach { rgb ->
                            Box(Modifier.size(18.dp).background(Color(rgb or 0xFF000000.toInt()),CircleShape))
                        }
                    }
                    Text(t.name,Modifier.padding(10.dp),maxLines=2)
                    if (t.copy(name="")==current) Text("已应用",Modifier.padding(8.dp),color=MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
    editing?.let { t ->
        val valid = name.isNotBlank() && list.indices.none { it!=index && list[it].name==name.trim() }
        AlertDialog(onDismissRequest={editing=null},title={Text(if(index<0) "保存配色" else "编辑配色")},text={
            OutlinedTextField(name,{name=it},singleLine=true,isError=!valid,label={Text(if(valid) "名称" else "名称为空或已存在")})
        },confirmButton={TextButton({
            val items = list.toMutableList()
            val entry = t.copy(name=name.trim())
            if(index<0) items.add(entry) else items[index]=entry
            save(items); editing=null; query=""
        },enabled=valid){Text("保存")}},dismissButton={TextButton({editing=null}){Text("取消")}})
    }
    if (batch.isNotEmpty()) AlertDialog(
        onDismissRequest={batch=emptySet()},
        title={Text("删除选中的 ${batch.size} 个配色？")},
        text={Text("包含搜索筛选前勾选的配色。删除后无法撤销，不会改变当前面板颜色。")},
        confirmButton={TextButton({
            save(list.filterIndexed { i,_ -> i !in batch })
            batch=emptySet()
        }) { Text("确认删除",color=MaterialTheme.colorScheme.error) }},
        dismissButton={TextButton({batch=emptySet()}) { Text("取消") }}
    )
    if (deleting in list.indices) AlertDialog(onDismissRequest={deleting=-1},title={Text("删除 ${list[deleting].name}？")},confirmButton={TextButton({
        save(list.filterIndexed { i,_ -> i!=deleting }); deleting=-1
    }){Text("删除")}},dismissButton={TextButton({deleting=-1}){Text("取消")}})
    if (incoming.isNotEmpty()) AlertDialog(onDismissRequest={incoming=emptyList()},title={Text("导入 ${incoming.size} 个配色")},text={Text("如遇同名配色，如何处理？")},confirmButton={
        Column {
            listOf("保留两者（自动改名）","覆盖同名","跳过同名").forEachIndexed { policy,label ->
                TextButton({
                    val merged = list.toMutableList()
                    val positions = list.indices.associateBy { list[it].name }.toMutableMap()
                    for (t in incoming) {
                        val old = positions[t.name]
                        if (old!=null && policy!=0) {
                            if (policy==1) merged[old]=t
                            continue
                        }
                        var n = t.name
                        var k = 2
                        while (n in positions) n = "${t.name} (${k++})"
                        positions[n]=merged.size
                        merged.add(t.copy(name=n))
                    }
                    save(merged); incoming=emptyList(); query=""
                }) { Text(label) }
            }
        }
    },dismissButton={TextButton({incoming=emptyList()}) {Text("取消")}})
}
