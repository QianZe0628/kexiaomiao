package cn.edu.haust.campusassistant.core.fitness

import kotlin.math.roundToInt

enum class FitnessGender(val label: String) { MALE("男生"), FEMALE("女生") }
enum class FitnessGradeGroup(val label: String) { JUNIOR("大一 / 大二"), SENIOR("大三 / 大四") }
enum class CampusRunMode(val label: String) { REGULAR("常规年级（年度累计）"), FRESHMAN("大一新生（学期累计）") }

data class FitnessCalcInput(
    val gender: FitnessGender = FitnessGender.MALE,
    val gradeGroup: FitnessGradeGroup = FitnessGradeGroup.JUNIOR,
    val heightCm: Double? = null,
    val weightKg: Double? = null,
    val vitalMl: Double? = null,
    val run50Sec: Double? = null,
    val sitReachCm: Double? = null,
    val jumpCm: Double? = null,
    val strengthReps: Double? = null,
    val enduranceSec: Double? = null,
    val campusRunBonus: Int = 0,
)

data class FitnessItemScore(
    val name: String,
    val weightPct: Int,
    val score: Double?,
    val bonus: Double = 0.0,
    val display: String,
)

data class FitnessCalcResult(
    val items: List<FitnessItemScore>,
    val standardScore: Double,
    val bonusScore: Double,
    val totalScore: Double,
    val filledCount: Int,
    val level: String,
)

object FitnessStandardCalculator {
    private fun score(value: Double?, table: Array<Pair<Double, Int>>, lowerBetter: Boolean = false): Double? {
        if (value == null || !value.isFinite()) return null
        return (table.firstOrNull { (threshold, _) ->
            if (lowerBetter) value <= threshold else value >= threshold
        }?.second ?: 0).toDouble()
    }

    private val maleEnduranceBonus = intArrayOf(4, 8, 12, 16, 20, 23, 26, 29, 32, 35)
    private val femaleEnduranceBonus = intArrayOf(5, 10, 15, 20, 25, 30, 35, 40, 45, 50)
    private val sitUpBonus = intArrayOf(2, 4, 6, 7, 8, 9, 10, 11, 12, 13)

    fun calcCampusRunBonus(count: Int, mode: CampusRunMode): Int {
        if (count <= 0) return 0
        return if (mode == CampusRunMode.FRESHMAN) {
            when {
                count >= 91 -> 5
                count >= 81 -> 4
                count >= 71 -> 3
                count >= 61 -> 2
                count >= 50 -> 1
                else -> 0
            }
        } else {
            when {
                count >= 181 -> 5
                count >= 161 -> 4
                count >= 141 -> 3
                count >= 121 -> 2
                count >= 100 -> 1
                else -> 0
            }
        }
    }

    fun calcGraduationScore(y1: Double?, y2: Double?, y3: Double?, y4: Double?): Double? {
        val firstThree = listOfNotNull(y1, y2, y3).filter { it.isFinite() && it >= 0 }
        if (firstThree.isEmpty() || y4 == null || !y4.isFinite() || y4 < 0) return null
        val avg3 = (firstThree.average() * 100).roundToInt() / 100.0
        return ((avg3 * 0.5 + y4 * 0.5) * 100.0).roundToInt() / 100.0
    }

    fun parseEnduranceToSec(raw: String): Double? {
        val s = raw.trim().replace("′", "'").replace("’", "'").replace("：", ":")
        if (s.isBlank()) return null
        val m = Regex("""^(\d{1,2})\s*[':分.]\s*(\d{1,2})(?:["″秒])?$""").matchEntire(s)
        if (m != null) {
            val min = m.groupValues[1].toIntOrNull() ?: return null
            val sec = m.groupValues[2].toIntOrNull() ?: return null
            if (min <= 15 && sec in 0..59) return min * 60.0 + sec
        }
        val num = s.toDoubleOrNull() ?: return null
        return num.takeIf { it in 60.0..900.0 }?.roundToInt()?.toDouble()
    }

