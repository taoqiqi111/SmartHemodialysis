package cn.smarthemodialysis.domain

import java.time.LocalDate
import java.time.Period
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

enum class Field(val title: String) {
    NUMBER("合成编号 *"), NAME("合成姓名 *"), FACILITY("合成机构 *"),
    SEX("性别"), BIRTH("出生年月 · YYYY-MM"), HEIGHT("身高 · cm"), WEIGHT("体重 · kg"),
    START("透析起始日 · YYYY-MM-DD"), FREQUENCY("每周透析次数"), SHIFT("班次"),
    ACCESS("血管通路"), PRESCRIPTION("透析处方摘要"), URINE("残余尿量 · mL/日"),
    URINE_DATE("尿量记录日期 · YYYY-MM-DD"), DISEASE("原发病"), CONDITIONS("合并症"),
    ALLERGY("过敏情况"), ADMISSIONS("住院史"), MEDICATION("用药史摘要"),
}

private val code = Regex("SYNTH-[A-Z0-9][A-Z0-9-]{0,31}")
private val decimal = Regex("[0-9]{1,6}(\\.[0-9]{1,4})?")

@Serializable
data class Profile(val values: Map<Field, String>) {
    operator fun get(field: Field) = values[field].orEmpty()
    val number get() = get(Field.NUMBER)
    val name get() = get(Field.NAME)
    val facility get() = get(Field.FACILITY)

    fun issue(today: LocalDate = LocalDate.now()): String? {
        if (!code.matches(number) || !code.matches(facility)) return "编号和机构请用 SYNTH- 加大写字母或数字"
        if (!name.matches(Regex("SYNTH-[\\p{L}0-9-]{1,32}"))) return "请用 SYNTH- 开头的虚构姓名"
        if (values.values.any { it.isBlank() || it != it.trim() || it.length > 300 || it.any(Char::isISOControl) })
            return "每项限 300 字，不能含控制字符"
        fun invalidDate(f: Field) = get(f).isNotEmpty() && runCatching {
            val date = LocalDate.parse(get(f))
            date.year > 0 && date <= today
        }.getOrDefault(false).not()
        if (invalidDate(Field.START) || invalidDate(Field.URINE_DATE)) return "日期须有效且不晚于今天"
        if (get(Field.BIRTH).isNotEmpty()) {
            val birth = runCatching { YearMonth.parse(get(Field.BIRTH)) }.getOrNull()
            if (birth == null || birth.year <= 0 || birth > YearMonth.from(today)) return "请检查出生年月"
            for (f in listOf(Field.START, Field.URINE_DATE)) {
                if (get(f).isNotEmpty() && LocalDate.parse(get(f)) < birth.atDay(1)) return "记录日期早于出生月份"
            }
        }
        for (f in listOf(Field.HEIGHT, Field.WEIGHT, Field.URINE)) {
            val raw = get(f)
            if (raw.isNotEmpty() && (!decimal.matches(raw) || (f != Field.URINE && raw.toBigDecimal().signum() == 0)))
                return "请检查${f.title}，最多 4 位小数"
        }
        if (get(Field.FREQUENCY).let { it.isNotEmpty() && !it.matches(Regex("[1-9][0-9]?")) })
            return "每周次数须为正整数"
        if (get(Field.URINE_DATE).isNotEmpty() && get(Field.URINE).isEmpty()) return "请同时填写残余尿量"
        return null
    }

    fun dialysisDuration(today: LocalDate = LocalDate.now()): String {
        val start = get(Field.START).takeIf { it.isNotEmpty() }?.let(LocalDate::parse) ?: return "未知"
        if (today < start) return "日期待核验"
        val p = Period.between(start, today)
        return "${p.years} 年 ${p.months} 月 ${p.days} 天"
    }

    fun approximateAge(today: LocalDate = LocalDate.now()): Long? =
        get(Field.BIRTH).takeIf { it.isNotEmpty() }?.let {
            ChronoUnit.YEARS.between(YearMonth.parse(it), YearMonth.from(today))
        }
}

@Serializable
data class Patient(
    val id: String,
    val profile: Profile,
    val archived: Boolean,
    val version: Long,
    val createdAt: Long,
    val updatedAt: Long,
    val zone: String,
) {
    init {
        require(id.startsWith("SYNTH-") && UUID.fromString(id.drop(6)).toString() == id.drop(6))
        require(version > 0 && createdAt > 0 && updatedAt >= createdAt)
    }
}

data class Summary(val id: String, val number: String, val name: String, val facility: String,
                   val shift: String?, val archived: Boolean)

class Conflict(val reason: String) : Exception(reason)
class SameName(val matches: List<Summary>) : Exception()

interface PatientRepository {
    val directory: Flow<List<Summary>>
    suspend fun load(id: String): Patient
    suspend fun save(previous: Patient?, input: Profile, confirmedMatches: Set<String> = emptySet()): Patient
    suspend fun archive(previous: Patient, archived: Boolean): Patient
}
