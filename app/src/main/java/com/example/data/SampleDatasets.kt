package com.example.data

import android.content.Context
import com.example.model.CellAlignment
import com.example.model.Dataset
import com.example.model.MeasurementLevel
import com.example.model.MissingSpec
import com.example.model.VariableDef
import com.example.model.VariableType
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.random.Random

data class SampleCatalogEntry(
    val fileName: String,
    val title: String,
    val summary: String,
    val casesCount: Int,
    val varsCount: Int,
    val isBuiltInReady: Boolean = true,
    val assetPath: String? = null,
    val builder: () -> Dataset
)

object SampleDatasets {

    fun createDemoSav(): Dataset {
        val rng = Random(28042026)
        val variables = listOf(
            VariableDef(
                name = "age",
                type = VariableType.NUMERIC,
                width = 4,
                decimals = 0,
                label = "Age in years",
                missing = MissingSpec.Discrete(listOf("999")),
                valueLabels = mapOf("999" to "No Response"),
                measure = MeasurementLevel.SCALE
            ),
            VariableDef(
                name = "marital",
                type = VariableType.NUMERIC,
                width = 4,
                decimals = 0,
                label = "Marital status",
                valueLabels = mapOf("0" to "Unmarried", "1" to "Married"),
                measure = MeasurementLevel.NOMINAL
            ),
            VariableDef(
                name = "address",
                type = VariableType.NUMERIC,
                width = 4,
                decimals = 0,
                label = "Years at current address",
                measure = MeasurementLevel.SCALE
            ),
            VariableDef(
                name = "income",
                type = VariableType.NUMERIC,
                width = 8,
                decimals = 2,
                label = "Household income in thousands",
                measure = MeasurementLevel.SCALE
            ),
            VariableDef(
                name = "inccat",
                type = VariableType.NUMERIC,
                width = 4,
                decimals = 0,
                label = "Income category in thousands",
                valueLabels = mapOf(
                    "1" to "Under $25",
                    "2" to "$25 - $49",
                    "3" to "$50 - $74",
                    "4" to "$75+"
                ),
                measure = MeasurementLevel.ORDINAL
            ),
            VariableDef(
                name = "car",
                type = VariableType.NUMERIC,
                width = 8,
                decimals = 2,
                label = "Price of primary vehicle",
                measure = MeasurementLevel.SCALE
            ),
            VariableDef(
                name = "ed",
                type = VariableType.NUMERIC,
                width = 4,
                decimals = 0,
                label = "Level of education",
                valueLabels = mapOf(
                    "1" to "Did not complete high school",
                    "2" to "High school degree",
                    "3" to "Some college",
                    "4" to "College degree",
                    "5" to "Post-undergraduate degree"
                ),
                measure = MeasurementLevel.ORDINAL
            ),
            VariableDef(
                name = "employ",
                type = VariableType.NUMERIC,
                width = 4,
                decimals = 0,
                label = "Years with current employer",
                measure = MeasurementLevel.SCALE
            ),
            VariableDef(
                name = "retire",
                type = VariableType.NUMERIC,
                width = 4,
                decimals = 0,
                label = "Retired",
                valueLabels = mapOf("0" to "No", "1" to "Yes"),
                measure = MeasurementLevel.NOMINAL
            ),
            VariableDef(
                name = "jobsat",
                type = VariableType.NUMERIC,
                width = 4,
                decimals = 0,
                label = "Job satisfaction",
                valueLabels = mapOf(
                    "1" to "Highly dissatisfied",
                    "2" to "Somewhat dissatisfied",
                    "3" to "Neutral",
                    "4" to "Somewhat satisfied",
                    "5" to "Highly satisfied"
                ),
                measure = MeasurementLevel.ORDINAL
            ),
            VariableDef(
                name = "gender",
                type = VariableType.STRING,
                width = 4,
                decimals = 0,
                label = "Gender",
                valueLabels = mapOf("f" to "Female", "m" to "Male"),
                align = CellAlignment.LEFT,
                measure = MeasurementLevel.NOMINAL
            ),
            VariableDef(
                name = "reside",
                type = VariableType.NUMERIC,
                width = 4,
                decimals = 0,
                label = "Number of people in household",
                measure = MeasurementLevel.SCALE
            ),
            VariableDef(
                name = "wireless",
                type = VariableType.NUMERIC,
                width = 4,
                decimals = 0,
                label = "Wireless service",
                valueLabels = mapOf("0" to "No", "1" to "Yes"),
                measure = MeasurementLevel.NOMINAL
            ),
            VariableDef(
                name = "internet",
                type = VariableType.NUMERIC,
                width = 4,
                decimals = 0,
                label = "Internet",
                valueLabels = mapOf("0" to "No", "1" to "Yes"),
                measure = MeasurementLevel.NOMINAL
            ),
            VariableDef(
                name = "owntv",
                type = VariableType.NUMERIC,
                width = 4,
                decimals = 0,
                label = "Owns TV",
                valueLabels = mapOf("0" to "No", "1" to "Yes"),
                measure = MeasurementLevel.NOMINAL
            ),
            VariableDef(
                name = "ownpda",
                type = VariableType.NUMERIC,
                width = 4,
                decimals = 0,
                label = "Owns PDA",
                valueLabels = mapOf("0" to "No", "1" to "Yes"),
                measure = MeasurementLevel.NOMINAL
            ),
            VariableDef(
                name = "response",
                type = VariableType.NUMERIC,
                width = 4,
                decimals = 0,
                label = "Response",
                valueLabels = mapOf("0" to "No", "1" to "Yes"),
                measure = MeasurementLevel.NOMINAL
            )
        )

        val cases = List(240) { idx ->
            val age = rng.nextInt(19, 76)
            val maritalProb = if (age > 28) 0.54 else 0.25
            val marital = if (rng.nextDouble() < maritalProb) 1 else 0
            val address = rng.nextInt(0, (age - 17).coerceAtLeast(2))
            val edRoll = rng.nextDouble()
            val ed = when {
                edRoll < 0.21 -> 1
                edRoll < 0.51 -> 2
                edRoll < 0.72 -> 3
                edRoll < 0.93 -> 4
                else -> 5
            }
            val retire = if (age >= 63 && rng.nextDouble() < 0.65) 1 else 0
            val maxEmploy = (age - 18).coerceAtLeast(1)
            val employ = if (retire == 1) rng.nextInt(5, maxEmploy.coerceAtLeast(6)) else rng.nextInt(0, (maxEmploy * 0.75).toInt().coerceAtLeast(2))
            val jobsat = rng.nextInt(1, 6)
            // Make income right-skewed and positively correlated with jobsat & ed
            val baseLog = 3.1 + (jobsat - 1) * 0.22 + (ed - 1) * 0.14 + rng.nextDouble(-0.55, 0.75)
            val rawIncome = exp(baseLog).let { if (idx % 47 == 0) it * 3.8 else it }
            val income = (rawIncome.coerceIn(9.0, 980.0) * 100.0).roundToInt() / 100.0
            val inccat = when {
                income < 25.0 -> 1
                income < 50.0 -> 2
                income < 75.0 -> 3
                else -> 4
            }
            val car = ((income * rng.nextDouble(0.28, 0.56)).coerceIn(6.0, 120.0) * 100.0).roundToInt() / 100.0
            val gender = if (rng.nextDouble() < 0.495) "f" else "m"
            val reside = if (marital == 1) rng.nextInt(2, 6) else rng.nextInt(1, 4)
            val wireless = if (rng.nextDouble() < 0.39) 1 else 0
            val internet = if (rng.nextDouble() < 0.48) 1 else 0
            val owntv = if (rng.nextDouble() < 0.988) 1 else 0
            // Wireless owners are much more likely to own a PDA
            val pdaProb = if (wireless == 1) 0.42 else 0.07
            val ownpda = if (rng.nextDouble() < pdaProb) 1 else 0
            val respProb = if (income > 50) 0.26 else 0.14
            val response = if (rng.nextDouble() < respProb) 1 else 0

            mapOf(
                "age" to age.toString(),
                "marital" to marital.toString(),
                "address" to address.toString(),
                "income" to String.format(java.util.Locale.US, "%.2f", income),
                "inccat" to inccat.toString(),
                "car" to String.format(java.util.Locale.US, "%.2f", car),
                "ed" to ed.toString(),
                "employ" to employ.toString(),
                "retire" to retire.toString(),
                "jobsat" to jobsat.toString(),
                "gender" to gender,
                "reside" to reside.toString(),
                "wireless" to wireless.toString(),
                "internet" to internet.toString(),
                "owntv" to owntv.toString(),
                "ownpda" to ownpda.toString(),
                "response" to response.toString()
            )
        }

        return Dataset(
            id = "sample_demo",
            name = "demo.sav",
            fileName = "demo.sav",
            description = "Survey of consumer demographics, income, and technology ownership.",
            variables = variables,
            cases = cases
        )
    }

