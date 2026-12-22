package cn.hemo.desk

import org.junit.Assert.*
import org.junit.Test
import javax.crypto.AEADBadTagException

class BackupRetrievalTest{
    @Test fun cosine(){
        assertEquals(1.0,cosineScore(listOf(1.0,0.0),listOf(2.0,0.0)),0.00001)
        assertEquals(0.0,cosineScore(listOf(1.0,0.0),listOf(0.0,1.0)),0.00001)
    }
    @Test fun backupEncryption(){
        val plain="synthetic".toByteArray()
        val password="synthetic-password"
        val cipher=encryptBackup(plain,password)
        assertArrayEquals(plain,decryptBackup(cipher,password))
        assertFalse(cipher.contentEquals(encryptBackup(plain,password)))
        val damaged=cipher.clone();damaged[damaged.lastIndex]=(damaged.last().toInt() xor 1).toByte()
        assertTrue(runCatching{decryptBackup(damaged,password)}.isFailure)
        assertTrue(runCatching{decryptBackup(cipher,"wrong-password")}.isFailure)
    }
    @Test fun stripsCredentials(){
        val d=Desk(connections=mapOf("x" to Channel(key="SYNTHETIC")),studyRoutes=mapOf("x" to StudyRoute("x","m")))
        val safe=sanitizedBackupDesk(d)
        assertTrue(safe.connections.isEmpty())
        assertTrue(safe.studyRoutes.isEmpty())
        assertTrue(validateBackup(BackupPayload(desk=safe,images=emptyMap())).isEmpty())
    }
    @Test fun rejectsUnknownOwner(){
        val r=Record(owner="unknown",kind="化验",title="Synthetic")
        assertTrue(runCatching{validateBackup(BackupPayload(desk=Desk(records=listOf(r)),images=emptyMap()))}.isFailure)
    }
}
