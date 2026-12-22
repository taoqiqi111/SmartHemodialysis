package cn.hemo.desk

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.hypot

data class GridPoint(val x:Float,val y:Float)
data class FollowupScan(val header:FollowupHeader,val columns:List<FollowupColumn>,val rawHeader:String)
fun validFollowupCorners(q:List<GridPoint>):Boolean{
    if(q.size!=4||q.any{it.x !in 0f..1f||it.y !in 0f..1f})return false
    val crosses=q.indices.map{i->val a=q[i];val b=q[(i+1)%4];val c=q[(i+2)%4];(b.x-a.x)*(c.y-b.y)-(b.y-a.y)*(c.x-b.x)}
    return crosses.all{it>0.005f}&&q[0].x<q[1].x&&q[3].x<q[2].x&&q[0].y<q[3].y&&q[1].y<q[2].y
}
/** Four corners delimit only the eight data rows, excluding labels and the right-hand target list. */
suspend fun scanFollowupImage(bytes:ByteArray,corners:List<GridPoint>,count:Int,progress:suspend (String)->Unit):FollowupScan=withContext(Dispatchers.Default){
    require(count in 1..8&&validFollowupCorners(corners)){"请按左上、右上、右下、左下顺序圈选有效表格"}
    val source=BitmapFactory.decodeByteArray(bytes,0,bytes.size)?:error("无法打开图片")
    val reader=TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    var grid:Bitmap?=null
    try{
        suspend fun recognize(b:Bitmap):String=suspendCancellableCoroutine{co->
            reader.process(InputImage.fromBitmap(b,0)).addOnSuccessListener{result->
                if(co.isActive)co.resume(result.text)
            }.addOnFailureListener{if(co.isActive)co.resumeWithException(it)}.addOnCanceledListener{co.cancel()}
        }
        val headerHeight=(minOf(corners[0].y,corners[1].y)*source.height).toInt().coerceIn(1,source.height)
        progress("识别表头")
        val header=Bitmap.createBitmap(source,0,0,source.width,headerHeight)
        val headerText=try{recognize(header)}finally{if(header!==source)header.recycle()}
        val src=corners.flatMap{listOf(it.x*source.width,it.y*source.height)}.toFloatArray()
        fun edge(i:Int,j:Int)=hypot((src[2*i]-src[2*j]).toDouble(),(src[2*i+1]-src[2*j+1]).toDouble())
        val w=(maxOf(edge(0,1),edge(2,3))*2).toInt().coerceIn(count*200,3200)
        val h=(maxOf(edge(0,3),edge(1,2))*2).toInt().coerceIn(8*75,2000)
        val rect=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);grid=rect
        val matrix=Matrix();require(matrix.setPolyToPoly(src,0,floatArrayOf(0f,0f,w.toFloat(),0f,w.toFloat(),h.toFloat(),0f,h.toFloat()),0,4))
        Canvas(rect).apply{drawColor(android.graphics.Color.WHITE);drawBitmap(source,matrix,Paint(Paint.FILTER_BITMAP_FLAG))}
        val columns=mutableListOf<FollowupColumn>()
        for(col in 0 until count){
            val cells=mutableListOf<String>()
            for(row in 0 until 8){
                ensureActive();progress("识别第 "+(col+1)+" 列 · "+followupLabels[row]+"（"+(col*8+row+1)+"/"+(count*8)+"）")
                val x0=col*w/count;val x1=(col+1)*w/count;val y0=row*h/8;val y1=(row+1)*h/8
                val dx=maxOf(2,(x1-x0)/40);val dy=maxOf(2,(y1-y0)/14)
                val cell=Bitmap.createBitmap(rect,x0+dx,y0+dy,x1-x0-2*dx,y1-y0-2*dy)
                val raw=try{recognize(cell)}finally{cell.recycle()}
                cells+=raw.replace(Regex("\\s*\\n\\s*")," ").trim()
            }
            columns+=FollowupColumn(cells)
        }
        FollowupScan(followupHeader(headerText),columns,headerText)
    }finally{reader.close();grid?.recycle();source.recycle()}
}
