package cn.hemo.desk

import kotlinx.serialization.Serializable
import java.text.Normalizer
import java.util.Locale

// A hospital's exact, user-verified name (including campus if relevant) is its
// local namespace. This is not a national hospital registry or an alias resolver.
@Serializable data class HospitalIdentity(val hospital:String,val patientNumber:String)
internal fun identityText(s:String)=Normalizer.normalize(s,Normalizer.Form.NFKC).trim()
internal fun hospitalKey(s:String)=identityText(s).replace(Regex("\\s+")," ").lowercase(Locale.ROOT)
// Preserve leading zeros, punctuation and letter case. Never guess OCR substitutions.
internal fun numberKey(s:String)=identityText(s)
internal fun HospitalIdentity.key()=hospitalKey(hospital) to numberKey(patientNumber)
internal fun validateHospitalIdentities(people:List<Patient>){
    val seen=mutableSetOf<Pair<String,String>>()
    for(p in people){
        require(p.hospitalIdentities.size<=100){"单个档案医院编号过多"}
        for(link in p.hospitalIdentities){
            val (hospital,number)=link.key()
            require(hospital.isNotBlank()&&number.isNotBlank()&&hospital.length<=120&&number.length<=80&&
                link.hospital.none{it.isISOControl()}&&link.patientNumber.none{it.isISOControl()}){"请填写完整医院名称和患者 ID"}
            require(seen.add(hospital to number)){"该医院患者 ID 已登记，含归档患者，请核对后再保存"}
        }
    }
}

data class PatientMatch(val status:IdentityCheck,val patient:Patient?=null)
fun suggestLabPatient(meta:LabMetadata,people:List<Patient>):PatientMatch{
    val hospital=hospitalKey(meta.idIssuer)
    val number=numberKey(meta.reportedId)
    if(hospital.isBlank()||number.isBlank())return PatientMatch(
        if(meta.reportedName.isBlank()&&number.isBlank())IdentityCheck.MISSING else IdentityCheck.EXTERNAL_ID_UNLINKED)
    val found=people.filter{p->p.hospitalIdentities.any{it.key()==(hospital to number)}}
    if(found.size>1)return PatientMatch(IdentityCheck.AMBIGUOUS)
    val p=found.singleOrNull()?:return PatientMatch(IdentityCheck.EXTERNAL_ID_UNLINKED)
    if(p.archived || (meta.reportedName.isNotBlank()&&!identityText(meta.reportedName).equals(identityText(p.name),true)) ||
        (meta.reportedSex in listOf("男","女") && p.sex in listOf("男","女") && meta.reportedSex!=p.sex))
        return PatientMatch(IdentityCheck.CONFLICT)
    return PatientMatch(IdentityCheck.MATCH,p)
}

fun checkScopedLabIdentity(meta:LabMetadata,selected:Patient?,people:List<Patient>):IdentityCheck{
    if(selected==null)return IdentityCheck.MISSING
    if(selected.archived)return IdentityCheck.CONFLICT
    val name=identityText(meta.reportedName)
    if(name.isNotBlank()&&!name.equals(identityText(selected.name),true))return IdentityCheck.CONFLICT
    if(meta.reportedSex in listOf("男","女") && selected.sex in listOf("男","女") && meta.reportedSex!=selected.sex)
        return IdentityCheck.CONFLICT
    val match=suggestLabPatient(meta,people)
    if(match.status==IdentityCheck.MATCH)return if(match.patient?.id==selected.id)IdentityCheck.MATCH else IdentityCheck.CONFLICT
    if(match.status==IdentityCheck.CONFLICT||match.status==IdentityCheck.AMBIGUOUS)return match.status
    if(name.isNotBlank()&&people.count{identityText(it.name).equals(name,true)}>1)return IdentityCheck.AMBIGUOUS
    // An existing verified link for this exact issuer with a different ID is a conflict
    // only if there is an explicit issuer and number; do not infer from lab provider.
    if(meta.idIssuer.isNotBlank()&&meta.reportedId.isNotBlank()&&
        selected.hospitalIdentities.any{hospitalKey(it.hospital)==hospitalKey(meta.idIssuer)})return IdentityCheck.CONFLICT
    return match.status
}
