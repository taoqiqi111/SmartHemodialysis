package cn.hemo.desk

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class BarcodeRead(val value:String,val format:String)

fun normalizeDrugBarcode(raw:String):String?{
    var value=raw.trim()
    if(value.startsWith("]C1"))value=value.removePrefix("]C1")
    if(value.startsWith("(01)")&&value.length>=18)value=value.substring(4,18)
    else if(value.startsWith("01")&&value.length==16)value=value.drop(2)
    if(value.any{!it.isDigit()&&it !in listOf('(',')',' ','-')})return null
    val digits=value.filter{it in '0'..'9'}
    if(digits.length !in setOf(8,12,13,14))return null
    val body=digits.dropLast(1)
    val sum=body.reversed().mapIndexed{i,c->c.digitToInt()*(if(i%2==0)3 else 1)}.sum()
    val check=(10-sum%10)%10
    return digits.takeIf{it.last().digitToInt()==check}
}

suspend fun scanBarcodeImage(context:Context,uri:Uri):List<BarcodeRead> = suspendCancellableCoroutine{continuation->
    val options=BarcodeScannerOptions.Builder().setBarcodeFormats(
        Barcode.FORMAT_EAN_13,Barcode.FORMAT_EAN_8,Barcode.FORMAT_UPC_A,
        Barcode.FORMAT_CODE_128,Barcode.FORMAT_QR_CODE
    ).build()
    val scanner=BarcodeScanning.getClient(options)
    continuation.invokeOnCancellation{scanner.close()}
    try{
        scanner.process(InputImage.fromFilePath(context,uri))
            .addOnSuccessListener{items->
                if(continuation.isActive){
                    val reads=items.mapNotNull{item->
                        val raw=item.rawValue?:return@mapNotNull null
                        val normalized=normalizeDrugBarcode(raw)?:return@mapNotNull null
                        val format=when(item.format){
                            Barcode.FORMAT_EAN_13->"EAN-13"
                            Barcode.FORMAT_EAN_8->"EAN-8"
                            Barcode.FORMAT_UPC_A->"UPC-A"
                            Barcode.FORMAT_CODE_128->"Code 128"
                            Barcode.FORMAT_QR_CODE->"QR"
                            else->"未知"
                        }
                        BarcodeRead(normalized,format)
                    }.distinctBy{it.value}
                    continuation.resume(reads)
                }
                scanner.close()
            }
            .addOnFailureListener{error->
                if(continuation.isActive)continuation.resumeWithException(error)
                scanner.close()
            }
            .addOnCanceledListener{
                if(continuation.isActive)continuation.cancel()
                scanner.close()
            }
    }catch(t:Throwable){
        scanner.close()
        if(continuation.isActive)continuation.resumeWithException(t)
    }
}