    fun loadAssetXlsx(context: Context, assetPath: String, fileName: String): Dataset {
        return ExcelReader.parseSingleXlsxSheetToDataset(
            openStream = { context.assets.open(assetPath) },
            targetPath = "xl/worksheets/sheet1.xml",
            sheetName = "Data",
            workbookFileName = fileName,
            hasHeaderRow = true,
            normalizePersianDigits = false,
            sanitizeVarName = { raw ->
                val cleaned = raw.trim().replace(Regex("[^A-Za-z0-9_@#$.]"), "_")
                cleaned.ifBlank { "var" }.take(64)
            }
        )
    }

    val catalog: List<SampleCatalogEntry> = listOf(
        SampleCatalogEntry(
            fileName = "clinical_trial_500.xlsx",
            title = "Clinical Trial Outcomes (Excel)",
            summary = "English clinical dataset: arm, site, vitals, cholesterol, HbA1c, CRP, pain score, recovery days, adherence.",
            casesCount = 500,
            varsCount = 20,
            assetPath = "samples/clinical_trial_500.xlsx"
        ) { createEmptyDataset("clinical_trial_500") },
        SampleCatalogEntry(
            fileName = "hr_workforce_500.xlsx",
            title = "HR Workforce Analytics (Excel)",
            summary = "English HR dataset: department, role level, tenure, salary, bonus, overtime, engagement, burnout, attrition.",
            casesCount = 500,
            varsCount = 20,
            assetPath = "samples/hr_workforce_500.xlsx"
        ) { createEmptyDataset("hr_workforce_500") },
        SampleCatalogEntry(
            fileName = "student_performance_480.xlsx",
            title = "Student Academic Study (Excel)",
            summary = "English education dataset: cohort, program, study hours, attendance, midterm, lab, project, final, GPA.",
            casesCount = 480,
            varsCount = 20,
            assetPath = "samples/student_performance_480.xlsx"
        ) { createEmptyDataset("student_performance_480") },
        SampleCatalogEntry(
            fileName = "ecommerce_retail_500.xlsx",
            title = "E-Commerce Orders & Churn (Excel)",
            summary = "English retail dataset: region, channel, segment, orders, AOV, discount, shipping, CSAT, NPS, revenue.",
            casesCount = 500,
            varsCount = 20,
            assetPath = "samples/ecommerce_retail_500.xlsx"
        ) { createEmptyDataset("ecommerce_retail_500") },
        SampleCatalogEntry(
            fileName = "consumer_survey_450.xlsx",
            title = "Consumer Brand Survey (Excel)",
            summary = "English market survey: age group, income tier, brand trust, quality, usability, loyalty index, overall satisfaction.",
            casesCount = 450,
            varsCount = 20,
            assetPath = "samples/consumer_survey_450.xlsx"
        ) { createEmptyDataset("consumer_survey_450") }
    )

