package cn.hemo.desk

internal fun mixedLabIdentity(pages:List<LabMetadata>):Boolean{
    fun distinct(values:List<String>)=values.map(::identityText).filter{it.isNotBlank()}.distinct().size>1
    return distinct(pages.map{it.reportedName})||distinct(pages.map{it.reportedId})||
        distinct(pages.map{it.idIssuer})||distinct(pages.map{it.reportedSex})||distinct(pages.map{it.sampleDate})
}
