package cn.hemo.desk

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable data class P1IndexedPassage(val source:P1Source,val vector:List<Double>,val namespace:String,val fingerprint:String,val savedAt:String)
data class P1IndexResult(val ranked:List<P1RankedSource>,val reused:Int,val added:Int)
private const val P1_INDEX_LIMIT=256
private const val P1_INDEX_BYTES=24*1024*1024

fun p1IndexNamespace(base:String,model:String):String =
    translationKey("p1-embedding-v1",base.trim().trimEnd('/')+"\u0000"+model.trim())

fun p1IndexKey(namespace:String,source:P1Source):String =
    translationKey(namespace,source.recordId+"\u0000"+p1EvidenceFingerprint(source))

fun p1IndexVectorValid(v:List<Double>):Boolean=
    v.size in 1..8192&&v.all{it.isFinite()}&&v.sumOf{it*it}.let{it.isFinite()&&it>0.0}

fun p1IndexEntryValid(e:P1IndexedPassage):Boolean =
    e.namespace.matches(Regex("[0-9a-f]{64}"))&&e.fingerprint==p1EvidenceFingerprint(e.source)&&
    e.source.text.isNotBlank()&&e.source.text.length<=3500&&p1IndexVectorValid(e.vector)&&
    runCatching{Instant.parse(e.savedAt)}.isSuccess

/** A deleted, edited, archived or AI-generated local source can never be reused from the index. */
fun p1CurrentIndexedSource(s:P1Source,records:List<Record>):Boolean{
    if(s.recordId.isBlank())return s.source.matches(Regex("https://(pubmed\\.ncbi\\.nlm\\.nih\\.gov/[0-9]+/|europepmc\\.org/articles/PMC[0-9]+)"))
    val r=records.firstOrNull{it.id==s.recordId}?:return false
    return r.owner.isBlank()&&r.kind=="资料"&&!r.done&&r.group!=P1_SUMMARY_GROUP&&r.group!=P1_RULE_GROUP&&
        r.title==s.title&&r.source==s.source&&r.date==s.date&&r.documentInfo.version==s.version&&r.notes.contains(s.text)
}

internal object P1VectorIndex{
    private val mutex=Mutex()
    private fun file(c:Context)=File(c.applicationContext.filesDir,"p1-vector-index-v1.enc")
    private fun load(c:Context):List<P1IndexedPassage>{
        val f=file(c)
        if(!f.exists()&&!File(f.path+".bak").exists())return emptyList()
        require(f.length()<=P1_INDEX_BYTES){"索引超过容量"}
        val raw=SecureDocuments.decrypt("p1-index/v1",AtomicFile(f).readFully())
        require(raw.size<=P1_INDEX_BYTES)
        val result=Json.decodeFromString<List<P1IndexedPassage>>(raw.decodeToString())
        require(result.size<=P1_INDEX_LIMIT&&result.all(::p1IndexEntryValid)){"索引损坏，需清理重建"}
        return result
    }
    private fun store(c:Context,entries:List<P1IndexedPassage>){
        var retained=entries.distinctBy{p1IndexKey(it.namespace,it.source)}.sortedByDescending{it.savedAt}.take(P1_INDEX_LIMIT)
        var raw=Json.encodeToString(retained).toByteArray()
        while(raw.size>P1_INDEX_BYTES-64&&retained.isNotEmpty()){
            retained=retained.dropLast(1);raw=Json.encodeToString(retained).toByteArray()
        }
        SecureDocuments.atomicWrite(file(c),SecureDocuments.encrypt("p1-index/v1",raw))
    }
    @Synchronized fun clear(c:Context){AtomicFile(file(c)).delete()}
    suspend fun count(c:Context,records:List<Record>):Int=mutex.withLock{
        withContext(Dispatchers.IO){load(c).count{p1CurrentIndexedSource(it.source,records)}}
    }
    suspend fun prune(c:Context,records:List<Record>)=mutex.withLock{
        withContext(Dispatchers.IO){
            val existing=load(c)
            val retained=existing.filter{p1CurrentIndexedSource(it.source,records)}
            if(existing.size!=retained.size)store(c,retained)
        }
    }
    suspend fun clearAsync(c:Context)=mutex.withLock{withContext(Dispatchers.IO){clear(c)}}

    /** Only explicitly approved current sources are transmitted; cache hits send only the query. */
    suspend fun rank(c:Context,cfg:Channel,query:String,sources:List<P1Source>,records:List<Record>,embedding:String,rerank:String):P1IndexResult=mutex.withLock{
        require(cfg.base.startsWith("https://",true)&&query.isNotBlank()&&query.length<=500&&embedding.isNotBlank())
        require(sources.size in 1..12&&sources.map{it.id}.distinct().size==sources.size)
        require(sources.all{p1CurrentIndexedSource(it,records)&&it.text.isNotBlank()&&it.text.length<=3500}){"来源已变化或不属于可索引资料，请重新检索"}
        val ns=p1IndexNamespace(cfg.base,embedding)
        val existing=withContext(Dispatchers.IO){load(c).filter{p1CurrentIndexedSource(it.source,records)}}
        val byKey=existing.associateBy{p1IndexKey(it.namespace,it.source)}
        val missing=sources.distinctBy{p1IndexKey(ns,it)}.filter{p1IndexKey(ns,it) !in byKey}
        val fetched=cfg.embedPublic(embedding,listOf(query)+missing.map{it.text.take(2000)})
        require(fetched.size==missing.size+1&&fetched.all(::p1IndexVectorValid))
        val q=fetched.first()
        val added=missing.mapIndexed{i,s->P1IndexedPassage(s,fetched[i+1],ns,p1EvidenceFingerprint(s),Instant.now().toString())}
        val all=(added+existing).associateBy{p1IndexKey(it.namespace,it.source)}
        val ranked=sources.map{s->
            val entry=all.getValue(p1IndexKey(ns,s))
            require(entry.vector.size==q.size){"向量模型维度已变化，请清理索引后重新生成"}
            P1RankedSource(s,cosineScore(q,entry.vector))
        }.sortedByDescending{it.score}
        withContext(Dispatchers.IO){store(c,added+existing)}
        val final=if(rerank.isBlank())ranked else{
            val result=cfg.rerankPublic(rerank,query,ranked.map{it.source.text.take(2000)})
            require(result.isNotEmpty()&&result.size<=ranked.size&&result.map{it.first}.distinct().size==result.size&&result.all{it.first in ranked.indices&&it.second.isFinite()})
            result.map{(i,score)->P1RankedSource(ranked[i].source,score)}
        }
        P1IndexResult(final,sources.size-missing.size,missing.size)
    }

    /** Semantic search over previously approved, still-current snapshots. Only the query leaves the device. */
    suspend fun search(c:Context,cfg:Channel,query:String,records:List<Record>,embedding:String):List<P1Source> = mutex.withLock{
        require(cfg.base.startsWith("https://",true)&&query.isNotBlank()&&query.length<=500&&embedding.isNotBlank())
        val ns=p1IndexNamespace(cfg.base,embedding)
        val retained=withContext(Dispatchers.IO){load(c).filter{p1CurrentIndexedSource(it.source,records)}}
        val candidates=retained.filter{it.namespace==ns}
        if(candidates.isEmpty())return@withLock emptyList()
        val q=cfg.embedPublic(embedding,listOf(query)).single()
        require(p1IndexVectorValid(q)&&candidates.all{it.vector.size==q.size}){"模型维度变化，请清理索引"}
        candidates.sortedByDescending{cosineScore(q,it.vector)}.take(12).mapIndexed{i,e->e.source.copy(id="I"+(i+1))}
    }
}
