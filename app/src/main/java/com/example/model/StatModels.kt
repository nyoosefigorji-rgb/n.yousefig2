package com.example.model

import androidx.compose.ui.graphics.Color
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.BitSet
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.pow

enum class MeasurementLevel(val displayName: String) {
    SCALE("Scale"),
    ORDINAL("Ordinal"),
    NOMINAL("Nominal")
}

enum class VariableType(val displayName: String, val defaultWidth: Int, val defaultDecimals: Int) {
    NUMERIC("Numeric", 8, 2),
    COMMA("Comma", 8, 2),
    DOT("Dot", 8, 2),
    SCIENTIFIC("Scientific notation", 8, 2),
    DATE("Date", 10, 0),
    DOLLAR("Dollar", 10, 2),
    STRING("String", 12, 0),
    RESTRICTED_NUMERIC("Restricted Numeric", 8, 0);

    val isNumericLike: Boolean
        get() = this != STRING && this != DATE
}

enum class CellAlignment(val displayName: String) {
    LEFT("Left"),
    CENTER("Center"),
    RIGHT("Right")
}

sealed class MissingSpec {
    data object None : MissingSpec()
    data class Discrete(val values: List<String>) : MissingSpec()
    data class RangePlusDiscrete(val low: Double, val high: Double, val discrete: String? = null) : MissingSpec()

    fun summary(): String = when (this) {
        is None -> "None"
        is Discrete -> if (values.isEmpty()) "None" else values.joinToString(", ")
        is RangePlusDiscrete -> buildString {
            append("${formatCompact(low)} thru ${formatCompact(high)}")
            if (!discrete.isNullOrBlank()) append(", $discrete")
        }
    }

    private fun formatCompact(v: Double): String {
        val clean = normalizeNegativeZero(v, 6)
        return if (clean % 1.0 == 0.0) clean.toLong().toString() else clean.toString()
    }
}

enum class VariableRole(val displayName: String) {
    INPUT("Input"),
    TARGET("Target"),
    BOTH("Both"),
    NONE("None"),
    PARTITION("Partition"),
    SPLIT("Split")
}

data class VariableDef(
    val name: String,
    val type: VariableType = VariableType.NUMERIC,
    val width: Int = type.defaultWidth,
    val decimals: Int = type.defaultDecimals,
    val label: String = "",
    val valueLabels: Map<String, String> = emptyMap(),
    val missing: MissingSpec = MissingSpec.None,
    val align: CellAlignment = if (type == VariableType.STRING) CellAlignment.LEFT else CellAlignment.RIGHT,
    val measure: MeasurementLevel = if (type == VariableType.STRING) MeasurementLevel.NOMINAL else MeasurementLevel.SCALE,
    val dateFormat: String = "dd-MMM-yyyy",
    val dollarFormat: String = "$#,##0",
    val columns: Int = 8,
    val role: VariableRole = VariableRole.INPUT
) {
    fun displayHeader(mode: OutputLabelDisplayMode = OutputLabelDisplayMode.BOTH): String = when (mode) {
        OutputLabelDisplayMode.NAMES -> name
        OutputLabelDisplayMode.LABELS -> label.ifBlank { name }
        OutputLabelDisplayMode.BOTH -> if (label.isNotBlank()) "$label [$name]" else name
    }

    fun isMissingValue(rawValue: String?): Boolean {
        if (rawValue == null) return true
        val trimmed = if (type == VariableType.STRING) rawValue else rawValue.trim()
        if (type != VariableType.STRING && (trimmed.isEmpty() || trimmed == ".")) return true
        return when (missing) {
            is MissingSpec.None -> false
            is MissingSpec.Discrete -> {
                if (type == VariableType.STRING) {
                    // String missing values are case-sensitive
                    missing.values.any { it == rawValue }
                } else {
                    val num = trimmed.toLocalizedDoubleOrNull()
                    missing.values.any { mv ->
                        val mvNum = mv.toLocalizedDoubleOrNull()
                        if (num != null && mvNum != null) num == mvNum else mv.trim() == trimmed
                    }
                }
            }
            is MissingSpec.RangePlusDiscrete -> {
                if (type == VariableType.STRING) return false
                val num = trimmed.toLocalizedDoubleOrNull() ?: return false
                val inRange = num >= missing.low && num <= missing.high
                val matchesDiscrete = missing.discrete?.toLocalizedDoubleOrNull()?.let { it == num } ?: false
                inRange || matchesDiscrete
            }
        }
    }

    fun formatValue(rawValue: String?, showValueLabels: Boolean): String {
        if (rawValue == null || (type != VariableType.STRING && rawValue.trim().isEmpty())) {
            return if (type == VariableType.STRING) "" else "."
        }
        val cleanKey = if (type == VariableType.STRING) rawValue else normalizeNumericKey(rawValue)
        if (showValueLabels) {
            val matched = valueLabels[rawValue]
                ?: valueLabels[cleanKey]
                ?: valueLabels.entries.firstOrNull { (k, _) ->
                    val kNum = k.toLocalizedDoubleOrNull()
                    val vNum = rawValue.toLocalizedDoubleOrNull()
                    kNum != null && vNum != null && kNum == vNum
                }?.value
            if (matched != null) return matched
        }
        if (type == VariableType.STRING || type == VariableType.DATE) {
            return rawValue
        }
        val num = rawValue.toLocalizedDoubleOrNull() ?: return rawValue
        return formatNumeric(num)
    }

    fun formatNumeric(num: Double): String {
        if (num.isNaN() || num.isInfinite()) return "."
        if (type == VariableType.SCIENTIFIC) {
            val cleanSci = if (num == 0.0) 0.0 else num
            val sci = String.format(Locale.US, "%.${decimals.coerceIn(1, 6)}E", cleanSci)
            return if (sci.startsWith("-0.") || sci.startsWith("-0E")) sci.substring(1) else sci
        }
        val decClamped = decimals.coerceIn(0, 8)
        val cleanNum = normalizeNegativeZero(
            num,
            if (type == VariableType.RESTRICTED_NUMERIC) 0 else decClamped
        )
        val pattern = when (type) {
            VariableType.COMMA, VariableType.DOLLAR -> DecimalFormatCache.patternGrouped(decClamped)
            VariableType.RESTRICTED_NUMERIC -> DecimalFormatCache.patternZeros(width.coerceIn(1, 12))
            else -> DecimalFormatCache.patternPlain(decClamped)
        }
        val df = DecimalFormatCache.get(pattern)
        val formattedRaw = if (type == VariableType.RESTRICTED_NUMERIC) df.format(cleanNum.toLong()) else df.format(cleanNum)
        val raw = stripLeadingMinusIfZero(formattedRaw)
        return when (type) {
            VariableType.DOT -> raw.replace(',', 'X').replace('.', ',').replace('X', '.')
            VariableType.DOLLAR -> "$$raw"
            else -> raw
        }
    }

    private fun normalizeNumericKey(raw: String): String {
        val trimmed = raw.trim()
        val d = trimmed.toLocalizedDoubleOrNull() ?: return trimmed
        val clean = normalizeNegativeZero(d, 8)
        return if (clean % 1.0 == 0.0 && clean in -9e15..9e15) clean.toLong().toString() else clean.toString()
    }
}

