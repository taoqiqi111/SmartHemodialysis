package cn.hemo.desk

import org.junit.Assert.*
import org.junit.Test
import kotlinx.serialization.json.Json

class PatientIdentityTest{
    private val a=Patient(code="LOCAL-A",name="合成甲",sex="女",hospitalIdentities=listOf(HospitalIdentity("医院甲","001"),HospitalIdentity("医院乙","XYZ")))
    private val b=Patient(code="LOCAL-B",name="合成乙",hospitalIdentities=listOf(HospitalIdentity("医院乙","001")))
    @Test fun sameNumberDifferentHospitals(){
        assertEquals(a,suggestLabPatient(LabMetadata(reportedId="001",idIssuer="医院甲"),listOf(a,b)).patient)
        assertEquals(b,suggestLabPatient(LabMetadata(reportedId="001",idIssuer="医院乙"),listOf(a,b)).patient)
        assertEquals(a,suggestLabPatient(LabMetadata(reportedId="XYZ",idIssuer="医院乙"),listOf(a,b)).patient)
    }
    @Test fun noIssuerNoGuess(){
        assertNull(suggestLabPatient(LabMetadata(reportedId="001",institution="医院甲"),listOf(a,b)).patient)
        assertNull(suggestLabPatient(LabMetadata(reportedId="LOCAL-A"),listOf(a,b)).patient)
        assertNull(suggestLabPatient(LabMetadata(reportedId="1",idIssuer="医院甲"),listOf(a,b)).patient)
    }
    @Test fun duplicateAcrossArchivedBlocked(){
        val c=b.copy(archived=true,hospitalIdentities=listOf(HospitalIdentity(" 医院甲 ","００１")))
        assertTrue(runCatching{validateHospitalIdentities(listOf(a,c))}.isFailure)
        assertTrue(runCatching{Desk(people=listOf(a)).upsert(c)}.isFailure)
    }
    @Test fun mismatchedDemographicsAndArchived(){
        val meta=LabMetadata(reportedId="001",idIssuer="医院甲")
        assertEquals(IdentityCheck.CONFLICT,suggestLabPatient(meta.copy(reportedName="错误姓名"),listOf(a,b)).status)
        assertEquals(IdentityCheck.CONFLICT,suggestLabPatient(meta.copy(reportedSex="男"),listOf(a,b)).status)
        assertEquals(IdentityCheck.CONFLICT,suggestLabPatient(meta,listOf(a.copy(archived=true),b)).status)
    }
    @Test fun oldProfileDecodesWithoutLinks(){
        val old=Json.decodeFromString<Patient>("""{"id":"legacy","code":"OLD","name":"合成旧档案"}""")
        assertTrue(old.hospitalIdentities.isEmpty())
        assertEquals(IdentityCheck.EXTERNAL_ID_UNLINKED,checkLabIdentity(LabMetadata(reportedId="OLD"),old,listOf(old)))
    }
    @Test fun explicitIssuerNotLabProvider(){
        val meta=labDraft("姓名：合成甲\n患者ID：001\n发号医院：医院甲\n检验机构：医院乙\n性别：女\n年龄：48岁").metadata
        assertEquals("医院甲",meta.idIssuer)
        assertEquals("医院乙",meta.institution)
        assertEquals("女",meta.reportedSex)
        assertEquals("48",meta.reportedAge)
    }
}