    fun calculate(input: FitnessCalcInput): FitnessCalcResult {
        val male = input.gender == FitnessGender.MALE
        val junior = input.gradeGroup == FitnessGradeGroup.JUNIOR
        val tableIndex = (if (male) 0 else 2) + (if (junior) 0 else 1)

        val bmiVal = if (input.heightCm != null && input.weightKg != null && input.heightCm > 80 && input.heightCm < 250 && input.weightKg > 20 && input.weightKg < 250) {
            val h = input.heightCm / 100.0
            (input.weightKg / (h * h) * 10).roundToInt() / 10.0
        } else {
            null
        }
        val bmiCategory = bmiVal?.let {
            when {
                it <= (if (male) 17.8 else 17.1) -> "低体重"
                it <= 23.9 -> "正常"
                it <= 27.9 -> "超重"
                else -> "肥胖"
            }
        }
        val bmiScore = when (bmiCategory) {
            "正常" -> 100.0
            "低体重", "超重" -> 80.0
            "肥胖" -> 60.0
            else -> null
        }

        val vitalThresholds = vital[tableIndex]
        val vitalScore = score(input.vitalMl?.takeIf { it > 0 }, vitalThresholds)

        val run50Thresholds = run50[tableIndex]
        val run50Score = score(input.run50Sec?.takeIf { it > 0 }, run50Thresholds, lowerBetter = true)

        val sitThresholds = sit[tableIndex]
        val sitScore = score(input.sitReachCm, sitThresholds)

        val jumpThresholds = jump[tableIndex]
        val jumpScore = score(input.jumpCm?.takeIf { it > 0 }, jumpThresholds)

        val strengthThresholds = strength[tableIndex]
        val reps = input.strengthReps?.takeIf { it.isFinite() && it >= 0 }?.let { kotlin.math.floor(it) }
        val strengthScore = score(reps, strengthThresholds)
        val extraReps = (reps ?: 0.0) - strengthThresholds[0].first
        val strengthBonus = if (male) extraReps.coerceIn(0.0, 10.0) else sitUpBonus.count { extraReps >= it }.toDouble()
        val enduranceThresholds = endurance[tableIndex]
        val enduranceTime = input.enduranceSec?.takeIf { it.isFinite() && it > 0 }
        val enduranceScore = score(enduranceTime, enduranceThresholds, lowerBetter = true)
        val faster = enduranceTime?.let { enduranceThresholds[0].first - it } ?: 0.0
        val enduranceBonus = (if (male) maleEnduranceBonus else femaleEnduranceBonus).count { faster >= it }.toDouble()
        val items = listOf(
            FitnessItemScore("BMI 体重指数", 15, bmiScore, 0.0, bmiVal?.let { String.format(java.util.Locale.ROOT, "%.1f · %s", it, bmiCategory) } ?: "—"),
            FitnessItemScore("肺活量", 15, vitalScore, 0.0, input.vitalMl?.let { "${it.toInt()} ml" } ?: "—"),
            FitnessItemScore("50 米跑", 20, run50Score, 0.0, input.run50Sec?.let { String.format(java.util.Locale.ROOT, "%.1f s", it) } ?: "—"),
            FitnessItemScore("坐位体前屈", 10, sitScore, 0.0, input.sitReachCm?.let { String.format(java.util.Locale.ROOT, "%.1f cm", it) } ?: "—"),
            FitnessItemScore("立定跳远", 10, jumpScore, 0.0, input.jumpCm?.let { "${it.toInt()} cm" } ?: "—"),
            FitnessItemScore(if (male) "引体向上" else "仰卧起坐", 10, strengthScore, strengthBonus, input.strengthReps?.let { "${it.toInt()} 次" } ?: "—"),
            FitnessItemScore(if (male) "1000 米跑" else "800 米跑", 20, enduranceScore, enduranceBonus, input.enduranceSec?.let { "${(it / 60).toInt()}'${(it % 60).toInt().toString().padStart(2, '0')}\"" } ?: "—"),
        )

        val filled = items.filter { it.score != null }
        val weightedSum = filled.sumOf { (it.score ?: 0.0) * it.weightPct / 100.0 }
        val bonus = strengthBonus + enduranceBonus + input.campusRunBonus.coerceIn(0, 5)
        val standard = (weightedSum * 10.0).roundToInt() / 10.0
        val total = standard + bonus
        val level = when {
            filled.isEmpty() -> "待录入"
            total >= 90.0 -> "优秀"
            total >= 80.0 -> "良好"
            total >= 60.0 -> "及格"
            else -> "不及格"
        }
        return FitnessCalcResult(
            items = items,
            standardScore = standard,
            bonusScore = (bonus * 10.0).roundToInt() / 10.0,
            totalScore = total,
            filledCount = filled.size,
            level = level,
        )
    }