    fun createSampleDelimitedText(): String = buildString {
        appendLine("Age\tGender\tMarital Status\tAddress\tIncome\tIncome Category\tJob Category")
        appendLine("55\t f\t1\t12\t72.00\t3.00\t3")
        appendLine("56\t m\t0\t29\t153.00\t4.00\t3")
        appendLine("28\tf\tno answer\t9\t28.00\t2.00\t1")
        appendLine("24\t m\t1\t4\t26.00\t2.00\t1")
        appendLine("25\t m\tno answer\t2\t23.00\t1.00\t2")
        appendLine("45\t m\t0\t9\t76.00\t4.00\t2")
        appendLine("44\t m\t1\t17\t144.00\t4.00\t3")
        appendLine("46\t m\tno answer\t20\t75.00\t4.00\t3")
        appendLine("41\t m\tno answer\t10\t26.00\t2.00\t2")
        appendLine("29\tf\tno answer\t4\t19.00\t1.00\t2")
        appendLine("34\t m\t0\t6\t64.00\t3.00\t2")
        appendLine("52\t f\t1\t14\t112.00\t4.00\t3")
    }

    fun createEmptyDataset(name: String = "Untitled"): Dataset {
        val vars = listOf(
            VariableDef("var00001", VariableType.NUMERIC, 8, 2, "", measure = MeasurementLevel.SCALE),
            VariableDef("var00002", VariableType.NUMERIC, 8, 2, "", measure = MeasurementLevel.SCALE),
            VariableDef("var00003", VariableType.NUMERIC, 8, 2, "", measure = MeasurementLevel.SCALE)
        )
        return Dataset(
            name = name,
            fileName = "$name.sav",
            description = "Blank user dataset",
            variables = vars,
            cases = List(12) { emptyMap() }
        )
    }
}
