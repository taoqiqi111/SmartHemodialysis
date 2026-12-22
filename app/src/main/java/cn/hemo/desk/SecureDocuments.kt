package cn.hemo.desk

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// Permanent files are encrypted; only an app-private, disposable reader copy is plaintext.
internal object SecureDocuments{
    private const val limit=50*1024*1024
    private val safe=Regex("[a-zA-Z0-9_.-]+\\.pdf")
    private val key:SecretKey by lazy{
        val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        val alias="desk.documents.1"
        (ks.getKey(alias,null) as? SecretKey)?:KeyGenerator.getInstance("AES","AndroidKeyStore").run{
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }
    internal fun encrypt(aad:String,plain:ByteArray):ByteArray{
        val c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key)
        c.updateAAD(aad.toByteArray());return c.iv+c.doFinal(plain)
    }
    internal fun decrypt(aad:String,bytes:ByteArray):ByteArray{
        require(bytes.size>=28){"加密文件不完整"}
        val c=Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,bytes,0,12));c.updateAAD(aad.toByteArray())
        return c.doFinal(bytes,12,bytes.size-12)
    }
    internal fun atomicWrite(file:File,bytes:ByteArray){
        val atomic=AtomicFile(file)
        val out=atomic.startWrite()
        try{out.write(bytes);atomic.finishWrite(out)}catch(e:Throwable){atomic.failWrite(out);throw e}
    }
    private fun dir(c:Context)=File(c.filesDir,"sealed-docs").apply{mkdirs()}
    private fun cache(c:Context)=File(c.cacheDir,"pdf-reader").apply{mkdirs()}
    private fun sealed(c:Context,name:String):File{require(safe.matches(name));return File(dir(c),name+".enc")}
    private fun legacy(c:Context,name:String):File{require(safe.matches(name));return File(pdfDir(c),name)}
    private fun validate(bytes:ByteArray){require(bytes.size in 5..limit&&bytes.copyOfRange(0,5).decodeToString()=="%PDF-"){"PDF 无效或超过50MB"}}
    @Synchronized fun store(c:Context,name:String,bytes:ByteArray){
        validate(bytes)
        val file=sealed(c,name)
        require(!file.exists()&&!legacy(c,name).exists()){"PDF 文件名已占用"}
        atomicWrite(file,encrypt("pdf/"+name,bytes))
    }
    @Synchronized fun bytes(c:Context,name:String):ByteArray?{
        val file=sealed(c,name);val old=legacy(c,name)
        if(file.exists()){
            require(file.length() in 33L..(limit+28).toLong()){"加密 PDF 大小异常"}
            val result=decrypt("pdf/"+name,AtomicFile(file).readFully()).also(::validate)
            if(old.exists()){
                require(old.length()==result.size.toLong()&&old.readBytes().contentEquals(result)){"旧 PDF 与加密副本不一致"}
                check(old.delete()){"无法移除旧明文 PDF"}
            }
            return result
        }
        if(!old.exists())return null
        require(old.length() in 5L..limit.toLong()){"旧 PDF 超出迁移限制"}
        val result=old.readBytes().also(::validate)
        atomicWrite(file,encrypt("pdf/"+name,result))
        check(decrypt("pdf/"+name,AtomicFile(file).readFully()).contentEquals(result)){"PDF 迁移校验失败"}
        check(old.delete()){"无法移除旧明文 PDF"}
        return result
    }
    @Synchronized fun migrateLegacy(c:Context){
        pdfDir(c).listFiles().orEmpty().filter{it.isFile&&safe.matches(it.name)}.forEach{bytes(c,it.name)}
    }
    @Synchronized fun retainOnly(c:Context,names:Set<String>){
        val keep=names.filter{safe.matches(it)}.toSet()
        dir(c).listFiles().orEmpty().forEach{f->
            val name=when{f.name.endsWith(".enc.bak")->f.name.removeSuffix(".enc.bak");f.name.endsWith(".enc")->f.name.removeSuffix(".enc");else->null}
            if(name!=null&&name !in keep)AtomicFile(File(dir(c),name+".enc")).delete()
        }
        pdfDir(c).listFiles().orEmpty().filter{it.isFile&&safe.matches(it.name)&&it.name !in keep}.forEach{it.delete()}
    }
    @Synchronized fun reader(c:Context,name:String):File?{
        if(!safe.matches(name))return null
        val file=File(cache(c),name)
        if(file.isFile&&file.length()>0&&sealed(c,name).exists())return file
        val data=bytes(c,name)?:return null
        atomicWrite(file,data)
        return file
    }
    @Synchronized fun remove(c:Context,name:String){
        if(!safe.matches(name))return
        AtomicFile(sealed(c,name)).delete()
        AtomicFile(File(cache(c),name)).delete()
        AtomicFile(legacy(c,name)).delete()
    }
    private var initialized=false
    @Synchronized fun initialize(c:Context){
        if(!initialized){cache(c).deleteRecursively();initialized=true}
    }
    @Synchronized fun clear(c:Context){
        check(dir(c).deleteRecursively()&&cache(c).deleteRecursively()&&pdfDir(c).deleteRecursively()){"部分文档未能清除"}
    }
}