    private val vital = arrayOf(
        arrayOf(5040.0 to 100, 4920.0 to 95, 4800.0 to 90, 4550.0 to 85, 4300.0 to 80, 4180.0 to 78, 4060.0 to 76, 3940.0 to 74, 3820.0 to 72, 3700.0 to 70, 3580.0 to 68, 3460.0 to 66, 3340.0 to 64, 3220.0 to 62, 3100.0 to 60, 2940.0 to 50, 2780.0 to 40, 2620.0 to 30, 2460.0 to 20, 2300.0 to 10),
        arrayOf(5140.0 to 100, 5020.0 to 95, 4900.0 to 90, 4650.0 to 85, 4400.0 to 80, 4280.0 to 78, 4160.0 to 76, 4040.0 to 74, 3920.0 to 72, 3800.0 to 70, 3680.0 to 68, 3560.0 to 66, 3440.0 to 64, 3320.0 to 62, 3200.0 to 60, 3030.0 to 50, 2860.0 to 40, 2690.0 to 30, 2520.0 to 20, 2350.0 to 10),
        arrayOf(3400.0 to 100, 3350.0 to 95, 3300.0 to 90, 3150.0 to 85, 3000.0 to 80, 2900.0 to 78, 2800.0 to 76, 2700.0 to 74, 2600.0 to 72, 2500.0 to 70, 2400.0 to 68, 2300.0 to 66, 2200.0 to 64, 2100.0 to 62, 2000.0 to 60, 1960.0 to 50, 1920.0 to 40, 1880.0 to 30, 1840.0 to 20, 1800.0 to 10),
        arrayOf(3450.0 to 100, 3400.0 to 95, 3350.0 to 90, 3200.0 to 85, 3050.0 to 80, 2950.0 to 78, 2850.0 to 76, 2750.0 to 74, 2650.0 to 72, 2550.0 to 70, 2450.0 to 68, 2350.0 to 66, 2250.0 to 64, 2150.0 to 62, 2050.0 to 60, 2010.0 to 50, 1970.0 to 40, 1930.0 to 30, 1890.0 to 20, 1850.0 to 10),
    )

    private val run50 = arrayOf(
        arrayOf(6.7 to 100, 6.8 to 95, 6.9 to 90, 7.0 to 85, 7.1 to 80, 7.3 to 78, 7.5 to 76, 7.7 to 74, 7.9 to 72, 8.1 to 70, 8.3 to 68, 8.5 to 66, 8.7 to 64, 8.9 to 62, 9.1 to 60, 9.3 to 50, 9.5 to 40, 9.7 to 30, 9.9 to 20, 10.1 to 10),
        arrayOf(6.6 to 100, 6.7 to 95, 6.8 to 90, 6.9 to 85, 7.0 to 80, 7.2 to 78, 7.4 to 76, 7.6 to 74, 7.8 to 72, 8.0 to 70, 8.2 to 68, 8.4 to 66, 8.6 to 64, 8.8 to 62, 9.0 to 60, 9.2 to 50, 9.4 to 40, 9.6 to 30, 9.8 to 20, 10.0 to 10),
        arrayOf(7.5 to 100, 7.6 to 95, 7.7 to 90, 8.0 to 85, 8.3 to 80, 8.5 to 78, 8.7 to 76, 8.9 to 74, 9.1 to 72, 9.3 to 70, 9.5 to 68, 9.7 to 66, 9.9 to 64, 10.1 to 62, 10.3 to 60, 10.5 to 50, 10.7 to 40, 10.9 to 30, 11.1 to 20, 11.3 to 10),
        arrayOf(7.4 to 100, 7.5 to 95, 7.6 to 90, 7.9 to 85, 8.2 to 80, 8.4 to 78, 8.6 to 76, 8.8 to 74, 9.0 to 72, 9.2 to 70, 9.4 to 68, 9.6 to 66, 9.8 to 64, 10.0 to 62, 10.2 to 60, 10.4 to 50, 10.6 to 40, 10.8 to 30, 11.0 to 20, 11.2 to 10),
    )

