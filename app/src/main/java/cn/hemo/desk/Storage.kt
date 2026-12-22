package cn.hemo.desk

import android.app.Application
import android.security.keystore.*
import androidx.room.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import java.security.KeyStore
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec

@Entity data class Vault(@PrimaryKey val id:String,val sealedData:ByteArray)
@Dao interface Storage {
    @Query("SELECT * FROM Vault WHERE id=:id") fun find(id:String):Vault?
    @Insert(onConflict=OnConflictStrategy.REPLACE) fun put(row:Vault)
    @Query("DELETE FROM Vault WHERE id=:id") fun remove(id:String)
    @Query("DELETE FROM Vault") fun clear()
}
@Database(entities=[Vault::class],version=1,exportSchema=false)
abstract class LocalDb:RoomDatabase(){abstract fun data():Storage}

class DeskModel(app:Application):AndroidViewModel(app) {
    private val db=Room.databaseBuilder(app,LocalDb::class.java,"preview.db").build()
    private val key by lazy {
        val alias="desk.demo.1"
        val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (ks.getKey(alias,null) as? SecretKey) ?: KeyGenerator.getInstance("AES","AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes("GCM").setEncryptionPaddings("NoPadding").build())
            generateKey()
        }
    }
    private fun put(id:String,bytes:ByteArray){
        val c=Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE,key)
        c.updateAAD(id.toByteArray())
        db.data().put(Vault(id,c.iv+c.doFinal(bytes)))
    }
    private fun read(id:String):ByteArray? {
        val bytes=db.data().find(id)?.sealedData?:return null
        val c=Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,bytes,0,12))
        c.updateAAD(id.toByteArray())
        return c.doFinal(bytes,12,bytes.size-12)
    }
    var data by mutableStateOf<Desk?>(null)
        private set
    var error by mutableStateOf("")
    var busy by mutableStateOf(false)
        private set
    val onlineSession=OnlineSession()
    init {
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) {read("state")?.let{Json.decodeFromString<Desk>(it.decodeToString())}?:Desk()} }
                .onSuccess{data=it}.onFailure{error="无法读取本机记录，请检查设备密钥或存储空间。未覆盖原始数据。"}
        }
    }
    fun write(new:Desk,images:Map<String,ByteArray> = emptyMap(),reset:Boolean=false,finished:()->Unit={}){
        if(busy || data==null)return
        busy=true
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO){
                db.runInTransaction(Runnable{
                    if(reset)db.data().clear()
                    else {
                        val keep=new.records.flatMap{archiveIds(it)}.toSet()
                        data?.records.orEmpty().flatMap{archiveIds(it)}.filterNot{it in keep}.forEach{db.data().remove(it)}
                    }
                    images.forEach{(id,bytes)->put(id,bytes)}
                    put("state",Json.encodeToString(new).toByteArray())
                })
            }}.onSuccess{if(reset){val cleared=withContext(Dispatchers.IO){runCatching{ReaderTranslationCache.clear(getApplication())}};if(cleared.isFailure)error="档案已清空，但翻译缓存清除失败，请在设置重试"};data=new;finished()}.onFailure{error="保存失败，请检查可用空间后重试"}
            busy=false
        }
    }
    suspend fun image(id:String)=withContext(Dispatchers.IO){read(id)}
}
