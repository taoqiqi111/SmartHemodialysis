package cn.hemo.desk

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

class P2ClinicalTest{
    private fun accessRecord(owner:String,id:String,date:String,event:String,status:String="使用中",next:String="")=
        Record(owner=owner,kind="通路",title=event,date=date,accessEvent=AccessEvent(accessId=id,type="AVF",side="左侧",site="前臂",event=event,accessStatus=status,nextReview=next,thrill="可触及",bruit="可闻",flowMlMin="650"))
    @Test fun accessTimelineGroupsEventsAndUsesLatestState(){
        val a=accessRecord("P","A1","2026-11-01","建立",next="2026-12-01")
        val b=accessRecord("P","A1","2026-11-20","日常检查",status="功能异常待评估",next="2026-12-30")
        val row=accessOverviews(listOf(a,b)).single()
        assertEquals(2,row.eventCount);assertEquals("2026-11-20",row.lastEventDate)
        assertEquals("功能异常待评估",row.status);assertEquals("2026-12-30",row.nextReview)
    }
    @Test fun accessReviewStatusUsesDateOnly(){
        val row=accessOverviews(listOf(accessRecord("P","A1","2026-11-01","日常检查",next="2026-12-21"))).single()
        assertEquals("已逾期",row.reviewState(LocalDate.parse("2026-12-22")))
        assertEquals("今日复查",row.reviewState(LocalDate.parse("2026-12-21")))
        assertEquals("待复查",row.reviewState(LocalDate.parse("2026-12-20")))
    }
    @Test fun latestEventCanClearOldReviewDateAndRemovedAccessIsNotActive(){
        val a=accessRecord("P","A1","2026-11-01","日常检查",next="2026-12-01")
        val b=accessRecord("P","A1","2026-11-20","拔除/废弃",status="已拔除",next="")
        val row=accessOverviews(listOf(a,b)).single()
        assertEquals("",row.nextReview)
        val patient=Patient(id="P",code="P",name="Synthetic")
        assertEquals(0,longitudinalSummary(patient,listOf(a,b),LocalDate.parse("2026-12-22")).accessCount)
    }
    @Test fun accessMeasurementsAndDatesAreValidated(){
        val base=Record(owner="P",kind="通路",title="AVF检查",accessEvent=AccessEvent(accessId="A",type="AVF",event="日常检查"))
        assertTrue(runCatching{validateCareRecord(base.copy(accessEvent=base.accessEvent!!.copy(stenosisPercent="101")),emptyList())}.isFailure)
        assertTrue(runCatching{validateCareRecord(base.copy(accessEvent=base.accessEvent!!.copy(flowMlMin="-1")),emptyList())}.isFailure)
        assertTrue(runCatching{validateCareRecord(base.copy(accessEvent=base.accessEvent!!.copy(reviewedAt="2026/12/22")),emptyList())}.isFailure)
        assertTrue(runCatching{validateCareRecord(base.copy(accessEvent=base.accessEvent!!.copy(stenosisPercent="35",flowMlMin="650",reviewedAt="2026-12-22")),emptyList())}.isSuccess)
    }
    @Test fun longitudinalSummaryUsesOnlyVerifiedLabsAndRecordedFacts(){
        val p=Patient(id="P",code="P",name="Synthetic")
        val verified=Record(owner="P",kind="化验",title="生化",date="2026-12-01",rows=listOf(ResultRow("血钾","4.8","mmol/L")),labMetadata=LabMetadata(verified=true))
        val unverified=verified.copy(id=uid(),date="2026-12-20",rows=listOf(ResultRow("血钾","9.9","mmol/L")),labMetadata=LabMetadata(verified=false))
        val dialysis=Record(owner="P",kind="透析",title="HD",date="2026-12-10",treatmentSession=TreatmentSession(actualMinutes="240",preKg="60",postKg="58",machineUfMl="2000",preBun="24",postBun="8"))
        val summary=longitudinalSummary(p,listOf(verified,unverified,dialysis),LocalDate.parse("2026-12-22"))
        assertEquals(1,summary.verifiedLabCount);assertEquals("4.8",summary.latestLabs.single().value)
        assertEquals(1,summary.dialysisSessionCount);assertEquals("2026-12-10",summary.lastDialysisDate)
    }
    @Test fun reportDateFilterAndEscapingAreSafe(){
        val p=Patient(id="P",code="P-1",name="<script>alert(1)</script>")
        val a=Record(owner="P",kind="症状",title="test",date="2026-12-01",notes="<img src=x>")
        val b=a.copy(id=uid(),date="2026-12-20")
        val options=ClinicalReportOptions(startDate="2026-12-10",endDate="2026-12-31",includeProfile=false,includeMedication=false,includeLabs=false,includeDialysis=false,includeFollowups=false,includeAccess=false,includeSymptoms=true,includeEducation=false)
        val filtered=reportRecords(listOf(a,b),options)
        assertEquals(listOf(b.id),filtered.map{it.id})
        val html=buildClinicalReportHtml(p,listOf(a,b),options,"2026-12-22")
        assertFalse(html.contains("<script>"));assertTrue(html.contains("&lt;script&gt;"))
        assertFalse(html.contains("2026-12-01"))
        assertTrue(runCatching{reportRecords(listOf(a),options.copy(startDate="2026-12-31",endDate="2026-12-01"))}.isFailure)
    }
    @Test fun accessTimelineNeverMergesDifferentPatientsWithSameAccessId(){
        val a=accessRecord("P1","A1","2026-11-01","建立")
        val b=accessRecord("P2","A1","2026-11-20","日常检查")
        val overviews=accessOverviews(listOf(a,b))
        assertEquals(2,overviews.size)
        assertEquals(setOf("P1","P2"),overviews.map{it.latest.owner}.toSet())
    }
    @Test fun accessIdCannotChangeTypeOrSideWithinOnePatient(){
        val old=accessRecord("P","A1","2026-11-01","建立")
        val changedType=old.copy(id=uid(),accessEvent=old.accessEvent!!.copy(type="AVG"))
        val changedSide=old.copy(id=uid(),accessEvent=old.accessEvent!!.copy(side="右侧"))
        assertTrue(runCatching{validateCareRecord(changedType,listOf(old))}.isFailure)
        assertTrue(runCatching{validateCareRecord(changedSide,listOf(old))}.isFailure)
        assertTrue(runCatching{validateCareRecord(old.copy(id=uid(),date="2026-11-02"),listOf(old))}.isSuccess)
    }
    @Test fun legacyAccessEventPayloadDecodesWithDefaults(){
        val old=Json.decodeFromString<AccessEvent>("""{"accessId":"LEGACY-1","type":"AVF","event":"建立"}""")
        assertEquals("LEGACY-1",old.accessId)
        assertEquals("",old.accessStatus)
        assertEquals("",old.flowMlMin)
        assertEquals("",old.reviewer)
        val legacyRecord=Json.decodeFromString<Record>("""{"owner":"P","kind":"通路","title":"旧版通路记录","accessEvent":{"accessId":"LEGACY-1","type":"AVF","event":"建立"}}""")
        assertEquals("LEGACY-1",legacyRecord.accessEvent?.accessId)
        assertEquals("",legacyRecord.accessEvent?.flowMlMin)
        val roundTrip=Json.decodeFromString<AccessEvent>(Json.encodeToString(old))
        assertEquals(old,roundTrip)
    }
    @Test fun reportIsPatientScopedAndContainsP2ClinicalSections(){
        val p=Patient(id="P",code="P-1",name="Synthetic",clinical=ClinicalMemory(primaryDisease="合成病史"))
        val records=listOf(
            Record(owner="P",kind="用药",title="示例药物",date="2026-12-01",medication=MedicationPlan(product="示例产品",ingredient="示例成分",dose="1",unit="片",route="口服",frequency="每日一次")),
            Record(owner="P",kind="化验",title="合成化验",date="2026-12-02",rows=listOf(ResultRow("血钾","4.8","mmol/L","3.5-5.5"))),
            Record(owner="P",kind="透析处方",title="HD处方",date="2026-12-03",treatmentPrescription=TreatmentPrescription(modality="HD",minutes="240",bloodFlow="250",dialysateFlow="500",dialyzer="FX80")),
            Record(owner="P",kind="透析",title="HD治疗",date="2026-12-04",treatmentSession=TreatmentSession(actualMinutes="240",preKg="60",postKg="58",machineUfMl="1800",preBun="24",postBun="8")),
            Record(owner="P",kind="复查",title="复查血钾",date="2026-12-05",followup=FollowupLink(reviewedOn="2026-12-06",outcome="人工核对",rescheduleReason="交通安排")),
            Record(owner="P",kind="通路",title="AVF检查",date="2026-12-07",accessEvent=AccessEvent(accessId="AVF-1",type="AVF",side="左侧",site="前臂",event="日常检查",accessStatus="使用中",flowMlMin="650",stenosisPercent="20",recirculationPercent="2",reviewer="演示检查员",reviewedAt="2026-12-07",infectionAssessment="已记录",lastCannulationDate="2026-12-06")),
            Record(owner="P",kind="症状",title="透析中不适",date="2026-12-08",notes="合成症状记录"),
            Record(owner="P",kind="宣教",title="通路宣教",date="2026-12-09",education=EducationEntry(topic="血管通路",adherence="未评估",agreedPlan="共同计划")),
            Record(owner="OTHER",kind="症状",title="OTHER-PATIENT-SECRET",date="2026-12-08",notes="不得出现在本患者报告")
        )
        val html=buildClinicalReportHtml(p,records,ClinicalReportOptions(),"2026-12-22")
        listOf("合成病史","示例产品","血钾","FX80","URR","复查血钾","交通安排","AVF-1","狭窄","演示检查员","透析中不适","血管通路","通路宣教").forEach{assertTrue("missing "+it,html.contains(it))}
        assertFalse(html.contains("OTHER-PATIENT-SECRET"))
        assertTrue(html.contains("本报告仅汇总本机录入资料"))
    }
    @Test fun reportSectionTogglesExcludeDisabledClinicalData(){
        val p=Patient(id="P",code="P",name="Synthetic")
        val lab=Record(owner="P",kind="化验",title="化验",date="2026-12-01",rows=listOf(ResultRow("特殊血钾标记","4.8","mmol/L")))
        val html=buildClinicalReportHtml(p,listOf(lab),ClinicalReportOptions(includeLabs=false,includeMedication=false,includeDialysis=false,includeFollowups=false,includeAccess=false,includeSymptoms=false,includeEducation=false),"2026-12-22")
        assertFalse(html.contains("特殊血钾标记"))
        assertTrue(html.contains("患者临床工作报告"))
    }

}
