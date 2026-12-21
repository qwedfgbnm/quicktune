package com.quicktune

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import org.json.*

internal data class Ink(val stops: List<Int>, val points: List<Int> = stops.indices.map { it*100/(stops.size-1).coerceAtLeast(1) }, val axis: Int=0, val stretch: Boolean=false) {
    constructor(c:Int):this(listOf(c))
    init {
        require(stops.size in 1..8 && points.size==stops.size && axis in 0..3)
        require(points.first()==0 && (points.size==1 || points.last()==100) && points.zipWithNext().all { it.first<it.second })
    }
    val first get()=stops.first()
    fun json() = JSONArray().put(JSONArray(stops)).put(JSONArray(points)).put(axis).put(stretch)
    fun shader(): LinearGradient? {
        if(stops.size==1) return null
        return LinearGradient(if(axis==3) 1f else 0f,0f,if(axis==1 || axis==3) 0f else 1f,if(axis==0) 0f else 1f,
            stops.toIntArray(),FloatArray(points.size){ points[it]/100f },Shader.TileMode.CLAMP)
    }
}
internal class Brush(val ink:Ink) {
    private val shader=ink.shader()
    private val matrix=Matrix()
    fun use(p:Paint,w:Float,h:Float,y:Float=0f) {
        p.color=if(shader==null) ink.first else Color.WHITE
        if(shader!=null){
            matrix.setScale(w.coerceAtLeast(0.01f),h.coerceAtLeast(0.01f)); matrix.postTranslate(0f,y)
            shader.setLocalMatrix(matrix)
        }
        p.shader=shader
    }
}
private class SurfaceInk(ink:Ink,val edge:Int,val radius:Float,val dp:Float):Drawable(){
    val brush=Brush(ink)
    val p=Paint(Paint.ANTI_ALIAS_FLAG)
    override fun draw(canvas:Canvas){
        val w=bounds.width().toFloat();val h=bounds.height().toFloat()
        brush.use(p,w,h);p.style=Paint.Style.FILL
        canvas.drawRoundRect(0f,0f,w,h,radius,radius,p)
        if(edge!=0){
            p.shader=null;p.color=edge;p.style=Paint.Style.STROKE;p.strokeWidth=dp
            canvas.drawRoundRect(dp/2,dp/2,w-dp/2,h-dp/2,radius,radius,p)
        }
    }
    override fun setAlpha(alpha:Int){}
    override fun setColorFilter(filter:ColorFilter?){}
    @Deprecated("Drawable API")
    override fun getOpacity()=PixelFormat.TRANSLUCENT
}
internal data class Recipe(val overrides:Map<String,Ink> = emptyMap(),val separate:Boolean=false) {
    fun encode():String {
        val obj=JSONObject()
        overrides.forEach { (k,v)->obj.put(k,v.json()) }
        return JSONObject().put("v",1).put("separate",separate).put("ink",obj).toString()
    }
    companion object {
        fun parse(raw:String):Recipe {
            if(raw.isBlank()) return Recipe()
            val root=JSONObject(raw);require(root.getInt("v")==1)
            val obj=root.getJSONObject("ink")
            return Recipe(obj.keys().asSequence().associateWith { k ->
                require(k.startsWith("D/") || k.startsWith("N/"))
                val id=k.drop(2).substringBefore('.')
                val key=k.substringAfter('.')
                require(id in iconIds || id in listOf("base","icons","sun","volume","bars") || (id.startsWith("vol_") && id.drop(4) in streams))
                require(key in fields(id))
                val a=obj.getJSONArray(k)
                fun numbers(n:Int):List<Int>{
                    val v=a.getJSONArray(n);require(v.length() in 1..8)
                    return List(v.length()){ v.getInt(it) }
                }
                Ink(numbers(0),numbers(1),a.getInt(2),a.getBoolean(3)).also { ink ->
                    require(ink.stops.size==1 || key in listOf("fill","track","surface"))
                }
            },root.getBoolean("separate"))
        }
    }
}
internal data class Spectrum(val id:String,val title:String,val seed:Int,val day:String,val night:String){
    fun hues(dark:Boolean)=(if(dark) night else day).split(' ').map { Color.parseColor("#$it") }
}
internal val spectra=listOf(
    Spectrum("rainbow","彩虹",0x7166BE,"FA526B FF852F FFBE20 18C58F 0EBAD8 458BFF 9562F6 F44A98","FF7086 FF9B49 FFCA38 36DDA0 28CFEA 69A4FF AF82FF FF72AF"),
    Spectrum("sunset","落日",0xB05159,"F2BF61 F59868 E77673 D47299 9B77BF","FFDA8D FFB77B FF948A ED91AE CBA1E8"),
    Spectrum("ocean","深海",0x22699A,"47B6B8 52ACDE 598BCF 766CC0","64DFD9 72CFF8 89B4FD A699F1"),
    Spectrum("sakura","花见",0xAD537A,"EA9FAD DE799B C983B0 A98BD0","FFC8C7 FEA3B9 F2A6CF D1B4F9"),
    Spectrum("lime","青柠",0x4B8056,"DDC856 9BC65C 56B687 47B9B7","FBE383 C9E881 80DBA8 6FDCD8"),
    Spectrum("candy","棉花糖",0x8665BA,"F0A5BF CBA4E8 A3B5F1 7FD5DC","FFD0DD E5C3FF C4CFFD A7F0ED"),
    Spectrum("aurora","极光",0x427E88,"52C99B 43BEC5 6698DF 9A72D9","77F4BA 67E7EC 90B9FF BD98FF"),
    Spectrum("latte","拿铁",0x886141,"E6BD88 C88E62 B17559 956C61","FFDBA4 F7BB81 DF9975 C79785"),
    Spectrum("peach","蜜桃",0xB25A55,"ED8EA9 EE847A F2A164 EBBF76","FFB8D2 FFA59E FFBE89 FFDC96"),
    Spectrum("neon","霓虹",0x7543C7,"29BACC 6287EF A35CE6 E350AD","41F1FF 819EFF C47AFF FF71CD")
)
internal val iconIds=listOf("auto","dark","eye","pin","gear","silent","dnd","media","ring","alarm","notification","call")
internal val streams=iconIds.drop(7)
internal val iconLabels=listOf("自动亮度","深色模式","护眼","悬浮图钉","设置齿轮","静音","勿扰","媒体","铃声","闹钟","通知","通话")
internal val iconFields=linkedMapOf("idle" to "普通图标","on" to "选中图标","bg" to "选中背景","off" to "不可用","press" to "按压反馈")
internal val barFields=linkedMapOf("fill" to "填充","track" to "轨道","icon" to "图标","covered" to "填充上的图标","label" to "标签","litLabel" to "填充上的标签","value" to "数值","litValue" to "填充上的数值","edge" to "边框")
internal val baseFields=linkedMapOf("surface" to "面板背景","edge" to "面板边框","dim" to "背景蒙层","pill" to "音量图标分组","divider" to "分隔线","tip" to "提示文字","notice" to "临时提示")
internal fun family(id:String)= when(id){
    in iconIds -> "icons"
    "sun","volume" -> "bars"
    else -> if(id.startsWith("vol_")) "volume" else ""
}
internal fun fields(id:String)=when(id){
    "base" -> baseFields
    "gear" -> iconFields.filterKeys { it!="on" && it!="bg" }
    in iconIds,"icons" -> iconFields
    else -> barFields
}
internal fun prefix(dark:Boolean)=if(dark) "N/" else "D/"
internal fun tint(c:Int,a:Int)=ColorUtils.setAlphaComponent(c,a)
internal class PaintBook(val dark:Boolean,val recipe:Recipe,val theme:String) {
    val defaults=mutableMapOf<String,Ink>()
    fun ink(id:String,key:String):Ink {
        val path=prefix(dark)
        var group=id
        while(group.isNotEmpty()){
            recipe.overrides["$path$group.$key"]?.let { return it }
            group=family(group)
        }
        return defaults["$id.$key"] ?: defaults["${family(id)}.$key"] ?: defaults["bars.$key"] ?: Ink(0)
    }
    fun color(id:String,key:String)=ink(id,key).first
    fun setup(c:Context,v:PanelViews,card:Int) {
        val bar=v.brightnessBar
        fun put(id:String,vararg entries:Pair<String,Int>){entries.forEach { defaults["$id.${it.first}"]=Ink(it.second) }}
        put("base","surface" to card,"dim" to (Prefs.dimAlpha(c) shl 24),"pill" to tint(v.idleColor,31),"tip" to v.tip.currentTextColor,"notice" to v.tip.currentTextColor)
        put("icons","idle" to v.idleColor,"on" to v.accentColor,"off" to tint(v.idleColor,90),"press" to tint(v.accentColor,55))
        streams.forEach { put(it,"on" to v.onAccentColor,"bg" to v.accentColor) }
        put("bars","fill" to bar.fillColor,"track" to bar.trackColor,"icon" to bar.iconColor,"covered" to bar.onFillIconColor,"label" to bar.iconColor,"litLabel" to bar.onFillIconColor,"value" to bar.valueColor,"litValue" to bar.onFillValueColor)
        spectra.find { it.id==theme }?.let { spec ->
            val hues=spec.hues(dark)
            val bg=Color.parseColor(if(dark) "#202129" else "#F8F8FC")
            val fg=Color.parseColor(if(dark) "#ECECF4" else "#30323C")
val rainbow = theme == "rainbow"
            val paper=if(theme=="rainbow") bg else ColorUtils.blendARGB(bg,hues[0],if(dark) .045f else .07f)
            put("base","surface" to tint(paper,Color.alpha(card)),"pill" to tint(fg,16),"tip" to tint(fg,190),"notice" to fg)
            val order=listOf(1,6,2,7,0,6,7,0,1,2,3,5)
            iconIds.forEachIndexed { i,id ->
                val hue=if(id=="gear") fg else hues[order[i]%hues.size]
                val strong=if(rainbow) ColorUtils.blendARGB(hue,if(dark) Color.WHITE else Color.BLACK,if(dark) .15f else .31f) else ColorUtils.blendARGB(hue,fg,if(dark) .08f else .38f)
                put(id,"idle" to if(rainbow) ColorUtils.blendARGB(hue,Color.BLACK,when { dark -> 0f; i==4 -> 0f; order[i]==2 -> .21f; else -> .12f }) else ColorUtils.blendARGB(hue,fg,if(dark) .04f else .21f),"on" to strong,"bg" to tint(hue,if(rainbow) 55 else if(dark) 58 else 67),"press" to tint(hue,80),"off" to tint(fg,88))
            }
            val warm=if(theme=="rainbow") hues.take(3).reversed() else hues.take(3)
            val cool=if(theme=="rainbow") hues.subList(3,7) else hues.takeLast(3)
            listOf("sun" to warm,"volume" to cool).forEach { (id,h) ->
                defaults["$id.fill"]=Ink(h)
                put(id,"track" to tint(h[1],48))
            }
            if(recipe.separate){
                streams.forEachIndexed { i,name ->
                    val hue=hues[order[i+7]%hues.size]
                    val partner=hues[(order[i+7]+1)%hues.size]
                    defaults["vol_$name.fill"]=Ink(listOf(hue,ColorUtils.blendARGB(hue,partner,.55f)))
                    put("vol_$name","track" to tint(hue,48))
                }
            }
            put("bars","icon" to fg,"label" to fg,"value" to fg,"covered" to 0xff171924.toInt(),"litLabel" to 0xff171924.toInt(),"litValue" to 0xff171924.toInt())
        }
        val dp=c.resources.displayMetrics.density
        v.panel.background=SurfaceInk(ink("base","surface"),color("base","edge"),Prefs.radius(c)*dp,dp)
        val pill=v.streamButtons.first().parent as LinearLayout
        (pill.background as GradientDrawable).setColor(color("base","pill"))
        val line=color("base","divider")
        if(line!=0){
            pill.dividerDrawable=GradientDrawable().apply { setSize(dp.toInt().coerceAtLeast(1),1);setColor(line) }
            pill.showDividers=LinearLayout.SHOW_DIVIDER_MIDDLE
            pill.dividerPadding=(10*dp).toInt()
        }
        v.tip.setTextColor(color("base","tip"))
        v.icons().forEachIndexed { i,b -> icon(b,iconIds[i],i==7+Prefs.volumeStreamIndex(c)) }
        style(bar,"sun");style(v.volumeBar,volumeId(Prefs.volumeStreamIndex(c)))
    }
    fun volumeId(i:Int)=if(recipe.separate) "vol_${streams.getOrElse(i){streams.first()}}" else "volume"
    fun style(bar:CapsuleSeekBar,id:String){bar.recolor(barFields.keys.associateWith { ink(id,it) })}
    fun icon(b:ImageView,id:String,on:Boolean,available:Boolean=true){
        val state=when { !available -> "off"; on -> "on"; else -> "idle" }
        b.imageTintList=ColorStateList.valueOf(color(id,state))
        val r=15*b.resources.displayMetrics.density
        fun shape(c:Int)=GradientDrawable().apply { cornerRadius=r; setColor(c) }
        val ripple=RippleDrawable(ColorStateList.valueOf(color(id,"press")),shape(if(on) color(id,"bg") else 0),shape(Color.WHITE))
        b.background=ripple
    }
}
internal fun PanelViews.icons()=listOf(autoBrightnessButton,darkModeButton,eyeCareButton,pin,settingsButton,silentButton,dndButton)+streamButtons
