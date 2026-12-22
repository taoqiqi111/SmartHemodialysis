package cn.hemo.desk

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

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
}