private object DecimalFormatCache {
    private val localMap = object : ThreadLocal<HashMap<String, DecimalFormat>>() {
        override fun initialValue(): HashMap<String, DecimalFormat> = HashMap(16)
    }
    private val plainPatterns = Array(9) { dec -> if (dec == 0) "0" else "0." + "0".repeat(dec) }
    private val groupedPatterns = Array(9) { dec -> if (dec == 0) "#,##0" else "#,##0." + "0".repeat(dec) }
    private val zeroPatterns = Array(13) { w -> if (w == 0) "0" else "0".repeat(w) }

    fun patternPlain(dec: Int): String = plainPatterns[dec.coerceIn(0, 8)]
    fun patternGrouped(dec: Int): String = groupedPatterns[dec.coerceIn(0, 8)]
    fun patternZeros(width: Int): String = zeroPatterns[width.coerceIn(1, 12)]

    fun get(pattern: String): DecimalFormat {
        val map = localMap.get()!!
        return map.getOrPut(pattern) { DecimalFormat(pattern) }
    }
}

/**
 * Memory-efficient flyweight Map<String, String> for dataset rows.
 * All rows of a Dataset share a single [columnIndex] map while each row holds only a flat String array.
 * Cuts per-row heap overhead by ~75-85% compared to per-row LinkedHashMaps.
 */
class CompactRowMap(
    private val columnIndex: Map<String, Int>,
    private val cellValues: Array<String>
) : AbstractMap<String, String>() {

    override val size: Int
        get() = columnIndex.size

    override fun containsKey(key: String): Boolean = columnIndex.containsKey(key)

    override operator fun get(key: String): String? {
        val idx = columnIndex[key] ?: return null
        return if (idx in cellValues.indices) cellValues[idx] else ""
    }

    fun withUpdated(key: String, newValue: String): CompactRowMap {
        val existingIdx = columnIndex[key]
        if (existingIdx != null) {
            val nextVals = if (cellValues.size >= columnIndex.size) {
                cellValues.copyOf()
            } else {
                Array(columnIndex.size) { i -> if (i < cellValues.size) cellValues[i] else "" }
            }
            nextVals[existingIdx] = newValue
            return CompactRowMap(columnIndex, nextVals)
        }
        val nextIndex = LinkedHashMap<String, Int>(columnIndex.size + 1)
        nextIndex.putAll(columnIndex)
        nextIndex[key] = columnIndex.size
        val nextVals = Array(nextIndex.size) { i ->
            if (i < cellValues.size) cellValues[i] else if (i == nextIndex.size - 1) newValue else ""
        }
        return CompactRowMap(nextIndex, nextVals)
    }

    override val entries: MutableSet<MutableMap.MutableEntry<String, String>>
        get() = object : AbstractMutableSet<MutableMap.MutableEntry<String, String>>() {
            override val size: Int get() = columnIndex.size
            override fun add(element: MutableMap.MutableEntry<String, String>): Boolean =
                throw UnsupportedOperationException()

            override fun iterator(): MutableIterator<MutableMap.MutableEntry<String, String>> {
                val keyIter = columnIndex.entries.iterator()
                return object : MutableIterator<MutableMap.MutableEntry<String, String>> {
                    override fun hasNext(): Boolean = keyIter.hasNext()
                    override fun next(): MutableMap.MutableEntry<String, String> {
                        val (k, idx) = keyIter.next()
                        val v = if (idx in cellValues.indices) cellValues[idx] else ""
                        return java.util.AbstractMap.SimpleImmutableEntry(k, v)
                    }
                    override fun remove() = throw UnsupportedOperationException()
                }
            }
        }

    companion object {
        fun buildIndex(columnNames: List<String>): Map<String, Int> {
            val map = LinkedHashMap<String, Int>(columnNames.size * 2)
            columnNames.forEachIndexed { idx, name -> map[name] = idx }
            return map
        }

        fun updateColumnAcrossCases(
            cases: List<Map<String, String>>,
            variableNames: List<String>,
            targetCol: String,
            computeValue: (idx: Int, row: Map<String, String>) -> String
        ): List<Map<String, String>> {
            val orderedCols = if (variableNames.any { it == targetCol }) variableNames else variableNames + targetCol
            val colIndex = buildIndex(orderedCols)
            val targetIdx = colIndex[targetCol]!!
            val out = ArrayList<Map<String, String>>(cases.size)
            for (rIdx in cases.indices) {
                val row = cases[rIdx]
                val vals = Array(orderedCols.size) { cIdx ->
                    if (cIdx == targetIdx) computeValue(rIdx, row)
                    else row[orderedCols[cIdx]] ?: ""
                }
                out.add(CompactRowMap(colIndex, vals))
            }
            return out
        }
    }
}

enum class SplitFileMode(val title: String) {
    ANALYZE_ALL("Analyze all cases, do not create groups"),
    COMPARE_GROUPS("Compare groups"),
    ORGANIZE_BY_GROUPS("Organize output by groups")
}

data class SplitFileConfig(
    val mode: SplitFileMode = SplitFileMode.ANALYZE_ALL,
    val groupingVars: List<String> = emptyList(),
    val sortBeforeSplit: Boolean = true
) {
    val isActive: Boolean
        get() = mode != SplitFileMode.ANALYZE_ALL && groupingVars.isNotEmpty()
}

