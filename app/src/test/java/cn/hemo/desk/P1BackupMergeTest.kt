package cn.hemo.desk

import org.junit.Assert.*
import org.junit.Test

class P1BackupMergeTest{
    @Test fun sameHospitalIdentityMergesPatientAndRemapsRecordOwner(){
        val local=Patient(code="LOCAL-1",name="合成患者",hospitalIdentities=listOf(HospitalIdentity("合成医院","0007")))
        val imported=local.copy(id=uid(),code="BACKUP-9",reviews=listOf(DialysisReview(date="2026-01-01",dryKg="55")))
        val record=Record(owner=imported.id,kind="复查",title="复查血钾",date="2026-02-01")
        val merged=mergeBackupDesk(Desk(people=listOf(local)),Desk(people=listOf(imported),records=listOf(record)))
        assertEquals(1,merged.desk.people.size)
        assertEquals(1,merged.patientsMerged)
        assertEquals(local.id,merged.desk.records.single().owner)
        assertEquals("55",merged.desk.people.single().reviews.single().dryKg)
    }
    @Test fun conflictingSameRecordIdAbortsMerge(){
        val local=Patient(code="LOCAL-1",name="合成患者",hospitalIdentities=listOf(HospitalIdentity("合成医院","0007")))
        val imported=local.copy(id=uid(),code="BACKUP-9")
        val old=Record(id="same-record",owner=local.id,kind="复查",title="本机版本",date="2026-02-01")
        val incoming=old.copy(owner=imported.id,title="备份不同版本")
        try{
            mergeBackupDesk(Desk(people=listOf(local),records=listOf(old)),Desk(people=listOf(imported),records=listOf(incoming)))
            fail("应拒绝覆盖不同内容")
        }catch(e:IllegalArgumentException){assertTrue(e.message.orEmpty().contains("记录 ID"))}
    }
    @Test fun sameHospitalNumberWithDifferentNameAbortsMerge(){
        val local=Patient(code="LOCAL-1",name="甲",hospitalIdentities=listOf(HospitalIdentity("合成医院","0007")))
        val imported=Patient(code="BACKUP-9",name="乙",hospitalIdentities=listOf(HospitalIdentity("合成医院","0007")))
        try{
            mergeBackupDesk(Desk(people=listOf(local)),Desk(people=listOf(imported)))
            fail("应拒绝把不同姓名自动合并")
        }catch(e:IllegalArgumentException){assertTrue(e.message.orEmpty().contains("姓名"))}
    }
}
