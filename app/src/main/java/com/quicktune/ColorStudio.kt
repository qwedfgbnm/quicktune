package com.quicktune

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.quicktune.ui.theme.THEME_PRESETS
import androidx.core.graphics.ColorUtils

private val names=linkedMapOf("batch" to "批量编辑","base" to "背景与提示","icons" to "全部图标","bars" to "全部滑块","sun" to "亮度滑块","volume" to "音量滑块")+iconIds.zip(iconLabels)+streams.mapIndexed { i,id->"vol_$id" to (iconLabels[i+7]+"滑块") }
private fun PaintBook.contrastBg(id:String,k:String):Int? {
    val paper=tint(color("base","surface"),255)
    return when(k){
        "litLabel","litValue","covered" -> ColorUtils.compositeColors(color(id,"fill"),paper)
        "label","value","icon" -> ColorUtils.compositeColors(color(id,"track"),paper)
        "on" -> ColorUtils.compositeColors(color(id,"bg"),paper)
        "idle","tip","notice" -> paper
        else -> null
    }
}
@Composable private fun Choices(labels:List<String>,active:Int,choose:(Int)->Unit){
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
        labels.forEachIndexed { i,label-> FilterChip(active==i,{choose(i)},{Text(label)}) }
    }
}
@Composable internal fun ColorStudio(mod:Modifier,list:List<SavedTheme>,current:SavedTheme,change:(SavedTheme)->Unit,back:()->Unit){
    val context=LocalContext.current
    val activeDark=when(current.mode){"light"->false;"dark"->true;else->isSystemInDarkTheme()}
    var dark by remember(activeDark){mutableStateOf(activeDark)}
    var both by remember {mutableStateOf(false)}
    var tab by remember {mutableIntStateOf(0)}
    var id by remember {mutableStateOf("")}
    var field by remember {mutableStateOf("")}
    var selected by remember {mutableStateOf(setOf<String>())}
    var clip by remember {mutableStateOf(emptyMap<String,Ink>())}
    var demo by remember {mutableIntStateOf(0)}
    var stream by remember {mutableIntStateOf(Prefs.volumeStreamIndex(context).coerceIn(0,4))}
    val prev=remember {mutableStateListOf<SavedTheme>()}
    val next=remember {mutableStateListOf<SavedTheme>()}
    val recipe=remember(current.recipe){ Recipe.parse(current.recipe) }
    fun commit(t:SavedTheme){
        val value=t.copy(name="",shade=if(t.shade<0) current.shade else t.shade)
        if(value==current) return
        prev.add(current);if(prev.size>30)prev.removeAt(0);next.clear();change(value)
    }
    fun save(r:Recipe)=commit(current.copy(recipe=r.encode()))
    fun setStyle(ids:Set<String>,patch:Map<String,Ink?>){
        val updates=recipe.overrides.toMutableMap()
        for(target in ids) for(mode in if(both) listOf(true,false) else listOf(dark)){
            patch.forEach { (k,v)->
                if(k in fields(target)){
                    val path=prefix(mode)+target+"."+k
                    if(v==null) updates.remove(path) else updates[path]=v
                }
            }
        }
        save(recipe.copy(overrides=updates))
    }
    fun open(target:String){ id=target;selected=emptySet();tab=1 }
    fun leave(){if(tab==1 && id.isNotEmpty()) open("") else back()}
    BackHandler {leave()}
    val previewDark=if(tab==1) dark else activeDark
    val v=remember(current,previewDark,tab,stream,demo){
        PanelLayout.create(context,previewDark).also { v->
            v.root.removeView(v.panel)
            v.panel.layoutParams=android.view.ViewGroup.LayoutParams(-1,-2)
            v.panel.setOnClickListener { open("base") }
            v.pin.visibility=android.view.View.VISIBLE
            v.icons().forEachIndexed { i,b->
                val target=iconIds[i]
                val on=if(i>=7) i-7==stream else target!="gear" && demo==1
                v.book.icon(b,target,on,demo!=2)
                b.setOnClickListener { if(i>=7) stream=i-7;open(target) }
            }
            val item=DeviceControls.VOLUME_STREAMS[stream]
            v.book.style(v.volumeBar,v.book.volumeId(stream))
            if(Prefs.showIcons(context)) v.volumeBar.iconResId=item.iconResId
            if(Prefs.showLabels(context)) v.volumeBar.labelText=context.getString(item.nameResId)
            listOf(v.brightnessBar,v.volumeBar).forEachIndexed { i,b ->
                b.maxProgress=100;b.progress=if(demo==1) 100 else if(demo==2) 0 else if(i==0) 78 else 68
                b.valueText=when(Prefs.valueMode(context)){Prefs.VALUE_NONE->"";Prefs.VALUE_NUMBER->b.progress.toString();else->"${b.progress}%"}
                b.sampleOnly=true
                b.setOnClickListener { open(if(i==0) "sun" else v.book.volumeId(stream)) }
            }
            v.tip.text=if(demo==1) "临时提示示例" else "点击组件编辑颜色"
            v.tip.setTextColor(v.book.color("base",if(demo==1) "notice" else "tip"))
            v.tip.setOnClickListener {open("base");field=if(demo==1) "notice" else "tip"}
        }
    }
    val book=v.book
    val scroll=rememberScrollState()
    LaunchedEffect(tab,id,current.preset,current.recipe){if(tab!=2) scroll.scrollTo(0)}
    Column(mod.fillMaxSize().padding(horizontal=14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
        Row(verticalAlignment=Alignment.CenterVertically){
            TextButton({leave()}){Text("← 返回")}
            Text(if(tab==1) names[id] ?: "自定义" else "主题与配色",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
            TextButton({next.add(current);change(prev.removeAt(prev.lastIndex))},enabled=prev.isNotEmpty()){Text("撤销")}
            TextButton({prev.add(current);change(next.removeAt(next.lastIndex))},enabled=next.isNotEmpty()){Text("重做")}
        }
        PrimaryTabRow(tab){listOf("主题","自定义","我的").forEachIndexed { i,s->Tab(tab==i,{tab=i;id="";selected=emptySet();demo=0},text={Text(s)}) }}
        Column(Modifier.weight(1f).verticalScroll(scroll),verticalArrangement=Arrangement.spacedBy(10.dp)){
            key(v){
                Box(Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Color(book.color("base","dim")),androidx.compose.foundation.shape.RoundedCornerShape(18.dp)).padding(vertical=10.dp,horizontal=4.dp)){
                    AndroidView(factory={v.panel},modifier=Modifier.fillMaxWidth())
                }
            }
            if(tab==0){
                Choices(listOf("跟随系统","浅色","深色"),Prefs.ALL_THEME_MODES.indexOf(current.mode)){commit(current.copy(mode=Prefs.ALL_THEME_MODES[it]))}
                if(recipe.overrides.isNotEmpty()) Text("组件自定义优先于主题。可在「自定义」中恢复继承。",style=MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    OutlinedButton({commit(current.copy(preset="default"))},Modifier.weight(1f)){Text(if(current.preset=="default") "✓ 默认" else "默认")}
                    OutlinedButton({field="seed"},Modifier.weight(1f)){Text(if(current.preset=="custom") "✓ 自选主色" else "自选主色")}
                }
                THEME_PRESETS.chunked(2).forEachIndexed { i,pair->
                    if(i==0 || i==5) Text(if(i==0) "多彩精选" else "经典主题",style=MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        pair.forEach { t->
                            val hues=spectra.find { it.id==t.id }?.hues(activeDark) ?: listOf(t.seed)
                            val chosen=current.preset==t.id
                            Card(onClick={commit(current.copy(preset=t.id))},modifier=Modifier.weight(1f),border=if(chosen) BorderStroke(2.dp,MaterialTheme.colorScheme.primary) else null){
                                Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                                    Text(t.name+if(chosen) "  ✓" else "")
                                    Swatch(Ink(hues),Modifier.fillMaxWidth().height(22.dp))
                                }
                            }
                        }
                    }
                }
            } else if(tab==2){
                PaletteLibrary(list,current, {change(current)}) {commit(it)}
            } else {
                Choices(listOf("常规预览","开启 / 满格","不可用 / 空轨"),demo){demo=it}
                Row(verticalAlignment=Alignment.CenterVertically){
                    TextButton({dark=!dark}){Text(if(dark) "编辑深色 ⇄" else "编辑浅色 ⇄")}
                    Checkbox(both,{both=it});Text("同步修改两种模式",style=MaterialTheme.typography.bodySmall)
                }
                if(id.isEmpty()){
                    Row(verticalAlignment=Alignment.CenterVertically){Text("不同音量流独立配色",Modifier.weight(1f));Switch(recipe.separate,{save(recipe.copy(separate=it))})}
                    val groups=linkedMapOf("基础" to listOf("base","icons","bars"),"滑块" to listOf("sun","volume"),"功能图标" to iconIds.take(7),"音量图标" to streams)
                    if(recipe.separate) groups["独立音量滑块"]=streams.map { "vol_$it" }
                    groups.forEach { (label,targets)->
                        Text(label,color=MaterialTheme.colorScheme.primary)
                        targets.chunked(2).forEach { row->Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            row.forEach { target->
                                OutlinedButton({
                                    if(target.startsWith("vol_")) stream=streams.indexOf(target.drop(4))
                                    open(target)
                                },Modifier.weight(1f)){Text(names.getValue(target))}
                            }
                        } }
                    }
                    OutlinedButton({open("batch")}){Text("批量编辑图标")}
                    TextButton({save(Recipe())}){Text("清除两种模式的组件覆盖")}
                    TextButton({commit(SavedTheme("",0x6750A4,Prefs.THEME_SYSTEM,Prefs.THEME_PRESET_DEFAULT,
                        listOf(Prefs.DEFAULT_CARD_COLOR,Prefs.DEFAULT_CARD_ALPHA,-1,-1,-1),"",Prefs.DEFAULT_DIM_ALPHA))}){Text("恢复全部默认颜色")}
                }else{
                    if(id=="batch"){
                        iconIds.chunked(2).forEach { row->Row {row.forEach { target->
                            Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically){
                                Checkbox(target in selected,{selected=if(it) selected+target else selected-target});Text(names.getValue(target))
                            }
                        }}}
                    }
                    val target=if(id=="batch") "icons" else id
                    val targets=if(id=="batch") selected else setOf(id)
                    if(id=="icons" || id=="bars" || id=="volume"){
                        val members=when(id){
                            "icons" -> iconIds
                            "bars" -> listOf("sun","volume")+streams.map { "vol_$it" }
                            else -> streams.map { "vol_$it" }
                        }
                        TextButton({setStyle((members+id).toSet(),fields(id).keys.associateWith { null })}){ Text("重置整组（含单项覆盖）") }
                    }
                    Text("组件优先于分组，分组优先于主题。边框设为透明即可关闭。",style=MaterialTheme.typography.bodySmall)
                    fields(target).forEach { (k,label)->
                        Card(onClick={field=k},enabled=targets.isNotEmpty(),modifier=Modifier.fillMaxWidth()){
                            Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically){
                                Text(label,Modifier.weight(1f))
                                Text(if(id=="batch") "${targets.size} 项  " else if(prefix(dark)+id+"."+k in recipe.overrides) "自定义  " else "继承  ",style=MaterialTheme.typography.labelMedium)
                                Swatch(book.ink(target,k),Modifier.width(68.dp).height(26.dp))
                            }
                        }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState())){
                        if(id!="batch") TextButton({clip=fields(id).keys.associateWith { book.ink(id,it) }}){Text("复制样式")}
                        TextButton({setStyle(targets,clip)},enabled=targets.isNotEmpty() && clip.keys.any { it in fields(target) }){Text("粘贴样式")}
                        TextButton({setStyle(targets,fields(target).keys.associateWith { null })},enabled=targets.isNotEmpty()){Text("恢复继承")}
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
    if(field=="seed"){
        InkDialog("自选主色",Ink(tint(current.color,255)),field,null,{field=""}){
            commit(current.copy(preset=if(it==null) "default" else "custom",color=(it?.first ?: current.color) and 0xffffff));field=""
        }
    }else if(field.isNotEmpty()){
        val target=if(id=="batch") "icons" else id
        InkDialog(fields(target)[field].orEmpty(),book.ink(target,field),field,book.contrastBg(target,field),{field=""}){
            setStyle(if(id=="batch") selected else setOf(id),mapOf(field to it));field=""
        }
    }
}