enum class SelectCasesMode(val title: String) {
    ALL_CASES("All cases"),
    IF_CONDITION("If condition is satisfied"),
    RANDOM_SAMPLE("Random sample of cases"),
    TIME_OR_CASE_RANGE("Based on time or case range"),
    FILTER_VARIABLE("Use filter variable")
}

enum class UnselectedTreatment(val title: String) {
    FILTER_OUT("Filter out unselected cases"),
    COPY_TO_NEW_DATASET("Copy selected cases to a new dataset"),
    DELETE_UNSELECTED("Delete unselected cases")
}

data class SelectCasesConfig(
    val mode: SelectCasesMode = SelectCasesMode.ALL_CASES,
    val ifExpression: String = "",
    val randomIsExact: Boolean = false,
    val randomApproxPercent: Int = 50,
    val randomExactCount: Int = 50,
    val randomFromFirst: Int = 100,
    val rangeFirstCase: Int = 1,
    val rangeLastCase: Int = 50,
    val filterVarName: String = "",
    val treatment: UnselectedTreatment = UnselectedTreatment.FILTER_OUT,
    val newDatasetName: String = "FilteredDataset"
) {
    val isFiltering: Boolean
        get() = mode != SelectCasesMode.ALL_CASES
}

/**
 * Compact BitSet-backed List<Boolean> replacing boxed ArrayList<Boolean> (~16 bytes/row -> 1 bit/row,
 * or 0 bytes when all cases are active).
 */
class CompactFilterFlags private constructor(
    private val sizeVal: Int,
    private val bits: BitSet?
) : AbstractList<Boolean>() {

    override val size: Int get() = sizeVal

    override fun get(index: Int): Boolean {
        if (index < 0 || index >= sizeVal) throw IndexOutOfBoundsException("Index $index out of bounds for length $sizeVal")
        return bits == null || bits.get(index)
    }

    fun isAllTrue(): Boolean = bits == null

    fun countTrue(): Int = bits?.cardinality() ?: sizeVal

    fun withAppended(flag: Boolean): CompactFilterFlags {
        if (bits == null && flag) return CompactFilterFlags(sizeVal + 1, null)
        val next = BitSet(sizeVal + 1)
        if (bits == null) {
            next.set(0, sizeVal)
        } else {
            next.or(bits)
        }
        if (flag) next.set(sizeVal)
        return CompactFilterFlags(sizeVal + 1, next)
    }

    companion object {
        fun allTrue(size: Int): CompactFilterFlags = CompactFilterFlags(size.coerceAtLeast(0), null)

        fun fromFlags(flags: List<Boolean>): CompactFilterFlags {
            if (flags is CompactFilterFlags) return flags
            var anyFalse = false
            for (i in flags.indices) {
                if (!flags[i]) {
                    anyFalse = true
                    break
                }
            }
            if (!anyFalse) return CompactFilterFlags(flags.size, null)
            val bs = BitSet(flags.size)
            for (i in flags.indices) {
                if (flags[i]) bs.set(i)
            }
            return CompactFilterFlags(flags.size, bs)
        }

        fun fromBooleanArray(arr: BooleanArray): CompactFilterFlags {
            var anyFalse = false
            for (b in arr) {
                if (!b) {
                    anyFalse = true
                    break
                }
            }
            if (!anyFalse) return CompactFilterFlags(arr.size, null)
            val bs = BitSet(arr.size)
            for (i in arr.indices) {
                if (arr[i]) bs.set(i)
            }
            return CompactFilterFlags(arr.size, bs)
        }
    }
}

class StringDictColumn(
    val dictionary: Array<String>,
    val codes: IntArray
)

