package cn.hemo.desk

import android.app.Application
import android.security.keystore.*
import androidx.room.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import java.security.KeyStore
import java.util.concurrent.Callable
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec

// Legacy table retained for encrypted images and safe migration.
@Entity data class Vault(@PrimaryKey val id:String,val sealedData:ByteArray)
@Dao interface Storage {
    @Query("SELECT * FROM Vault WHERE id=:id") fun find(id:String):Vault?
    @Insert(onConflict=OnConflictStrategy.REPLACE) fun put(row:Vault)
    @Query("DELETE FROM Vault WHERE id=:id") fun remove(id:String)
    @Query("DELETE FROM Vault") fun clear()
}
@Database(entities=[Vault::class,PatientEntry::class,ReviewEntry::class,ClinicalEntry::class,
    LabResultEntry::class,MedicationEntry::class,DeskSettingsEntry::class,
    DialysisDetailEntry::class,AccessDetailEntry::class,SymptomDetailEntry::class,RecheckDetailEntry::class,KnowledgeDetailEntry::class,DetailLayout::class,ChangeAudit::class],version=4,exportSchema=false)
abstract class LocalDb:RoomDatabase(){
    abstract fun data():Storage
    abstract fun patients():PatientStorage
}

class DeskModel(app:Application):AndroidViewModel(app) {
    private val db=Room.databaseBuilder(app,LocalDb::class.java,"preview.db")
        .addMigrations(MIGRATION_1_2,MIGRATION_2_3,MIGRATION_3_4).build()
    private val key by lazy {
        val alias="desk.demo.1"
        val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (ks.getKey(alias,null) as? SecretKey) ?: KeyGenerator.getInstance("AES","AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }
    private fun seal(id:String,bytes:ByteArray):ByteArray{
        val c=Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE,key)
        c.updateAAD(id.toByteArray())
        return c.iv+c.doFinal(bytes)
    }
    private fun unseal(id:String,bytes:ByteArray):ByteArray{
        require(bytes.size>=28){"加密记录损坏"}
        val c=Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,bytes,0,12))
        c.updateAAD(id.toByteArray())
        return c.doFinal(bytes,12,bytes.size-12)
    }
    private fun put(id:String,bytes:ByteArray)=db.data().put(Vault(id,seal(id,bytes)))
    private fun read(id:String)=db.data().find(id)?.let{unseal(id,it.sealedData)}
    private val repository by lazy{PatientRepository(db.patients(),::seal,::unseal)}
    private fun loadOrMigrate():Desk=db.runInTransaction(Callable{
        if(repository.hasSnapshot()){
            check(db.data().find("state")==null){"存在未完成迁移"}
            if(repository.hasDetailLayout())repository.load() else {
                repository.requireEmptyDetails()
                val original=repository.load(legacy=true)
                repository.persist(null,original)
                val restored=repository.load()
                check(restored==original){"专项记录迁移核对失败"}
                repository.markDetailLayout()
                restored
            }
        }else{
            repository.requireEmpty()
            repository.requireEmptyDetails()
            check(!repository.hasDetailLayout()){"数据库配置缺失"}
            val original=read("state")?.let{Json.decodeFromString<Desk>(it.decodeToString())}?:Desk()
            repository.persist(null,original)
            val restored=repository.load()
            check(restored==original){"迁移后数据核对失败"}
            // Only remove the old state after every encrypted row has been verified.
            // Any failure rolls back the new rows and preserves the old state and images.
            db.data().remove("state")
            repository.markDetailLayout()
            restored
        }
    })
    var data by mutableStateOf<Desk?>(null)
        private set
    var error by mutableStateOf("")
    var busy by mutableStateOf(false)
        private set
    val onlineSession=OnlineSession()
    init {
        viewModelScope.launch {
            try{
                val app=getApplication<Application>()
                val loaded=withContext(Dispatchers.IO){
                    SecureDocuments.migrateLegacy(app)
                    val value=loadOrMigrate()
                    SecureDocuments.retainOnly(app,value.records.map{it.pdfFile}.filter{it.isNotBlank()}.toSet())
                    value
                }
                data=loaded
                RecheckReminderScheduler.update(app,loaded)
            }catch(e:CancellationException){throw e}
            catch(e:Exception){error="无法读取或迁移本机记录，请检查设备密钥或存储空间。未覆盖原始数据。"}
        }
    }
    suspend fun auditHistory()=withContext(Dispatchers.IO){repository.recentAudit()}
    suspend fun auditSnapshot()=withContext(Dispatchers.IO){repository.auditSnapshot()}
    fun write(new:Desk,images:Map<String,ByteArray> = emptyMap(),reset:Boolean=false,restoredPdfs:Map<String,ByteArray> = emptyMap(),restoredTranslations:Map<String,String> = emptyMap(),restoredAudits:List<LocalAuditEvent>?=null,finished:()->Unit={}){
        val previous=data?:return
        if(busy)return
        busy=true
        viewModelScope.launch {
            try{
                val committed=withContext(Dispatchers.IO){
                    val created=mutableMapOf<String,String>()
                    val addedTranslations=mutableListOf<String>()
                    var saved=false
                    try{
                        require(!reset||restoredPdfs.isEmpty()){"重置不能同时恢复PDF"}
                        require(restoredPdfs.keys.all{key->new.records.any{it.pdfFile==key}}){"PDF 附件索引异常"}
                        restoredPdfs.forEach{(old,bytes)->created[old]=savePdfBytes(getApplication<Application>(),bytes,"restore").first}
                        validateTranslationSnapshot(restoredTranslations).forEach{(k,v)->if(TranslationArchive.store(k,v))addedTranslations+=k}
                        restoredAudits?.let(::validateAuditSnapshot)
                        val adjusted=new.copy(records=new.records.map{r->created[r.pdfFile]?.let{r.copy(pdfFile=it)}?:r})
                        db.runInTransaction(Runnable{
                        validateDatabaseLayout(adjusted)
                        require(images.keys.all{it!="state" && it.matches(Regex("[a-zA-Z0-9-]{1,80}"))}){"附件标识不合法"}
                        if(reset){repository.clear();repository.clearAudit();db.data().clear()}
                        images.forEach{(id,bytes)->put(id,bytes)}
                        repository.persist(if(reset)null else previous,adjusted)
                        if(restoredAudits!=null)repository.restoreAudit(restoredAudits)
                        repository.appendAudit(auditChange(previous,adjusted,if(reset)"清空" else if(restoredPdfs.isNotEmpty()||restoredAudits!=null)"恢复备份" else "保存"))
                        })
                        saved=true
                        if(reset){
                            val docClean=runCatching{SecureDocuments.clear(getApplication<Application>())}.isSuccess
                            val transClean=runCatching{TranslationArchive.clear()}.isSuccess
                            val indexClean=runCatching{P1VectorIndex.clearAsync(getApplication<Application>())}.isSuccess
                            if(!docClean||!transClean||!indexClean)withContext(Dispatchers.Main){error="数据库已清空，但部分文件未清除；请在设置中重试清空"}
                        }
                        adjusted
                    }finally{
                        if(!saved){created.values.forEach{SecureDocuments.remove(getApplication<Application>(),it)};addedTranslations.forEach(TranslationArchive::remove)}
                    }
                }
                if(!reset)withContext(Dispatchers.IO){runCatching{P1VectorIndex.prune(getApplication<Application>(),committed.records)}}
                data=committed
                RecheckReminderScheduler.update(getApplication<Application>(),committed)
                if(!reset){
                    val oldPdfs=previous.records.map{it.pdfFile}.filter{it.isNotBlank()}.toSet()
                    val newPdfs=committed.records.map{it.pdfFile}.filter{it.isNotBlank()}.toSet()
                    (oldPdfs-newPdfs).forEach{SecureDocuments.remove(getApplication<Application>(),it)}
                }
                finished()
            }catch(e:CancellationException){throw e}
            catch(e:Exception){error="保存失败，请检查记录、可用空间后重试"}
            finally{busy=false}
        }
    }
    suspend fun image(id:String)=withContext(Dispatchers.IO){if(id=="state")null else read(id)}
}