    private val sit = arrayOf(
        arrayOf(24.9 to 100, 23.1 to 95, 21.3 to 90, 19.5 to 85, 17.7 to 80, 16.3 to 78, 14.9 to 76, 13.5 to 74, 12.1 to 72, 10.7 to 70, 9.3 to 68, 7.9 to 66, 6.5 to 64, 5.1 to 62, 3.7 to 60, 2.7 to 50, 1.7 to 40, 0.7 to 30, -0.3 to 20, -1.3 to 10),
        arrayOf(25.1 to 100, 23.3 to 95, 21.5 to 90, 19.9 to 85, 18.2 to 80, 16.8 to 78, 15.4 to 76, 14.0 to 74, 12.6 to 72, 11.2 to 70, 9.8 to 68, 8.4 to 66, 7.0 to 64, 5.6 to 62, 4.2 to 60, 3.2 to 50, 2.2 to 40, 1.2 to 30, 0.2 to 20, -0.8 to 10),
        arrayOf(25.8 to 100, 24.0 to 95, 22.2 to 90, 20.6 to 85, 19.0 to 80, 17.7 to 78, 16.4 to 76, 15.1 to 74, 13.8 to 72, 12.5 to 70, 11.2 to 68, 9.9 to 66, 8.6 to 64, 7.3 to 62, 6.0 to 60, 5.2 to 50, 4.4 to 40, 3.6 to 30, 2.8 to 20, 2.0 to 10),
        arrayOf(26.3 to 100, 24.4 to 95, 22.4 to 90, 21.0 to 85, 19.5 to 80, 18.2 to 78, 16.9 to 76, 15.6 to 74, 14.3 to 72, 13.0 to 70, 11.7 to 68, 10.4 to 66, 9.1 to 64, 7.8 to 62, 6.5 to 60, 5.7 to 50, 4.9 to 40, 4.1 to 30, 3.3 to 20, 2.5 to 10),
    )

    private val jump = arrayOf(
        arrayOf(273.0 to 100, 268.0 to 95, 263.0 to 90, 256.0 to 85, 248.0 to 80, 244.0 to 78, 240.0 to 76, 236.0 to 74, 232.0 to 72, 228.0 to 70, 224.0 to 68, 220.0 to 66, 216.0 to 64, 212.0 to 62, 208.0 to 60, 203.0 to 50, 198.0 to 40, 193.0 to 30, 188.0 to 20, 183.0 to 10),
        arrayOf(275.0 to 100, 270.0 to 95, 265.0 to 90, 258.0 to 85, 250.0 to 80, 246.0 to 78, 242.0 to 76, 238.0 to 74, 234.0 to 72, 230.0 to 70, 226.0 to 68, 222.0 to 66, 218.0 to 64, 214.0 to 62, 210.0 to 60, 205.0 to 50, 200.0 to 40, 195.0 to 30, 190.0 to 20, 185.0 to 10),
        arrayOf(207.0 to 100, 201.0 to 95, 195.0 to 90, 188.0 to 85, 181.0 to 80, 178.0 to 78, 175.0 to 76, 172.0 to 74, 169.0 to 72, 166.0 to 70, 163.0 to 68, 160.0 to 66, 157.0 to 64, 154.0 to 62, 151.0 to 60, 146.0 to 50, 141.0 to 40, 136.0 to 30, 131.0 to 20, 126.0 to 10),
        arrayOf(208.0 to 100, 202.0 to 95, 196.0 to 90, 189.0 to 85, 182.0 to 80, 179.0 to 78, 176.0 to 76, 173.0 to 74, 170.0 to 72, 167.0 to 70, 164.0 to 68, 161.0 to 66, 158.0 to 64, 155.0 to 62, 152.0 to 60, 147.0 to 50, 142.0 to 40, 137.0 to 30, 132.0 to 20, 127.0 to 10),
    )