data class Dataset(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val fileName: String,
    val description: String = "",
    val variables: List<VariableDef>,
    val cases: List<Map<String, String>>,
    val splitFileConfig: SplitFileConfig = SplitFileConfig(),
    val selectCasesConfig: SelectCasesConfig = SelectCasesConfig(),
    val activeFilterFlags: List<Boolean> = CompactFilterFlags.allTrue(cases.size),
    val weightVariable: String? = null
) {
    @Transient
    private var cachedActiveIndices: IntArray? = null

    private sealed interface CachedColumnEntry {
        val bytes: Long
        class Numeric(val data: DoubleArray, override val bytes: Long) : CachedColumnEntry
        class Dict(val data: StringDictColumn, override val bytes: Long) : CachedColumnEntry
    }

    @Transient
    private val cacheLock = Any()

    @Transient
    private val perKeyLocks = ConcurrentHashMap<String, Any>()

    @Transient
    private val columnCache = LinkedHashMap<String, CachedColumnEntry>(16, 0.75f, true)

    @Transient
    private var totalCachedColBytes: Long = 0L

    fun getVariable(name: String): VariableDef? = variables.firstOrNull { it.name.equals(name, ignoreCase = true) }

    fun getActiveIndices(): IntArray {
        cachedActiveIndices?.let { return it }
        val flags = activeFilterFlags
        val allTrue = (flags is CompactFilterFlags && flags.isAllTrue()) ||
            (flags.size == cases.size && flags.all { it })
        val out = if (allTrue) {
            IntArray(cases.size) { it }
        } else {
            val tmp = IntArray(cases.size)
            var count = 0
            for (i in cases.indices) {
                if (flags.getOrElse(i) { true }) {
                    tmp[count++] = i
                }
            }
            if (count == tmp.size) tmp else tmp.copyOf(count)
        }
        cachedActiveIndices = out
        return out
    }

    private fun storeColumnEntry(cacheKey: String, entry: CachedColumnEntry) {
        val budget = com.example.engine.MemoryResourceGuard.columnCacheBudgetBytes()
        if (budget <= 0L || entry.bytes > budget / 2L) return
        synchronized(cacheLock) {
            val existing = columnCache.remove(cacheKey)
            if (existing != null) {
                totalCachedColBytes = (totalCachedColBytes - existing.bytes).coerceAtLeast(0L)
            }
            columnCache[cacheKey] = entry
            totalCachedColBytes += entry.bytes
            val it = columnCache.entries.iterator()
            while (totalCachedColBytes > budget && it.hasNext()) {
                val eldest = it.next()
                totalCachedColBytes = (totalCachedColBytes - eldest.value.bytes).coerceAtLeast(0L)
                it.remove()
            }
        }
    }

    /**
     * Returns a lazily cached primitive DoubleArray over ALL cases (`Double.NaN` for missing/non-numeric).
     * Bounded by an LRU byte budget with per-column stampede protection.
     */
    fun getNumericColumn(varName: String): DoubleArray {
        val cacheKey = "N:${varName.lowercase(Locale.ROOT)}"
        synchronized(cacheLock) {
            (columnCache[cacheKey] as? CachedColumnEntry.Numeric)?.let { return it.data }
        }
        val keyLock = perKeyLocks.computeIfAbsent(cacheKey) { Any() }
        synchronized(keyLock) {
            synchronized(cacheLock) {
                (columnCache[cacheKey] as? CachedColumnEntry.Numeric)?.let { return it.data }
            }
            val vDef = getVariable(varName) ?: return DoubleArray(cases.size) { Double.NaN }
            val canonicalName = vDef.name
            val arr = DoubleArray(cases.size) { Double.NaN }
            for (i in cases.indices) {
                val raw = cases[i][canonicalName]
                if (!vDef.isMissingValue(raw)) {
                    val parsed = raw.toLocalizedDoubleOrNull()
                    if (parsed != null && !parsed.isNaN() && !parsed.isInfinite()) {
                        arr[i] = parsed
                    }
                }
            }
            val bytes = 24L + arr.size.toLong() * 8L
            storeColumnEntry(cacheKey, CachedColumnEntry.Numeric(arr, bytes))
            return arr
        }
    }

    /**
     * Returns a lazily cached dictionary-encoded String column (-1 = missing).
     * Bounded by an LRU byte budget with per-column stampede protection.
     */
    fun getStringDictColumn(varName: String): StringDictColumn {
        val cacheKey = "S:${varName.lowercase(Locale.ROOT)}"
        synchronized(cacheLock) {
            (columnCache[cacheKey] as? CachedColumnEntry.Dict)?.let { return it.data }
        }
        val keyLock = perKeyLocks.computeIfAbsent(cacheKey) { Any() }
        synchronized(keyLock) {
            synchronized(cacheLock) {
                (columnCache[cacheKey] as? CachedColumnEntry.Dict)?.let { return it.data }
            }
            val vDef = getVariable(varName)
            val canonicalName = vDef?.name ?: varName
            val dictList = ArrayList<String>(32)
            val dictMap = HashMap<String, Int>(64)
            val codes = IntArray(cases.size) { -1 }
            for (i in cases.indices) {
                val raw = cases[i][canonicalName]
                if (vDef != null && vDef.isMissingValue(raw)) continue
                val s = raw.orEmpty()
                val code = dictMap.getOrPut(s) {
                    val idx = dictList.size
                    dictList.add(s)
                    idx
                }
                codes[i] = code
            }
            val dictArr = dictList.toTypedArray()
            val col = StringDictColumn(dictArr, codes)
            var bytes = 40L + codes.size.toLong() * 4L + dictArr.size.toLong() * 48L
            for (s in dictArr) bytes += s.length.toLong() * 2L
            storeColumnEntry(cacheKey, CachedColumnEntry.Dict(col, bytes))
            return col
        }
    }

    fun cachedColumnBytes(): Long = synchronized(cacheLock) { totalCachedColBytes }

    fun estimateFootprintBytes(): Long {
        val rowOverhead = if (cases.firstOrNull() is CompactRowMap) 48L else 120L
        val cellBytes = if (cases.firstOrNull() is CompactRowMap) 12L else 36L
        val tableBytes = cases.size.toLong() * (rowOverhead + variables.size.toLong() * cellBytes)
        return tableBytes + cachedColumnBytes()
    }

    fun releaseColumnCaches() {
        synchronized(cacheLock) {
            columnCache.clear()
            totalCachedColBytes = 0L
        }
        perKeyLocks.clear()
        cachedActiveIndices = null
    }

    fun activeCases(): List<Map<String, String>> {
        val flags = activeFilterFlags
        if ((flags is CompactFilterFlags && flags.isAllTrue()) ||
            (flags.size == cases.size && flags.all { it })
        ) return cases
        val indices = getActiveIndices()
        val out = ArrayList<Map<String, String>>(indices.size)
        for (i in indices) out.add(cases[i])
        return out
    }

    fun activeCasesWithIndices(): List<Pair<Int, Map<String, String>>> {
        val indices = getActiveIndices()
        val out = ArrayList<Pair<Int, Map<String, String>>>(indices.size)
        for (idx in indices) out.add(idx to cases[idx])
        return out
    }

    fun selectedCount(): Int {
        val flags = activeFilterFlags
        if (flags is CompactFilterFlags) return flags.countTrue()
        var c = 0
        for (i in flags.indices) {
            if (flags[i]) c++
        }
        return c
    }

    fun caseWeight(row: Map<String, String>): Double {
        val wName = weightVariable ?: return 1.0
        val wVar = getVariable(wName) ?: return 1.0
        val raw = row[wVar.name]
        if (wVar.isMissingValue(raw)) return 0.0
        val w = raw.toLocalizedDoubleOrNull() ?: return 0.0
        return if (w > 0.0 && !w.isNaN() && !w.isInfinite()) w else 0.0
    }
}

enum class WorkspaceWindow(val label: String) {
    DATA_EDITOR("Data Editor"),
    OUTPUT_VIEWER("Output Viewer"),
    SYNTAX_EDITOR("Syntax Editor")
}

enum class DataEditorTab {
    DATA_VIEW,
    VARIABLE_VIEW
}

enum class OutputLabelDisplayMode(val label: String) {
    LABELS("Labels"),
    NAMES("Names"),
    BOTH("Names and Labels")
}

enum class AppLanguage(val code: String, val displayName: String) {
    EN("en", "English"),
    FA("fa", "فارسی")
}

