package cn.hemo.desk

import org.junit.Assert.*
import org.junit.Test

class P1GovernanceTest{
    private val source=P1Source("L1","合成","https://example.org","2026-01-01","synthetic public source for verification","r","v1")
    private val record=Record(id="r",owner="",kind="资料",title="合成",source="https://example.org",date="2026-01-01",notes=source.text,documentInfo=DocumentInfo(version="v1"))
    @Test fun indexInvalidatesChangedOrDeletedRecords(){
        assertTrue(p1CurrentIndexedSource(source,listOf(record)))
        assertFalse(p1CurrentIndexedSource(source,emptyList()))
        assertFalse(p1CurrentIndexedSource(source,listOf(record.copy(documentInfo=DocumentInfo(version="v2")))))
        assertFalse(p1CurrentIndexedSource(source,listOf(record.copy(done=true))))
        assertFalse(p1CurrentIndexedSource(source,listOf(record.copy(owner="patient"))))
        assertFalse(p1CurrentIndexedSource(source,listOf(record.copy(group=P1_SUMMARY_GROUP))))
    }
    @Test fun indexKeyIgnoresSessionIdButNotVersionOrModel(){
        val ns=p1IndexNamespace("https://example.org/v1","model")
        assertEquals(p1IndexKey(ns,source),p1IndexKey(ns,source.copy(id="I1")))
        assertNotEquals(p1IndexKey(ns,source),p1IndexKey(ns,source.copy(version="v2")))
        assertNotEquals(ns,p1IndexNamespace("https://example.org/v1","other"))
        assertFalse(p1IndexVectorValid(listOf(0.0,0.0)))
        assertFalse(p1IndexVectorValid(listOf(Double.NaN)))
    }
    @Test fun independentReviewRejectsMissingClaim(){
        val a=P1Answer(listOf(P1Claim("合成",listOf(P1Citation("L1","synthetic public source")))),emptyList())
        val raw="""{"claims":[],"sources":[{"sourceId":"L1","flags":["insufficient_text"]}]}"""
        assertTrue(runCatching{p1ParseIndependentReview(raw,a,listOf(source))}.isFailure)
        val valid="""{"claims":[{"claimIndex":1,"verdict":"unclear","reason":"资料不足"}],"sources":[{"sourceId":"L1","flags":["insufficient_text"]}]}"""
        assertEquals("unclear",p1ParseIndependentReview(valid,a,listOf(source)).claims.single().verdict)
    }
    @Test fun registryRequiresVersionAndVerbatimQuote(){
        val label=record.copy(group="说明书")
        val r=p1BuildRuleReview("合成","监测",label,"synthetic public source","审核员","合成测试","2026-02-01","2026-01-01")
        assertEquals(P1_RULE_GROUP,r.group)
        assertTrue(p1LocalSources(listOf(r),"synthetic").isEmpty())
        assertTrue(runCatching{p1BuildRuleReview("合成","监测",label,"not present in source","审核员","测试","2026-02-01","2026-01-01")}.isFailure)
        assertTrue(runCatching{p1BuildRuleReview("合成","监测",label.copy(documentInfo=DocumentInfo()),"synthetic public source","审核员","测试","2026-02-01","2026-01-01")}.isFailure)
    }

    @Test fun ruleReviewExpiresAndDetectsChangedVersion(){
        val label=record.copy(group="说明书")
        val r=p1BuildRuleReview("合成","监测",label,"synthetic public source","审核员","合成测试","2026-02-01","2026-01-01")
        assertEquals("审核已逾期",p1RuleReviewStatus(r,listOf(label),java.time.LocalDate.parse("2026-02-02")))
        assertTrue(p1RuleReviewStatus(r,listOf(label.copy(documentInfo=DocumentInfo(version="v2")))).contains("版本变化"))
    }
}
