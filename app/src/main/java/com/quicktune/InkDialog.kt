package com.quicktune

import android.graphics.Color as AColor
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush as CBrush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.graphics.ColorUtils
import kotlin.math.roundToInt

@Composable internal fun Swatch(ink:Ink,mod:Modifier){
    val brush=remember(ink){ Brush(ink) }
    val paint=remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    Canvas(mod.background(MaterialTheme.colorScheme.surfaceVariant,RoundedCornerShape(8.dp))){
        brush.use(paint,size.width,size.height)
        drawContext.canvas.nativeCanvas.drawRoundRect(0f,0f,size.width,size.height,8.dp.toPx(),8.dp.toPx(),paint)
    }
}
private fun hex(c:Int)="#%08X".format(c)
private fun parse(s:String)=runCatching {
    val str=s.trim().removePrefix("#"); require(str.length==6 || str.length==8); AColor.parseColor("#$str")
}.getOrNull()
private fun hsv(c:Int)=FloatArray(3).also { AColor.colorToHSV(c,it) }
@Composable private fun SV(h:Float,s:Float,v:Float,update:(Float,Float)->Unit){
    val current by rememberUpdatedState(update)
    Canvas(Modifier.fillMaxWidth().height(120.dp).pointerInput(Unit){
        awaitEachGesture {
            var point=awaitFirstDown(false)
            while(true){
                current((point.position.x/size.width).coerceIn(0f,1f),1f-(point.position.y/size.height).coerceIn(0f,1f))
                point.consume()
                val next=awaitPointerEvent().changes.firstOrNull { it.id==point.id } ?: break
                if(!next.pressed) break
                point=next
            }
        }
    }){
        drawRect(CBrush.horizontalGradient(listOf(Color.White,Color.hsv(h,1f,1f))))
        drawRect(CBrush.verticalGradient(listOf(Color.Transparent,Color.Black)))
        val xy=Offset(size.width*s,size.height*(1-v))
        drawCircle(Color.Black,8.dp.toPx(),xy);drawCircle(Color.White,6.dp.toPx(),xy)
        drawCircle(Color.hsv(h,s,v),4.dp.toPx(),xy)
    }
}
@Composable internal fun InkDialog(title:String,initial:Ink,keyName:String,bg:Int?,cancel:()->Unit,done:(Ink?)->Unit){
    val c=LocalContext.current
    val store=c.getSharedPreferences("studio_swatches",0)
    fun read(k:String)=store.getString(k,"").orEmpty().split(',').mapNotNull { it.toIntOrNull() }
    var fav by remember { mutableStateOf(read("fav")) }
    val recent=remember { read("recent") }
    val clipboard=c.getSystemService(android.content.ClipboardManager::class.java)
var ink by remember { mutableStateOf(if(initial.first==0 && initial.stops.size==1 && keyName in listOf("edge","divider","bg")) Ink(0x80757575.toInt()) else initial) }
    var idx by remember { mutableIntStateOf(0) }
    val color=ink.stops[idx]
    var text by remember(idx){ mutableStateOf(hex(color)) }
    var coords by remember(idx){ mutableStateOf(hsv(color)) }
    fun replace(v:Int,fromHSV:Boolean=false,fromText:Boolean=false){
        ink=ink.copy(stops=ink.stops.toMutableList().also { it[idx]=v })
        if(!fromHSV) coords=hsv(v)
        if(!fromText) text=hex(v)
    }
    fun reset(i:Ink,n:Int=0){ink=i;idx=n;text=hex(i.stops[n]);coords=hsv(i.stops[n])}
    val gradient=keyName in listOf("surface","fill","track")
    Dialog(onDismissRequest=cancel){
        Surface(shape=RoundedCornerShape(24.dp)){
            Column(Modifier.fillMaxWidth().fillMaxHeight(.9f).padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text(title,style=MaterialTheme.typography.titleMedium)
                Row(verticalAlignment=Alignment.CenterVertically){
                    Swatch(initial,Modifier.weight(1f).height(36.dp));Text("  →  ");Swatch(ink,Modifier.weight(1f).height(36.dp))
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    if(gradient){
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Text("渐变",Modifier.weight(1f));Switch(ink.stops.size>1,{
                                reset(if(it) Ink(listOf(color,ColorUtils.blendARGB(color,AColor.WHITE,.5f))) else Ink(color))
                            })
                        }
                    }
                    if(ink.stops.size>1){
                        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                            ink.stops.forEachIndexed { i,rgb ->
                                Column(Modifier.clickable { reset(ink,i) }.padding(4.dp),horizontalAlignment=Alignment.CenterHorizontally){
                                    Box(Modifier.size(34.dp).background(Color(rgb),CircleShape).border(if(i==idx) 3.dp else 1.dp,if(i==idx) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,CircleShape))
                                    Text("${ink.points[i]}%",style=MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        if(idx>0 && idx<ink.points.lastIndex){
                            val lo=ink.points[idx-1]+1; val hi=ink.points[idx+1]-1
                            if(lo<hi) Slider(ink.points[idx].toFloat(),{ f-> ink=ink.copy(points=ink.points.toMutableList().also { it[idx]=f.roundToInt().coerceIn(lo,hi) }) },valueRange=lo.toFloat()..hi.toFloat())
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState())){
                            TextButton({
                                val j=ink.points.zipWithNext { a,b->b-a }.withIndex().maxBy { it.value }.index
                                val colors=ink.stops.toMutableList();colors.add(j+1,ColorUtils.blendARGB(colors[j],colors[j+1],.5f))
                                val pts=ink.points.toMutableList();pts.add(j+1,(pts[j]+pts[j+1])/2)
                                reset(ink.copy(stops=colors,points=pts),j+1)
                            },enabled=ink.stops.size<8){Text("＋色标")}
                            TextButton({
                                val pts=ink.points.toMutableList();pts.removeAt(idx);pts[0]=0;pts[pts.lastIndex]=100
                                reset(ink.copy(stops=ink.stops.toMutableList().also { it.removeAt(idx) },points=pts))
                            },enabled=ink.stops.size>2){Text("删除")}
                            TextButton({reset(ink.copy(stops=ink.stops.reversed(),points=ink.points.reversed().map { 100-it }))}){Text("反转")}
                            TextButton({reset(Ink(ink.stops,axis=ink.axis,stretch=ink.stretch),idx)}){Text("均分")}
                        }
                        Row(verticalAlignment=Alignment.CenterVertically){
                            TextButton({ink=ink.copy(axis=(ink.axis+1)%4)}){Text("方向 "+listOf("水平 →","垂直 ↓","斜向 ↘","斜向 ↙")[ink.axis])}
                            if(keyName=="fill") TextButton({ink=ink.copy(stretch=!ink.stretch)}){Text(if(ink.stretch) "动态铺满" else "固定渐变")}
                        }
                    }
                    fun changeHSV(h:Float,s:Float,v:Float){
                        coords=floatArrayOf(h,s,v);replace(AColor.HSVToColor(AColor.alpha(color),coords),true)
                    }
                    SV(coords[0],coords[1],coords[2]){s,v->changeHSV(coords[0],s,v)}
                    Box(Modifier.fillMaxWidth().height(36.dp),contentAlignment=Alignment.Center){
                        Box(Modifier.fillMaxWidth().height(10.dp).background(CBrush.horizontalGradient((0..6).map { Color.hsv(it*60f,1f,1f) }),CircleShape))
                        Slider(coords[0],{changeHSV(it,coords[1],coords[2])},valueRange=0f..360f,colors=SliderDefaults.colors(activeTrackColor=Color.Transparent,inactiveTrackColor=Color.Transparent))
                    }
                    if(keyName!="seed"){
                        Text("不透明度  ${AColor.alpha(color)} / 255",style=MaterialTheme.typography.labelMedium)
                        Slider(AColor.alpha(color).toFloat(),{replace(tint(color,it.roundToInt()),true)},valueRange=0f..255f)
                    }
                    OutlinedTextField(text,{s->text=s;parse(s)?.let { replace(it,fromText=true) }},label={Text("HEX · RRGGBB / AARRGGBB")},isError=parse(text)==null,singleLine=true)
                    Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                        listOf(16,8,0).forEachIndexed { i,shift->
                            val channel=(color ushr shift) and 255
                            var raw by remember(idx,channel){mutableStateOf(channel.toString())}
                            OutlinedTextField(raw,{ s->
                                if(s.isEmpty()) raw=s else s.toIntOrNull()?.takeIf { it in 0..255 }?.let { x->raw=s;replace((color and (255 shl shift).inv()) or (x shl shift)) }
                            },Modifier.weight(1f),singleLine=true,label={Text("RGB"[i].toString())})
                        }
                    }
                    if(bg!=null && ColorUtils.calculateContrast(color,bg)<3){
                        Text("对比度偏低 · 仅按背景起始色估算",color=MaterialTheme.colorScheme.error)
                        TextButton({replace(listOf(AColor.BLACK,AColor.WHITE).maxBy { ColorUtils.calculateContrast(it,bg) })}) {Text("自动优化")}
                    }
                    Row {
                        TextButton({clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("HEX",hex(color)))}) {Text("复制")}
                        TextButton({parse(clipboard?.primaryClip?.getItemAt(0)?.text?.toString().orEmpty())?.let {replace(it)}}) {Text("粘贴")}
                        TextButton({fav=if(color in fav) fav-color else listOf(color)+fav;store.edit().putString("fav",fav.joinToString(",")).apply()}){Text(if(color in fav) "取消收藏" else "收藏")}
                    }
                    listOf("最近使用" to recent,"收藏颜色" to fav).forEach { (title,colors)->
                        if(colors.isNotEmpty()){
                            Text(title);Row(Modifier.horizontalScroll(rememberScrollState())){
                                colors.forEach { rgb->Box(Modifier.padding(4.dp).size(32.dp).background(Color(rgb),CircleShape).border(1.dp,MaterialTheme.colorScheme.outline,CircleShape).clickable { replace(rgb) }) }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                    TextButton({done(null)}) { Text(if(keyName=="seed") "默认" else "恢复继承") }
                    TextButton(cancel){Text("取消")}
                    Button({store.edit().putString("recent",(ink.stops+recent).distinct().take(16).joinToString(",")).apply();done(ink)},enabled=parse(text)!=null){Text("确定")}
                }
            }
        }
    }
}