fun normalizeDigits(input: String): String {
    if (input.isEmpty()) return input
    var needsNorm = false
    for (i in 0 until input.length) {
        val ch = input[i]
        if (ch in '۰'..'۹' || ch in '٠'..'٩' || ch == '٫' || ch == '٬' ||
            ch == '\u2212' || ch == '\uFE63' || ch == '\uFF0D' ||
            ch == '\u200E' || ch == '\u200F' || ch == '\u202A' || ch == '\u202B' || ch == '\u202C'
        ) {
            needsNorm = true
            break
        }
    }
    if (!needsNorm) return input
    val sb = StringBuilder(input.length)
    for (ch in input) {
        when (ch) {
            in '۰'..'۹' -> sb.append(('0'.code + (ch.code - '۰'.code)).toChar())
            in '٠'..'٩' -> sb.append(('0'.code + (ch.code - '٠'.code)).toChar())
            '٫' -> sb.append('.')
            '٬' -> sb.append(',')
            '\u2212', '\uFE63', '\uFF0D' -> sb.append('-')
            '\u200E', '\u200F', '\u202A', '\u202B', '\u202C' -> {}
            else -> sb.append(ch)
        }
    }
    return sb.toString()
}

fun String?.toLocalizedDoubleOrNull(): Double? {
    if (this == null) return null
    val norm = normalizeDigits(this).trim().replace(",", "")
    if (norm.isEmpty()) return null
    return norm.toDoubleOrNull()
}

@JvmName("parseLocalizedDouble")
fun toLocalizedDoubleOrNull(raw: String?): Double? = raw.toLocalizedDoubleOrNull()

fun String?.toLocalizedIntOrNull(): Int? {
    if (this == null) return null
    val norm = normalizeDigits(this).trim().replace(",", "")
    if (norm.isEmpty()) return null
    return norm.toIntOrNull()
}

@JvmName("parseLocalizedInt")
fun toLocalizedIntOrNull(raw: String?): Int? = raw.toLocalizedIntOrNull()

fun String?.toLocalizedLongOrNull(): Long? {
    if (this == null) return null
    val norm = normalizeDigits(this).trim().replace(",", "")
    if (norm.isEmpty()) return null
    return norm.toLongOrNull()
}

@JvmName("parseLocalizedLong")
fun toLocalizedLongOrNull(raw: String?): Long? = raw.toLocalizedLongOrNull()

fun normalizeNegativeZero(value: Double, decimals: Int = 6): Double {
    if (value.isNaN() || value.isInfinite()) return value
    if (value == 0.0) return 0.0
    val dec = decimals.coerceIn(0, 12)
    val threshold = 0.5 * 10.0.pow(-dec)
    return if (value < 0.0 && abs(value) < threshold) 0.0 else value
}

fun stripLeadingMinusIfZero(formatted: String): String {
    if (!formatted.startsWith("-")) return formatted
    var hasDigit = false
    for (i in 1 until formatted.length) {
        val ch = formatted[i]
        if (ch in '1'..'9') return formatted
        if (ch == '0') hasDigit = true
        else if (ch != '.' && ch != ',' && ch != '%') return formatted
    }
    return if (hasDigit) formatted.substring(1) else formatted
}

fun formatCleanDecimal(value: Double, decimals: Int, nanText: String = "."): String {
    if (value.isNaN() || value.isInfinite()) return nanText
    val dec = decimals.coerceIn(0, 8)
    val clean = normalizeNegativeZero(value, dec)
    val raw = String.format(Locale.US, "%.${dec}f", clean)
    return stripLeadingMinusIfZero(raw)
}

enum class OutputValueDisplayMode(val label: String) {
    LABELS("Labels"),
    VALUES("Values"),
    BOTH("Values and Labels")
}

data class TableLookStyle(
    val id: String,
    val name: String,
    val headerBgHex: Long,
    val headerTextHex: Long,
    val rowLabelBgHex: Long,
    val rowLabelTextHex: Long,
    val dataBgHex: Long,
    val alternateRowBgHex: Long?,
    val dataTextHex: Long,
    val borderHex: Long,
    val titleTextHex: Long,
    val borderWidthDp: Float = 1f,
    val cellPaddingH: Int = 10,
    val cellPaddingV: Int = 6
)

object PredefinedTableLooks {
    val SystemDefault = TableLookStyle(
        id = "system_default",
        name = "<System Default>",
        headerBgHex = 0xFFEBF1F8,
        headerTextHex = 0xFF0F172A,
        rowLabelBgHex = 0xFFF8FAFC,
        rowLabelTextHex = 0xFF0F172A,
        dataBgHex = 0xFFFFFFFF,
        alternateRowBgHex = null,
        dataTextHex = 0xFF0F172A,
        borderHex = 0xFFCBD5E1,
        titleTextHex = 0xFF0B2545
    )
    val Academic = TableLookStyle(
        id = "academic",
        name = "Academic",
        headerBgHex = 0xFFFFFFFF,
        headerTextHex = 0xFF111827,
        rowLabelBgHex = 0xFFFFFFFF,
        rowLabelTextHex = 0xFF111827,
        dataBgHex = 0xFFFFFFFF,
        alternateRowBgHex = null,
        dataTextHex = 0xFF111827,
        borderHex = 0xFF111827,
        titleTextHex = 0xFF111827,
        borderWidthDp = 1.2f
    )
    val BlueYellowContrast = TableLookStyle(
        id = "blue_yellow_contrast",
        name = "BlueYellowContrast",
        headerBgHex = 0xFF0F3A7D,
        headerTextHex = 0xFFFEF08A,
        rowLabelBgHex = 0xFF1E40AF,
        rowLabelTextHex = 0xFFFFFFFF,
        dataBgHex = 0xFF0B2545,
        alternateRowBgHex = 0xFF172554,
        dataTextHex = 0xFFFFFFFF,
        borderHex = 0xFF60A5FA,
        titleTextHex = 0xFF0F3A7D
    )
    val Compact = TableLookStyle(
        id = "compact",
        name = "Compact",
        headerBgHex = 0xFFE2E8F0,
        headerTextHex = 0xFF0F172A,
        rowLabelBgHex = 0xFFF1F5F9,
        rowLabelTextHex = 0xFF1E293B,
        dataBgHex = 0xFFFFFFFF,
        alternateRowBgHex = 0xFFF8FAFC,
        dataTextHex = 0xFF0F172A,
        borderHex = 0xFFE2E8F0,
        titleTextHex = 0xFF0F4C81,
        cellPaddingH = 6,
        cellPaddingV = 4
    )
    val Boxed = TableLookStyle(
        id = "boxed",
        name = "Boxed",
        headerBgHex = 0xFFDBEAFE,
        headerTextHex = 0xFF1E3A8A,
        rowLabelBgHex = 0xFFEFF6FF,
        rowLabelTextHex = 0xFF1E3A8A,
        dataBgHex = 0xFFFFFFFF,
        alternateRowBgHex = null,
        dataTextHex = 0xFF0F172A,
        borderHex = 0xFF3B82F6,
        titleTextHex = 0xFF1E3A8A,
        borderWidthDp = 1.3f
    )
    val AvantGarde = TableLookStyle(
        id = "avant_garde",
        name = "AvantGarde",
        headerBgHex = 0xFF065F46,
        headerTextHex = 0xFFFFFFFF,
        rowLabelBgHex = 0xFFECFDF5,
        rowLabelTextHex = 0xFF064E3B,
        dataBgHex = 0xFFFFFFFF,
        alternateRowBgHex = 0xFFF0FDF4,
        dataTextHex = 0xFF0F172A,
        borderHex = 0xFF10B981,
        titleTextHex = 0xFF065F46
    )
    val Contrast = TableLookStyle(
        id = "contrast",
        name = "Contrast",
        headerBgHex = 0xFF111827,
        headerTextHex = 0xFFFFFFFF,
        rowLabelBgHex = 0xFF374151,
        rowLabelTextHex = 0xFFFFFFFF,
        dataBgHex = 0xFFF9FAFB,
        alternateRowBgHex = 0xFFE5E7EB,
        dataTextHex = 0xFF111827,
        borderHex = 0xFF4B5563,
        titleTextHex = 0xFF111827
    )

