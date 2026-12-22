package cn.hemo.desk

import android.content.Context
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.Locale

const val DDI_HOME="https://ddinter2.scbdd.com/"
const val DDI_LICENSE="https://ddinter2.scbdd.com/terms/"
val ddiFiles=listOf("A","B","D","H","L","P","R","V").map{"ddinter_downloads_code_"+it+".csv"}
data class DdiRow(val idA:String,val nameA:String,val idB:String,val nameB:String,val level:String)
fun ddiKey(name:String)=name.trim().lowercase(Locale.ROOT).replace(Regex("\\s+")," ")
fun csvCells(line:String):List<String>{
    val out=mutableListOf<String>();val field=StringBuilder()
    var quoted=false;var closed=false;var i=0
    while(i<line.length){
        val c=line[i]
        when{
            quoted&&c=='"'&&i+1<line.length&&line[i+1]=='"'->{field.append('"');i++}
            quoted&&c=='"'->{quoted=false;closed=true}
            quoted->field.append(c)
            c==','->{out.add(field.toString());field.clear();closed=false}
            c=='"'&&field.isEmpty()&&!closed->quoted=true
            closed||c=='"'->throw IllegalArgumentException("CSV 引号格式异常")
            else->field.append(c)
        }
        i++
    }
    require(!quoted){"CSV 引号未闭合"}
    out.add(field.toString());return out
}
fun readDdiRows(bytes:ByteArray,onRow:(DdiRow)->Unit):Int{
    require(bytes.size in 1..(12*1024*1024)){"CSV 大小不支持"}
    val reader=bytes.inputStream().bufferedReader(Charsets.UTF_8)
    return reader.use{r->
        val header=csvCells(r.readLine()?.removePrefix("\uFEFF")?:error("CSV 为空"))
        val columns=listOf("DDInterID_A","Drug_A","DDInterID_B","Drug_B","Level")
        val ix=columns.map{key->header.indexOfFirst{it.trim()==key}}
        require(ix.all{it>=0}&&header.distinct().size==header.size){"不是支持的 DDInter 五字段 CSV"}
        var count=0
        r.forEachLine{line->
            if(line.isNotBlank()){
                require(line.length<=16000&&++count<=500000){"CSV 行数或长度超限"}
                val cells=csvCells(line)
                require(cells.size==header.size){"CSV 第 "+(count+1)+" 行字段数异常"}
                val fields=ix.map{cells[it].trim()}
                val (a,an,b,bn,raw)=fields
                val level=raw.lowercase(Locale.ROOT)
                require(a.matches(Regex("DDInter[0-9]+",RegexOption.IGNORE_CASE))&&b.matches(Regex("DDInter[0-9]+",RegexOption.IGNORE_CASE))&&an.isNotBlank()&&bn.isNotBlank()&&an.length<=400&&bn.length<=400){"DDInter 标识或药名异常"}
                require(level in listOf("major","moderate","minor","unknown")){"未知风险等级："+raw.take(40)}
                val aa=a.uppercase(Locale.ROOT);val bb=b.uppercase(Locale.ROOT)
                onRow(if(aa<=bb)DdiRow(aa,an,bb,bn,level) else DdiRow(bb,bn,aa,an,level))
            }
        }
        require(count>0){"CSV 没有数据"};count
    }
}
data class DdiFileInfo(val name:String,val rows:Int,val sha256:String,val imported:String)
data class DdiStats(val drugs:Int,val pairs:Int,val findings:Int,val files:List<DdiFileInfo>)
data class DdiMatch(val a:String,val b:String,val level:String,val idA:String,val idB:String)
data class DdiPairResult(val first:String,val second:String,val matches:List<DdiMatch>,val status:String)
private class DdiDb(context:Context):SQLiteOpenHelper(context,"public_ddinter.db",null,1){
    override fun onCreate(db:SQLiteDatabase){
        db.execSQL("CREATE TABLE drug_name(id TEXT NOT NULL, name TEXT NOT NULL, norm TEXT NOT NULL, PRIMARY KEY(id,norm))")
        db.execSQL("CREATE INDEX drug_norm ON drug_name(norm)")
        db.execSQL("CREATE TABLE ddi(a TEXT NOT NULL,b TEXT NOT NULL,level TEXT NOT NULL,PRIMARY KEY(a,b,level))")
        db.execSQL("CREATE TABLE source_file(name TEXT NOT NULL,rows INTEGER NOT NULL,sha TEXT NOT NULL,imported TEXT NOT NULL)")
    }
    override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int){error("未提供数据库迁移")}
}
private fun scalar(db:SQLiteDatabase,sql:String):Int=db.rawQuery(sql,null).use{it.moveToFirst();it.getInt(0)}
private fun stats(db:SQLiteDatabase):DdiStats{
    val files=mutableListOf<DdiFileInfo>()
    db.rawQuery("SELECT name,rows,sha,imported FROM source_file ORDER BY name",null).use{c->
        while(c.moveToNext())files+=DdiFileInfo(c.getString(0),c.getInt(1),c.getString(2),c.getString(3))
    }
    return DdiStats(scalar(db,"SELECT COUNT(DISTINCT id) FROM drug_name"),scalar(db,"SELECT COUNT(*) FROM (SELECT a,b FROM ddi GROUP BY a,b)"),scalar(db,"SELECT COUNT(*) FROM ddi"),files)
}
suspend fun ddiStats(ctx:Context):DdiStats=withContext(Dispatchers.IO){DdiDb(ctx.applicationContext).use{stats(it.readableDatabase)}}
private fun readBounded(input:InputStream):ByteArray{
    val out=ByteArrayOutputStream();val buffer=ByteArray(8192)
    while(true){val n=input.read(buffer);if(n<0)break;require(out.size()+n<=12*1024*1024){"CSV 超过12MB"};out.write(buffer,0,n)}
    return out.toByteArray()
}
private fun fetchOfficialCsv(name:String):ByteArray{
    require(name in ddiFiles)
    val c=URI(DDI_HOME+"static/media/download/"+name).toURL().openConnection() as HttpURLConnection
    try{
        c.connectTimeout=15000;c.readTimeout=60000;c.instanceFollowRedirects=false;c.useCaches=false
        require(c.responseCode==200){"官方文件下载失败 HTTP "+c.responseCode+"："+name}
        return c.inputStream.use(::readBounded)
    }finally{c.disconnect()}
}
private fun digest(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it.toInt() and 255)}
// Snapshot replacement is atomic: no partially imported data is visible. Only public data, no patient records.
private suspend fun replaceDdi(ctx:Context,files:List<Pair<String,ByteArray>>):DdiStats=withContext(Dispatchers.IO){
    require(files.isNotEmpty()&&files.size<=8&&files.map{it.first}.distinct().size==files.size)
    DdiDb(ctx.applicationContext).use{helper->
        val db=helper.writableDatabase
        db.beginTransaction()
        try{
            db.delete("ddi",null,null);db.delete("drug_name",null,null);db.delete("source_file",null,null)
            db.compileStatement("INSERT OR IGNORE INTO drug_name(id,name,norm) VALUES(?,?,?)").use{nameStmt->
                db.compileStatement("INSERT OR IGNORE INTO ddi(a,b,level) VALUES(?,?,?)").use{pairStmt->
                    for((name,bytes) in files){
                        ensureActive()
                        var seen=0
                        val count=readDdiRows(bytes){row->
                            if(++seen%1024==0)ensureActive()
                            listOf(row.idA to row.nameA,row.idB to row.nameB).forEach{(id,n)->
                                nameStmt.clearBindings();nameStmt.bindString(1,id);nameStmt.bindString(2,n);nameStmt.bindString(3,ddiKey(n));nameStmt.executeInsert()
                            }
                            pairStmt.clearBindings();pairStmt.bindString(1,row.idA);pairStmt.bindString(2,row.idB);pairStmt.bindString(3,row.level);pairStmt.executeInsert()
                        }
                        val values=ContentValues().apply{put("name",name);put("rows",count);put("sha",digest(bytes));put("imported",java.time.Instant.now().toString())}
                        db.insertOrThrow("source_file",null,values)
                    }
                }
            }
            ensureActive();val result=stats(db);db.setTransactionSuccessful();result
        }finally{db.endTransaction()}
    }
}
suspend fun downloadDdi(ctx:Context,progress:(String)->Unit):DdiStats=withContext(Dispatchers.IO){
    val files=ddiFiles.mapIndexed{i,name->
        ensureActive();withContext(Dispatchers.Main){progress("下载 "+(i+1)+"/"+ddiFiles.size+" "+name)}
        name to fetchOfficialCsv(name)
    }
    withContext(Dispatchers.Main){progress("核验及索引 CSV")}
    replaceDdi(ctx,files)
}
suspend fun importDdi(ctx:Context,uris:List<Uri>):DdiStats=withContext(Dispatchers.IO){
    require(uris.size in 1..8&&uris.all{it.scheme=="content"}){"请选择1至8个官方 CSV"}
    val files=uris.map{uri->
        ensureActive()
        val name=ctx.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{if(it.moveToFirst())it.getString(0) else null}?:error("无法识别文件名")
        require(name in ddiFiles){"仅导入官方文件名："+name.take(100)}
        name to (ctx.contentResolver.openInputStream(uri)?.use(::readBounded)?:error("无法读取 CSV"))
    }
    replaceDdi(ctx,files)
}
private fun ids(db:SQLiteDatabase,name:String):List<Pair<String,String>>{
    val out=mutableListOf<Pair<String,String>>()
    db.rawQuery("SELECT id,name FROM drug_name WHERE norm=? ORDER BY id",arrayOf(ddiKey(name))).use{c->
        while(c.moveToNext())out+=c.getString(0) to c.getString(1)
    }
    return out.distinctBy{it.first}
}
fun ddiLookupName(r:Record):String{
    // For unfamiliar products, require an explicitly entered generic ingredient; no fuzzy/brand inference.
    val recognized=identifyMedication(r)
    if(recognized!=null)return recognized.id
    if(identifyDrug(r.title)!=null||identifyDrug(r.medication.ingredient)!=null)return ""
    return r.medication.ingredient.trim().takeIf{it.isNotBlank()&&it.all{c->c.code<128}}.orEmpty()
}
suspend fun lookupDdi(ctx:Context,records:List<Record>,candidate:Record?=null):List<DdiPairResult> = withContext(Dispatchers.IO){
    val meds=activeMedicationList(records,candidate).filter{it.title.isNotBlank()}
    if(meds.size>100)throw IllegalArgumentException("超过100条活动用药，请分批复核")
    DdiDb(ctx.applicationContext).use{helper->
        val db=helper.readableDatabase
        val hasData=scalar(db,"SELECT COUNT(*) FROM source_file")>0
        val resolved=meds.map(::resolveIngredients)
        val mapped=resolved.map{r->r.ids.map{ids(db,it)}}
        meds.indices.flatMap{i->(i+1 until meds.size).mapNotNull{j->
            ensureActive()
            val a=meds[i];val b=meds[j];if(a.owner!=b.owner)return@mapNotNull null
            val x=mapped[i];val y=mapped[j]
            val matches=mutableListOf<DdiMatch>()
            for(xx in x.filter{it.size==1})for(yy in y.filter{it.size==1}){
                val p=xx.single();val q=yy.single();val ordered=listOf(p.first,q.first).sorted()
                db.rawQuery("SELECT level FROM ddi WHERE a=? AND b=?",ordered.toTypedArray()).use{c->
                    while(c.moveToNext())matches+=DdiMatch(p.second,q.second,c.getString(0),p.first,q.first)
                }
            }
            DdiPairResult(a.title,b.title,matches,when{
                !hasData->"未导入公开数据"
                matches.isNotEmpty()&&(!resolved[i].complete||!resolved[j].complete||x.any{it.size!=1}||y.any{it.size!=1})->"部分命中，仍有成分或产品待核验"
                matches.isNotEmpty()->"公开库命中（研究参考）"
                x.isEmpty()||y.isEmpty()||x.any{it.size!=1}||y.any{it.size!=1}||!resolved[i].complete||!resolved[j].complete->"成分未映射或产品待核验"
                else->"当前导入库未收录，不代表无相互作用"
            })
        }}
    }
}
