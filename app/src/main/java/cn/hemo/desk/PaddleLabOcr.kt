package cn.hemo.desk

import android.content.Context
import android.graphics.Bitmap
import com.paddle.ocr.PaddleOCR
import com.paddle.ocr.PaddleOCRConfig
import com.paddle.ocr.EngineConfig
import com.paddle.ocr.util.OpenCVUtils
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc
import kotlin.math.floor
import kotlin.math.ceil

data class PaddleLabReading(val text:String,val lowConfidence:Int,val count:Int)
private val paddleLock=Mutex()

/** Official PP-OCRv6 detector and recognizer, on-device only. */
suspend fun readPaddleLab(context:Context,bitmap:Bitmap):PaddleLabReading = paddleLock.withLock{
    withContext(Dispatchers.Default){
        require(OpenCVUtils.init(context.applicationContext)){"OpenCV native initialization failed"}
        val sdk=PaddleOCR.create(context.applicationContext,
            PaddleOCRConfig(detLimitSideLen=1280,detLimitType="max",detMaxSideLimit=3200,recScoreThresh=0f,recBatchSize=1),
            EngineConfig(numThreads=4))
        try{
            suspend fun run(input:Bitmap):PaddleLabReading{
                val result=sdk.recognize(input)
                val boxes=result.results.mapNotNull{item->
                    val points=item.box.points
                    val left=floor(points.minOf{it.x}).toInt().coerceIn(0,input.width)
                    val right=ceil(points.maxOf{it.x}).toInt().coerceIn(0,input.width)
                    val top=floor(points.minOf{it.y}).toInt().coerceIn(0,input.height)
                    val bottom=ceil(points.maxOf{it.y}).toInt().coerceIn(0,input.height)
                    if(item.text.isBlank()||right<=left||bottom<=top)null else LabOcrBox(item.text,left,top,right,bottom)
                }
                return PaddleLabReading(reconstructLabTable(boxes,input.width),result.results.count{it.confidence<0.80f},result.results.size)
            }
            val original=run(bitmap)
            if(original.count>0)return@withContext original
            // Contrast enhancement is a second pass only when original recognition returned no text.
            val rgba=Mat();val gray=Mat();val enhanced=Mat()
            val adjusted=Bitmap.createBitmap(bitmap.width,bitmap.height,Bitmap.Config.ARGB_8888)
            val clahe=Imgproc.createCLAHE(2.0,org.opencv.core.Size(8.0,8.0))
            try{
                Utils.bitmapToMat(bitmap,rgba)
                Imgproc.cvtColor(rgba,gray,Imgproc.COLOR_RGBA2GRAY)
                clahe.apply(gray,enhanced)
                Utils.matToBitmap(enhanced,adjusted)
                run(adjusted)
            }finally{
                clahe.collectGarbage();clahe.clear();rgba.release();gray.release();enhanced.release();adjusted.recycle()
            }
        }finally{withContext(NonCancellable){sdk.release()}}
    }
}