    val all = listOf(SystemDefault, Academic, BlueYellowContrast, Compact, Boxed, AvantGarde, Contrast)

    fun byId(id: String): TableLookStyle = all.firstOrNull { it.id == id } ?: SystemDefault
}

data class AppOptions(
    val defaultTableLookId: String = PredefinedTableLooks.SystemDefault.id,
    val viewerAlignTitleCenter: Boolean = true,
    val viewerShowWarnings: Boolean = true,
    val viewerShowLog: Boolean = true,
    val outputVarDisplay: OutputLabelDisplayMode = OutputLabelDisplayMode.LABELS,
    val outputValDisplay: OutputValueDisplayMode = OutputValueDisplayMode.LABELS,
    val showValueLabelsInEditor: Boolean = false,
    val showGridLines: Boolean = true,
    val darkThemeOverride: Boolean? = null,
    val language: AppLanguage = AppLanguage.EN,
    val legalAccepted: Boolean = false,
    val defaultAlpha: Double = 0.05,
    val defaultMissingPairwise: Boolean = true,
    val highlightSigAtAlpha: Boolean = true
)

data class PivotRecord(
    val dimensions: Map<String, String>,
    val metrics: Map<String, String>,
    val numericMetrics: Map<String, Double> = emptyMap(),
    val isTotalRow: Boolean = false
)

enum class ChartType(val label: String, val category: String) {
    SIMPLE_BAR("Simple Bar", "Bar"),
    CLUSTERED_BAR("Clustered Bar", "Bar"),
    STACKED_BAR("Stacked Bar", "Bar"),
    ERROR_BAR("Error Bar", "Bar"),
    LINE("Simple Line", "Line"),
    AREA("Simple Area", "Area"),
    PIE("Pie / Polar", "Pie/Polar"),
    SCATTER("Simple Scatter", "Scatter/Dot"),
    HISTOGRAM("Histogram", "Histogram"),
    BOXPLOT("Simple Boxplot", "Boxplot"),
    PP_PLOT("Normal P-P Plot", "Probability"),
    QQ_PLOT("Normal Q-Q Plot", "Probability"),
    SCREE_PLOT("Scree Plot", "Dimension Reduction"),
    KAPLAN_MEIER("Kaplan-Meier Survival Curve", "Survival"),
    PATH_DIAGRAM("Mediation Path Diagram", "Regression"),
    DENDROGRAM("Dendrogram", "Cluster")
}

enum class ChartStatistic(val label: String) {
    COUNT("Count"),
    PERCENT("Percentage (%)"),
    MEAN("Mean"),
    MEDIAN("Median"),
    SUM("Sum"),
    MIN("Minimum"),
    MAX("Maximum")
}

enum class ErrorBarType(val label: String) {
    NONE("None"),
    CI_95("Confidence intervals (95%)"),
    SE("Standard error (x2)"),
    SD("Standard deviation (x2)")
}

data class ChartBarSeries(
    val seriesName: String,
    val values: List<Double>,
    val errorValues: List<Double> = emptyList()
)

data class ScatterPoint(
    val x: Double,
    val y: Double,
    val group: String = ""
)

data class BoxplotStats(
    val category: String,
    val min: Double,
    val q1: Double,
    val median: Double,
    val q3: Double,
    val max: Double,
    val mean: Double
)

data class MediationDiagramData(
    val xLabel: String,
    val mLabel: String,
    val yLabel: String,
    val pathA: String,
    val pathB: String,
    val pathC: String,
    val pathCPrime: String,
    val indirectEffect: String,
    val sobelZ: String,
    val sobelP: String
)

data class DendrogramMerge(
    val leftIndex: Int,
    val rightIndex: Int,
    val mergedIndex: Int,
    val distance: Double
)

data class ChartSpec(
    val chartType: ChartType,
    val title: String = "",
    val subtitle: String = "",
    val footnote: String = "",
    val xAxisLabel: String = "",
    val yAxisLabel: String = "",
    val clusterLegendTitle: String = "",
    val categories: List<String> = emptyList(),
    val series: List<ChartBarSeries> = emptyList(),
    val scatterPoints: List<ScatterPoint> = emptyList(),
    val boxplotStats: List<BoxplotStats> = emptyList(),
    val showNormalCurve: Boolean = false,
    val normalMean: Double? = null,
    val normalStdDev: Double? = null,
    val sampleCount: Int = 0,
    val errorBarType: ErrorBarType = ErrorBarType.NONE,
    val referenceLine: Boolean = false,
    val mediationData: MediationDiagramData? = null,
    val dendrogramMerges: List<DendrogramMerge> = emptyList()
)

sealed class OutputNode {
    abstract val id: String
    abstract val label: String
    abstract val isVisible: Boolean