    private val strength = arrayOf(
        arrayOf(19.0 to 100, 18.0 to 95, 17.0 to 90, 16.0 to 85, 15.0 to 80, 14.0 to 76, 13.0 to 72, 12.0 to 68, 11.0 to 64, 10.0 to 60, 9.0 to 50, 8.0 to 40, 7.0 to 30, 6.0 to 20, 5.0 to 10),
        arrayOf(20.0 to 100, 19.0 to 95, 18.0 to 90, 17.0 to 85, 16.0 to 80, 15.0 to 76, 14.0 to 72, 13.0 to 68, 12.0 to 64, 11.0 to 60, 10.0 to 50, 9.0 to 40, 8.0 to 30, 7.0 to 20, 6.0 to 10),
        arrayOf(56.0 to 100, 54.0 to 95, 52.0 to 90, 49.0 to 85, 46.0 to 80, 44.0 to 78, 42.0 to 76, 40.0 to 74, 38.0 to 72, 36.0 to 70, 34.0 to 68, 32.0 to 66, 30.0 to 64, 28.0 to 62, 26.0 to 60, 24.0 to 50, 22.0 to 40, 20.0 to 30, 18.0 to 20, 16.0 to 10),
        arrayOf(57.0 to 100, 55.0 to 95, 53.0 to 90, 50.0 to 85, 47.0 to 80, 45.0 to 78, 43.0 to 76, 41.0 to 74, 39.0 to 72, 37.0 to 70, 35.0 to 68, 33.0 to 66, 31.0 to 64, 29.0 to 62, 27.0 to 60, 25.0 to 50, 23.0 to 40, 21.0 to 30, 19.0 to 20, 17.0 to 10),
    )

    private val endurance = arrayOf(
        arrayOf(197.0 to 100, 202.0 to 95, 207.0 to 90, 214.0 to 85, 222.0 to 80, 227.0 to 78, 232.0 to 76, 237.0 to 74, 242.0 to 72, 247.0 to 70, 252.0 to 68, 257.0 to 66, 262.0 to 64, 267.0 to 62, 272.0 to 60, 292.0 to 50, 312.0 to 40, 332.0 to 30, 352.0 to 20, 372.0 to 10),
        arrayOf(195.0 to 100, 200.0 to 95, 205.0 to 90, 212.0 to 85, 220.0 to 80, 225.0 to 78, 230.0 to 76, 235.0 to 74, 240.0 to 72, 245.0 to 70, 250.0 to 68, 255.0 to 66, 260.0 to 64, 265.0 to 62, 270.0 to 60, 290.0 to 50, 310.0 to 40, 330.0 to 30, 350.0 to 20, 370.0 to 10),
        arrayOf(198.0 to 100, 204.0 to 95, 210.0 to 90, 217.0 to 85, 224.0 to 80, 229.0 to 78, 234.0 to 76, 239.0 to 74, 244.0 to 72, 249.0 to 70, 254.0 to 68, 259.0 to 66, 264.0 to 64, 269.0 to 62, 274.0 to 60, 284.0 to 50, 294.0 to 40, 304.0 to 30, 314.0 to 20, 324.0 to 10),
        arrayOf(196.0 to 100, 202.0 to 95, 208.0 to 90, 215.0 to 85, 222.0 to 80, 227.0 to 78, 232.0 to 76, 237.0 to 74, 242.0 to 72, 247.0 to 70, 252.0 to 68, 257.0 to 66, 262.0 to 64, 267.0 to 62, 272.0 to 60, 282.0 to 50, 292.0 to 40, 302.0 to 30, 312.0 to 20, 322.0 to 10),
    )
}
