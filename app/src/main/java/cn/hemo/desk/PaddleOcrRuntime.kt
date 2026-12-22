package cn.hemo.desk

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import com.paddle.ocr.EngineConfig
import com.paddle.ocr.PaddleOCR
import com.paddle.ocr.PaddleOCRConfig
import com.paddle.ocr.model.OCRRunResult
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal object PaddleOcrRuntime{
    private val mutex=Mutex()
    private var engine:PaddleOCR?=null
    private suspend fun load(c:Context,progress:suspend(String)->Unit){
        if(engine!=null)return
        val paths=PaddleOcrModels.ensure(c.applicationContext,progress)
        engine=PaddleOCR.create(
            c.applicationContext,
            PaddleOCRConfig(detLimitSideLen=1280,detLimitType="max",detMaxSideLimit=4000,
                detThresh=0.3f,detBoxThresh=0.5f,detUnclipRatio=1.5f,recScoreThresh=0f,recBatchSize=4),
            EngineConfig(numThreads=4),paths.det,paths.rec,paths.config
        )
    }
    suspend fun preload(c:Context,progress:suspend(String)->Unit={})=mutex.withLock{load(c,progress)}
    suspend fun recognize(c:Context,bitmap:Bitmap,progress:suspend(String)->Unit={}):OCRRunResult=mutex.withLock{
        load(c,progress)
        engine!!.recognize(bitmap)
    }
    suspend fun clear(c:Context)=mutex.withLock{
        engine?.release();engine=null
        PaddleOcrModels.clear(c.applicationContext)
    }
    suspend fun syntheticSelfTest(c:Context,progress:suspend(String)->Unit={}):String{
        val bitmap=Bitmap.createBitmap(1100,420,Bitmap.Config.ARGB_8888)
        try{
            val canvas=Canvas(bitmap);canvas.drawColor(Color.WHITE)
            val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.BLACK;textSize=58f;typeface=android.graphics.Typeface.create("sans-serif",android.graphics.Typeface.BOLD)}
            canvas.drawText("SYNTHETIC OCR TEST",35f,100f,paint)
            paint.textSize=50f;canvas.drawText("Hb 105 g/L",35f,205f,paint)
            canvas.drawText("K 4.5 mmol/L",35f,305f,paint)
            val result=recognize(c,bitmap,progress)
            val text=result.results.joinToString("\n"){it.text}
            require(result.lineCount>=2&&text.isNotBlank()){"模型已加载，但未识别到足够文本"}
            return text
        }finally{bitmap.recycle()}
    }
}