    data class TitleNode(
        override val id: String = UUID.randomUUID().toString(),
        override val label: String = "Title",
        val text: String,
        override val isVisible: Boolean = true
    ) : OutputNode()

    data class LogNode(
        override val id: String = UUID.randomUUID().toString(),
        override val label: String = "Log",
        val syntax: String,
        override val isVisible: Boolean = true
    ) : OutputNode()

    data class TextNode(
        override val id: String = UUID.randomUUID().toString(),
        override val label: String = "Notes",
        val title: String,
        val body: String,
        override val isVisible: Boolean = true
    ) : OutputNode()

    data class PivotTableNode(
        override val id: String = UUID.randomUUID().toString(),
        override val label: String,
        val title: String,
        val subtitle: String = "",
        val footnote: String = "",
        val allDimensions: List<String>,
        val rowDimensions: List<String>,
        val colDimensions: List<String>,
        val layerDimensions: List<String> = emptyList(),
        val selectedLayerValues: Map<String, String> = emptyMap(),
        val metricColumns: List<String>,
        val records: List<PivotRecord>,
        val tableLookStyle: TableLookStyle = PredefinedTableLooks.SystemDefault,
        val hiddenRowKeys: Set<String> = emptySet(),
        val hiddenMetricCols: Set<String> = emptySet(),
        val metricDecimals: Map<String, Int> = emptyMap(),
        val titleColorHex: Long? = null,
        val titleFontSp: Int? = null,
        override val isVisible: Boolean = true
    ) : OutputNode()

    data class ChartNode(
        override val id: String = UUID.randomUUID().toString(),
        override val label: String,
        val chartSpec: ChartSpec,
        override val isVisible: Boolean = true
    ) : OutputNode()
}

data class OutputSection(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val timestamp: String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date()),
    val startedAtMs: Long = System.currentTimeMillis(),
    val completedAtMs: Long = startedAtMs,
    val isExpanded: Boolean = true,
    val isVisible: Boolean = true,
    val nodes: List<OutputNode>
) {
    companion object {
        private val FULL_TS_FMT = object : ThreadLocal<SimpleDateFormat>() {
            override fun initialValue(): SimpleDateFormat =
                SimpleDateFormat("yyyy.MM.dd_HH:mm:ss", Locale.US)
        }

        fun formatFullTimestamp(epochMs: Long): String =
            FULL_TS_FMT.get()!!.format(Date(epochMs))

        fun formatExecutionTimestamp(startedAtMs: Long, completedAtMs: Long, isPersian: Boolean): String {
            val endMs = maxOf(startedAtMs, completedAtMs)
            val endStr = formatFullTimestamp(endMs)
            return if (endMs - startedAtMs > 60_000L) {
                if (isPersian) "زمان پایان اجرا: $endStr" else "End Time: $endStr"
            } else {
                val startStr = formatFullTimestamp(startedAtMs)
                if (isPersian) "شروع: $startStr  |  پایان: $endStr" else "Start: $startStr  |  End: $endStr"
            }
        }
    }
}

enum class DialogProcedure(val title: String, val menuPath: String) {
    FREQUENCIES("Frequencies", "Analyze > Descriptive Statistics > Frequencies..."),
    DESCRIPTIVES("Descriptives", "Analyze > Descriptive Statistics > Descriptives..."),
    EXPLORE("Explore", "Analyze > Descriptive Statistics > Explore..."),
    CROSSTABS("Crosstabs", "Analyze > Descriptive Statistics > Crosstabs..."),
    PROBABILITY_PLOTS("P-P / Q-Q Plots", "Analyze > Descriptive Statistics > P-P / Q-Q Plots..."),
    CASE_SUMMARIES("Summarize Cases", "Analyze > Reports > Case Summaries..."),
    ONE_SAMPLE_T("One-Sample T Test", "Analyze > Compare Means > One-Sample T Test..."),
    INDEPENDENT_T("Independent-Samples T Test", "Analyze > Compare Means > Independent-Samples T Test..."),
    PAIRED_T("Paired-Samples T Test", "Analyze > Compare Means > Paired-Samples T Test..."),
    ONE_WAY_ANOVA("One-Way ANOVA", "Analyze > Compare Means > One-Way ANOVA..."),
    COMPARE_MEANS_SUBGROUPS("Means (Subgroups)", "Analyze > Compare Means > Means..."),
    GLM_UNIVARIATE("GLM Univariate (Two-Way / ANCOVA)", "Analyze > General Linear Model > Univariate..."),
    GLM_MULTIVARIATE("GLM Multivariate (MANOVA)", "Analyze > General Linear Model > Multivariate..."),
    GLM_REPEATED("Repeated Measures ANOVA", "Analyze > General Linear Model > Repeated Measures..."),
    CORRELATE_BIVARIATE("Bivariate Correlations", "Analyze > Correlate > Bivariate..."),
    CORRELATE_PARTIAL("Partial Correlations", "Analyze > Correlate > Partial..."),
    REGRESSION_LINEAR("Linear / Hierarchical Regression", "Analyze > Regression > Linear..."),
    REGRESSION_LOGISTIC("Binary Logistic Regression", "Analyze > Regression > Binary Logistic..."),
    MEDIATION_SOBEL("Mediation & Path Analysis (Sobel)", "Analyze > Regression > Mediation & Path..."),
    REGRESSION_NONLINEAR("Nonlinear Regression", "Analyze > Regression > Nonlinear..."),
    LOGLINEAR_MODEL("Model Selection (HILOGLINEAR)", "Analyze > Loglinear > Model Selection..."),
    LOGLINEAR_GENERAL("General Loglinear", "Analyze > Loglinear > General..."),
    LOGLINEAR_LOGIT("Logit Loglinear", "Analyze > Loglinear > Logit..."),
    CLASSIFY_DISCRIMINANT("Discriminant Analysis", "Analyze > Classify > Discriminant..."),
    CLUSTER_KMEANS("K-Means Cluster Analysis", "Analyze > Classify > K-Means Cluster..."),
    CLUSTER_TWOSTEP("TwoStep Cluster Analysis", "Analyze > Classify > TwoStep Cluster..."),
    FACTOR_ANALYSIS("Factor Analysis", "Analyze > Dimension Reduction > Factor..."),
    RELIABILITY_ANALYSIS("Reliability Analysis", "Analyze > Scale > Reliability Analysis..."),
    MDS_ALSCAL("Multidimensional Scaling (ALSCAL)", "Analyze > Scale > Multidimensional Scaling (ALSCAL)..."),
    NONPARAM_CHI_SQUARE("Chi-Square Test", "Analyze > Nonparametric Tests > Chi-Square..."),
    NONPARAM_BINOMIAL("Binomial Test", "Analyze > Nonparametric Tests > Binomial..."),
    NONPARAM_RUNS("Runs Test", "Analyze > Nonparametric Tests > Runs..."),
    NONPARAM_KS("1-Sample K-S Test", "Analyze > Nonparametric Tests > 1-Sample K-S..."),
    NONPARAM_2INDEP("2 Independent Samples", "Analyze > Nonparametric Tests > 2 Independent Samples..."),
    NONPARAM_KINDEP("K Independent Samples", "Analyze > Nonparametric Tests > K Independent Samples..."),
    NONPARAM_2REL("2 Related Samples", "Analyze > Nonparametric Tests > 2 Related Samples..."),
    NONPARAM_KREL("K Related Samples", "Analyze > Nonparametric Tests > K Related Samples..."),
    MULTIPLE_RESPONSE("Multiple Response Frequencies", "Analyze > Multiple Response > Frequencies..."),
    MULTIPLE_RESPONSE_CROSSTABS("Multiple Response Crosstabs", "Analyze > Multiple Response > Crosstabs..."),
    KAPLAN_MEIER("Kaplan-Meier Survival", "Analyze > Survival > Kaplan-Meier..."),
    LIFE_TABLES("Life Tables", "Analyze > Survival > Life Tables..."),
    COX_REGRESSION("Cox Regression", "Analyze > Survival > Cox Regression..."),
    RATIO_STATS("Ratio Statistics", "Analyze > Descriptive Statistics > Ratio..."),
    CORRELATE_DISTANCES("Distances", "Analyze > Correlate > Distances..."),
    CURVE_ESTIMATION("Curve Estimation", "Analyze > Regression > Curve Estimation..."),
    HIERARCHICAL_CLUSTER("Hierarchical Cluster", "Analyze > Classify > Hierarchical Cluster..."),
    AUTOCORRELATIONS("Autocorrelations (ACF/PACF)", "Analyze > Forecasting > Autocorrelations..."),
    ROC_CURVE("ROC Curve", "Analyze > ROC Curve..."),
    CHART_BUILDER("Chart Builder", "Graphs > Chart Builder..."),
    SORT_CASES("Sort Cases", "Data > Sort Cases..."),
    SORT_VARIABLES("Sort Variables", "Data > Sort Variables..."),
    TRANSPOSE("Transpose", "Data > Transpose..."),
    AGGREGATE("Aggregate Data", "Data > Aggregate..."),
    RESTRUCTURE("Restructure Data", "Data > Restructure..."),
    VALIDATE_DATA("Validate Data", "Data > Validate Data..."),
    DUPLICATE_CASES("Identify Duplicate Cases", "Data > Identify Duplicate Cases..."),
    UNUSUAL_CASES("Identify Unusual Cases", "Data > Identify Unusual Cases..."),
    MERGE_FILES("Merge Files", "Data > Merge Files..."),
    SPLIT_FILE("Split File", "Data > Split File..."),
    SELECT_CASES("Select Cases", "Data > Select Cases..."),
    WEIGHT_CASES("Weight Cases", "Data > Weight Cases..."),
    COMPUTE_VARIABLE("Compute Variable", "Transform > Compute Variable..."),
    COUNT_VALUES("Count Values within Cases", "Transform > Count Values within Cases..."),
    RECODE_SAME("Recode into Same Variables", "Transform > Recode into Same Variables..."),
    RECODE_DIFF("Recode into Different Variables", "Transform > Recode into Different Variables..."),
    AUTO_RECODE("Automatic Recode", "Transform > Automatic Recode..."),
    RANK_CASES("Rank Cases", "Transform > Rank Cases..."),
    REPLACE_MISSING("Replace Missing Values", "Transform > Replace Missing Values..."),
    VISUAL_BINNING("Visual Binning", "Transform > Visual Binning..."),
    DATE_TIME_WIZARD("Date and Time Wizard", "Transform > Date and Time Wizard..."),
    CREATE_DUMMY_VARIABLES("Create Dummy Variables", "Transform > Create Dummy Variables..."),
    RNG_SETTINGS("Random Number Generators", "Transform > Random Number Generators..."),
    SAMPLE_SIZE_CALC("Power & Sample Size Analysis", "Utilities > Power & Sample Size...")
}

data class SortCriterion(
    val variableName: String,
    val ascending: Boolean = true
)

enum class DatasetSaveFormat(
    val labelEn: String,
    val labelFa: String,
    val extension: String,
    val mimeType: String
) {
    SPSS_SAV(
        labelEn = "SAV Statistical Data (*.sav — Standard)",
        labelFa = "فایل داده آماری (*.sav — پیش‌فرض)",
        extension = "sav",
        mimeType = "application/x-spss-sav"
    ),
    STATLAB_JSON(
        labelEn = "StatLab Dataset (*.json — Full Metadata & Labels)",
        labelFa = "فایل داده استت‌لب (*.json — با حفظ تمام متغیرها و برچسب‌ها)",
        extension = "json",
        mimeType = "application/json"
    ),
    CSV_UTF8(
        labelEn = "CSV UTF-8 (*.csv — Excel Persian Ready)",
        labelFa = "فایل اکسل متنی CSV UTF-8 (*.csv — سازگار با فارسی اکسل)",
        extension = "csv",
        mimeType = "text/csv"
    ),
    EXCEL_XLSX(
        labelEn = "Excel Workbook (*.xlsx)",
        labelFa = "فایل اکسل (*.xlsx)",
        extension = "xlsx",
        mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    )
}

enum class RecentFileSource {
    WORKSPACE,
    DEVICE_URI,
    SAMPLE
}

data class RecentFileEntry(
    val id: String,
    val displayName: String,
    val sourceType: RecentFileSource,
    val uriString: String? = null,
    val workspaceDatasetId: String? = null,
    val formatExtension: String = "json",
    val caseCount: Int = 0,
    val varCount: Int = 0,
    val lastOpenedMillis: Long = System.currentTimeMillis()
)

