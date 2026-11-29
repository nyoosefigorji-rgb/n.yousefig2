package com.example.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.OpenableColumns
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import com.example.engine.EngineCancellation
import com.example.model.AppLanguage
import com.example.model.AppOptions
import com.example.model.CellAlignment
import com.example.model.CompactRowMap
import com.example.model.Dataset
import com.example.model.DatasetSaveFormat
import com.example.model.MeasurementLevel
import com.example.model.MissingSpec
import com.example.model.OutputLabelDisplayMode
import com.example.model.OutputValueDisplayMode
import com.example.model.RecentFileEntry
import com.example.model.RecentFileSource
import com.example.model.VariableDef
import com.example.model.VariableType
import com.example.model.normalizeDigits
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class TextImportConfig(
    val rawText: String,
    val fileName: String = "imported_data.txt",
    val hasHeaderRow: Boolean = true,
    val firstDataRow: Int = 2,
    val delimiters: Set<Char> = setOf('\t'),
    val customDelimiter: Char? = null,
    val textQualifier: Char? = null,
    val trimLeadingSpaces: Boolean = true,
    val trimTrailingSpaces: Boolean = false,
    val numericThresholdPercent: Int = 95,
    val columnOverrides: Map<Int, Pair<String, VariableType>> = emptyMap()
)

data class DbTableSchema(
    val tableName: String,
    val columns: List<Pair<String, String>>
)

data class SavedDatasetSummary(
    val id: String,
    val name: String,
    val fileName: String,
    val caseCount: Int,
    val varCount: Int,
    val lastModifiedMillis: Long
)

class DatasetRepository(private val context: Context) {

    companion object {
        private const val IO_BUFFER_SIZE = 64 * 1024
        private const val MAX_CELL_POOL = 16_384
        private val VAR_NAME_SANITIZE_REGEX = Regex("[^\\p{L}\\p{N}_@#.]")
        private val SAFE_FILE_ID_REGEX = Regex("[^A-Za-z0-9_-]")
        private val sampleDbLock = Any()
    }

    private fun internCell(pool: HashMap<String, String>, value: String): String {
        if (value.isEmpty() || value.length > 96) return value
        val existing = pool[value]
        if (existing != null) return existing
        if (pool.size < MAX_CELL_POOL) {
            pool[value] = value
        }
        return value
    }

    private val datasetsDir: File by lazy {
        File(context.filesDir, "datasets").apply { mkdirs() }
    }
    private val datasetsIndexFile: File by lazy {
        File(context.filesDir, "datasets_index.json")
    }
    private val optionsFile: File by lazy {
        File(context.filesDir, "app_options.json")
    }
    private val recentFilesFile: File by lazy {
        File(context.filesDir, "recent_files.json")
    }
    private val sampleDbFile: File by lazy {
        File(context.filesDir, "demo_sample.db")
    }

    fun ensureSampleSqliteDb(): File = synchronized(sampleDbLock) {
        if (sampleDbFile.exists() && sampleDbFile.length() > 0) return sampleDbFile
        val demo = SampleDatasets.createDemoSav()
        SQLiteDatabase.openOrCreateDatabase(sampleDbFile, null).use { db ->
            db.execSQL("DROP TABLE IF EXISTS demo")
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS demo (
                    ID INTEGER PRIMARY KEY,
                    AGE INTEGER,
                    MARITAL INTEGER,
                    ADDRESS INTEGER,
                    INCOME REAL,
                    INCCAT INTEGER,
                    ED INTEGER,
                    EMPLOY INTEGER,
                    GENDER TEXT,
                    WIRELESS INTEGER,
                    OWNPDA INTEGER
                )
                """.trimIndent()
            )
            db.beginTransaction()
            try {
                demo.cases.take(120).forEachIndexed { i, row ->
                    db.execSQL(
                        "INSERT INTO demo VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                        arrayOf<Any>(
                            i + 1,
                            row["age"]?.toIntOrNull() ?: 30,
                            row["marital"]?.toIntOrNull() ?: 0,
                            row["address"]?.toIntOrNull() ?: 5,
                            row["income"]?.toDoubleOrNull() ?: 40.0,
                            row["inccat"]?.toIntOrNull() ?: 2,
                            row["ed"]?.toIntOrNull() ?: 2,
                            row["employ"]?.toIntOrNull() ?: 3,
                            row["gender"] ?: "f",
                            row["wireless"]?.toIntOrNull() ?: 0,
                            row["ownpda"]?.toIntOrNull() ?: 0
                        )
                    )
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
        return sampleDbFile
    }

    fun inspectSqliteDatabase(dbFile: File): List<DbTableSchema> {
        val result = mutableListOf<DbTableSchema>()
        val db = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        db.use { database ->
            val cursor = database.rawQuery(
                "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name NOT LIKE 'android_%'",
                null
            )
            val tableNames = mutableListOf<String>()
            cursor.use { c ->
                while (c.moveToNext()) tableNames.add(c.getString(0))
            }
            for (tName in tableNames) {
                val cols = mutableListOf<Pair<String, String>>()
                val colCursor = database.rawQuery("PRAGMA table_info(\"$tName\")", null)
                colCursor.use { cc ->
                    val nameIdx = cc.getColumnIndex("name")
                    val typeIdx = cc.getColumnIndex("type")
                    while (cc.moveToNext()) {
                        cols.add(cc.getString(nameIdx) to (cc.getString(typeIdx) ?: "TEXT"))
                    }
                }
                result.add(DbTableSchema(tName, cols))
            }
        }
        return result
    }

    fun importFromSqlite(
        dbFile: File,
        tableName: String,
        selectedColumns: List<String>,
        renamedColumns: Map<String, String>,
        recodeStringToNumeric: Set<String>,
        whereClause: String = "",
        limitRows: Int? = null
    ): Dataset {
        val db = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        val rows = mutableListOf<Map<String, String>>()
        val colTypes = mutableMapOf<String, MutableList<String>>()
        selectedColumns.forEach { colTypes[it] = mutableListOf() }

        db.use { database ->
            val colSql = selectedColumns.joinToString(", ") { "\"$it\"" }
            val whereSql = if (whereClause.isNotBlank()) " WHERE $whereClause" else ""
            val limitSql = if (limitRows != null && limitRows > 0) " LIMIT $limitRows" else ""
            val sql = "SELECT $colSql FROM \"$tableName\"$whereSql$limitSql"
            val c = database.rawQuery(sql, null)
            c.use { cursor ->
                while (cursor.moveToNext()) {
                    val map = mutableMapOf<String, String>()
                    selectedColumns.forEachIndexed { idx, col ->
                        val rawVal = if (cursor.isNull(idx)) "" else cursor.getString(idx) ?: ""
                        map[col] = rawVal
                        colTypes[col]?.add(rawVal)
                    }
                    rows.add(map)
                }
            }
        }

        val recodeMaps = mutableMapOf<String, Map<String, String>>()
        val variables = selectedColumns.map { origCol ->
            val targetName = sanitizeVarName(renamedColumns[origCol] ?: origCol)
            val samples = colTypes[origCol].orEmpty().filter { it.isNotBlank() }
            val numericCount = samples.count { it.toDoubleOrNull() != null }
            val isNumericRaw = samples.isNotEmpty() && numericCount * 100 >= samples.size * 90
            val shouldRecode = origCol in recodeStringToNumeric && !isNumericRaw

            if (shouldRecode) {
                val distinctVals = samples.distinct().sorted()
                val codeMap = distinctVals.mapIndexed { idx, s -> s to (idx + 1).toString() }.toMap()
                recodeMaps[origCol] = codeMap
                val valLabels = codeMap.entries.associate { (str, num) -> num to str }
                VariableDef(
                    name = targetName,
                    type = VariableType.NUMERIC,
                    width = 6,
                    decimals = 0,
                    label = origCol,
                    valueLabels = valLabels,
                    measure = MeasurementLevel.NOMINAL
                )
            } else if (isNumericRaw) {
                val hasDecimals = samples.any { it.contains('.') }
                VariableDef(
                    name = targetName,
                    type = VariableType.NUMERIC,
                    width = 8,
                    decimals = if (hasDecimals) 2 else 0,
                    label = origCol,
                    measure = MeasurementLevel.SCALE
                )
            } else {
                VariableDef(
                    name = targetName,
                    type = VariableType.STRING,
                    width = (samples.maxOfOrNull { it.length } ?: 12).coerceIn(8, 64),
                    decimals = 0,
                    label = origCol,
                    measure = MeasurementLevel.NOMINAL
                )
            }
        }

        val cellPool = HashMap<String, String>(512)
        val colIndex = CompactRowMap.buildIndex(variables.map { it.name })
        val finalCases = ArrayList<Map<String, String>>(rows.size)
        for (row in rows) {
            val vals = Array(variables.size) { idx ->
                val origCol = selectedColumns[idx]
                val raw = row[origCol] ?: ""
                internCell(cellPool, recodeMaps[origCol]?.get(raw) ?: raw)
            }
            finalCases.add(CompactRowMap(colIndex, vals))
        }

        return Dataset(
            name = "$tableName (DB)",
            fileName = "${tableName}.sav",
            description = "Imported from SQLite table '$tableName'",
            variables = variables,
            cases = finalCases
        )
    }

    fun parseDelimitedPreview(config: TextImportConfig, maxLines: Int = 60): Dataset {
        val sb = StringBuilder()
        var count = 0
        BufferedReader(StringReader(config.rawText)).use { reader ->
            while (count < maxLines) {
                val line = reader.readLine() ?: break
                if (line.isNotEmpty()) {
                    if (sb.isNotEmpty()) sb.append('\n')
                    sb.append(line)
                    count++
                }
            }
        }
        return parseDelimitedText(config.copy(rawText = sb.toString()))
    }

    fun parseDelimitedText(config: TextImportConfig): Dataset {
        return parseDelimitedFromStream(
            openStream = { config.rawText.byteInputStream(Charsets.UTF_8) },
            encoding = TextEncodingOption.UTF_8,
            config = config
        )
    }

    fun parseDelimitedFromUri(
        uri: Uri,
        encoding: TextEncodingOption,
        config: TextImportConfig,
        onProgress: ((String) -> Unit)? = null
    ): Dataset {
        return parseDelimitedFromStream(
            openStream = { openStreamForUri(uri) },
            encoding = encoding,
            config = config,
            onProgress = onProgress
        )
    }

    fun parseDelimitedFromStream(
        openStream: () -> InputStream?,
        encoding: TextEncodingOption,
        config: TextImportConfig,
        onProgress: ((String) -> Unit)? = null
    ): Dataset {
        val headerSample = openStream()?.use { raw ->
            val buf = ByteArray(8192)
            val n = raw.read(buf)
            if (n <= 0) ByteArray(0) else if (n == buf.size) buf else buf.copyOf(n)
        } ?: ByteArray(0)
        val charset = detectCharsetForStream(headerSample, encoding)

        val allDelims = buildSet {
            addAll(config.delimiters)
            config.customDelimiter?.let { add(it) }
        }.ifEmpty { setOf(',') }

        fun splitLine(line: String): List<String> {
            val out = ArrayList<String>(16)
            val current = StringBuilder()
            var inQuotes = false
            val q = config.textQualifier
            for (ch in line) {
                if (q != null && ch == q) {
                    inQuotes = !inQuotes
                } else if (!inQuotes && ch in allDelims) {
                    out.add(applyTrim(current.toString(), config.trimLeadingSpaces, config.trimTrailingSpaces))
                    current.clear()
                } else {
                    current.append(ch)
                }
            }
            out.add(applyTrim(current.toString(), config.trimLeadingSpaces, config.trimTrailingSpaces))
            return out
        }

        val dataStartLineNum = config.firstDataRow.coerceAtLeast(1)
        var headerTokens: List<String> = emptyList()
        var maxCols = 0
        var nonEmptyLineNum = 0
        var totalDataRows = 0
        val nonEmptyCounts = ArrayList<Int>()
        val numericCounts = ArrayList<Int>()
        val hasDollarFlags = ArrayList<Boolean>()
        val hasDecimalFlags = ArrayList<Boolean>()
        val maxLens = ArrayList<Int>()

        // Pass 1: Stream line-by-line to infer column schema & count rows without buffering file text in RAM
        openStream()?.use { raw ->
            BufferedReader(InputStreamReader(BufferedInputStream(raw, IO_BUFFER_SIZE), charset), IO_BUFFER_SIZE).use { reader ->
                var firstLine = true
                while (true) {
                    EngineCancellation.checkInterrupt(nonEmptyLineNum)
                    var line = reader.readLine() ?: break
                    if (firstLine) {
                        firstLine = false
                        line = line.removePrefix("\uFEFF")
                    }
                    if (line.isEmpty()) continue
                    nonEmptyLineNum++
                    if (nonEmptyLineNum == 1 && config.hasHeaderRow) {
                        val hdr = splitLine(line)
                        headerTokens = hdr
                        if (hdr.size > maxCols) maxCols = hdr.size
                    }
                    if (nonEmptyLineNum >= dataStartLineNum) {
                        totalDataRows++
                        val tokens = splitLine(line)
                        if (tokens.size > maxCols) maxCols = tokens.size
                        for (c in tokens.indices) {
                            while (nonEmptyCounts.size <= c) {
                                nonEmptyCounts.add(0)
                                numericCounts.add(0)
                                hasDollarFlags.add(false)
                                hasDecimalFlags.add(false)
                                maxLens.add(8)
                            }
                            val cell = tokens[c]
                            if (cell.isEmpty()) continue
                            nonEmptyCounts[c] = nonEmptyCounts[c] + 1
                            if (cell.length > maxLens[c]) maxLens[c] = cell.length
                            if (cell.startsWith("$")) hasDollarFlags[c] = true
                            val cleaned = normalizeDigits(cell).replace("$", "").replace(",", "")
                            if (cleaned.toDoubleOrNull() != null) {
                                numericCounts[c] = numericCounts[c] + 1
                                if (cleaned.contains('.')) hasDecimalFlags[c] = true
                            }
                        }
                    }
                }
            }
        }

        if (nonEmptyLineNum == 0 || maxCols == 0) return SampleDatasets.createEmptyDataset("Imported")

        val usedNames = HashSet<String>(maxCols * 2)
        val variables = ArrayList<VariableDef>(maxCols)
        for (colIdx in 0 until maxCols) {
            val rawHeader = headerTokens.getOrNull(colIdx)?.trim().orEmpty()
            val override = config.columnOverrides[colIdx]
            var baseName = sanitizeVarName(override?.first ?: rawHeader.ifBlank { "V${colIdx + 1}" })
            while (!usedNames.add(baseName)) {
                baseName += "_1"
            }

            val ne = nonEmptyCounts.getOrElse(colIdx) { 0 }
            val nc = numericCounts.getOrElse(colIdx) { 0 }
            val pctNumeric = if (ne == 0) 0.0 else (nc * 100.0 / ne)
            val hasDollar = hasDollarFlags.getOrElse(colIdx) { false }
            val hasDecimal = hasDecimalFlags.getOrElse(colIdx) { false }
            val maxLen = maxLens.getOrElse(colIdx) { 8 }
            val inferredType = override?.second ?: if (ne > 0 && pctNumeric >= config.numericThresholdPercent) {
                if (hasDollar) VariableType.DOLLAR else VariableType.NUMERIC
            } else {
                VariableType.STRING
            }

            variables.add(
                VariableDef(
                    name = baseName,
                    type = inferredType,
                    width = if (inferredType == VariableType.STRING) maxLen.coerceIn(8, 64) else 8,
                    decimals = if (inferredType == VariableType.STRING) 0 else if (hasDecimal) 2 else 0,
                    label = rawHeader.ifBlank { baseName },
                    measure = if (inferredType == VariableType.STRING) MeasurementLevel.NOMINAL else MeasurementLevel.SCALE
                )
            )
        }

        // Pass 2: Stream line-by-line directly into CompactRowMap
        val cellPool = HashMap<String, String>(1024)
        val colIndex = CompactRowMap.buildIndex(variables.map { it.name })
        val cases = ArrayList<Map<String, String>>(totalDataRows.coerceAtLeast(16))
        var lineCounter = 0

        openStream()?.use { raw ->
            BufferedReader(InputStreamReader(BufferedInputStream(raw, IO_BUFFER_SIZE), charset), IO_BUFFER_SIZE).use { reader ->
                var firstLine = true
                while (true) {
                    EngineCancellation.checkInterrupt(lineCounter)
                    var line = reader.readLine() ?: break
                    if (firstLine) {
                        firstLine = false
                        line = line.removePrefix("\uFEFF")
                    }
                    if (line.isEmpty()) continue
                    lineCounter++
                    if (lineCounter >= dataStartLineNum) {
                        val row = splitLine(line)
                        val vals = Array(maxCols) { idx ->
                            val v = variables[idx]
                            val rawCell = row.getOrNull(idx).orEmpty()
                            val cellVal = if (v.type == VariableType.STRING) {
                                rawCell
                            } else {
                                val cleaned = normalizeDigits(rawCell).replace("$", "").replace(",", "").trim()
                                if (cleaned.toDoubleOrNull() != null) cleaned else ""
                            }
                            internCell(cellPool, cellVal)
                        }
                        cases.add(CompactRowMap(colIndex, vals))
                        if (cases.size % 2500 == 0) {
                            onProgress?.invoke("Streaming CSV/Text (${cases.size} rows)...")
                        }
                    }
                }
            }
        }

        return Dataset(
            name = config.fileName,
            fileName = config.fileName,
            description = "Imported delimited dataset (${cases.size} cases, ${variables.size} variables)",
            variables = variables,
            cases = cases
        )
    }

    private fun detectCharsetForStream(sample: ByteArray, option: TextEncodingOption): Charset {
        val chosen = option.charsetName
        if (chosen != null) return Charset.forName(chosen)
        if (sample.size >= 3 && sample[0] == 0xEF.toByte() && sample[1] == 0xBB.toByte() && sample[2] == 0xBF.toByte()) {
            return Charsets.UTF_8
        }
        if (sample.size >= 2 && sample[0] == 0xFF.toByte() && sample[1] == 0xFE.toByte()) {
            return Charsets.UTF_16LE
        }
        if (sample.size >= 2 && sample[0] == 0xFE.toByte() && sample[1] == 0xFF.toByte()) {
            return Charsets.UTF_16BE
        }
        val validUtf8 = runCatching {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(sample))
            true
        }.getOrDefault(false)
        if (validUtf8) return Charsets.UTF_8
        return runCatching { Charset.forName("windows-1256") }.getOrDefault(Charsets.UTF_8)
    }

    fun datasetFromExcelSheet(
        workbookFileName: String,
        sheet: ExcelSheet,
        hasHeaderRow: Boolean = true,
        normalizePersianDigits: Boolean = true
    ): Dataset {
        if (sheet.rows.isEmpty()) return SampleDatasets.createEmptyDataset(sheet.name)
        val headerRow = if (hasHeaderRow) sheet.rows.first() else emptyList()
        val dataStartIdx = if (hasHeaderRow) 1 else 0
        val dataCount = (sheet.rows.size - dataStartIdx).coerceAtLeast(0)
        var colCount = headerRow.size
        for (rIdx in dataStartIdx until sheet.rows.size) {
            val sz = sheet.rows[rIdx].size
            if (sz > colCount) colCount = sz
        }
        if (colCount == 0) return SampleDatasets.createEmptyDataset(sheet.name)

        val usedNames = HashSet<String>(colCount * 2)
        val variables = ArrayList<VariableDef>(colCount)
        for (colIdx in 0 until colCount) {
            val rawHeader = headerRow.getOrNull(colIdx)?.trim().orEmpty()
            var baseName = sanitizeVarName(rawHeader.ifBlank { "V${colIdx + 1}" })
            while (!usedNames.add(baseName)) {
                baseName += "_1"
            }

            var nonEmptyCount = 0
            var numericCount = 0
            var hasDollar = false
            var hasDecimal = false
            var maxLen = 8
            for (rIdx in dataStartIdx until sheet.rows.size) {
                val rawCell = sheet.rows[rIdx].getOrNull(colIdx)?.trim() ?: continue
                if (rawCell.isEmpty()) continue
                nonEmptyCount++
                if (rawCell.length > maxLen) maxLen = rawCell.length
                if (rawCell.startsWith("$")) hasDollar = true
                val cand = (if (normalizePersianDigits) normalizeDigits(rawCell) else rawCell)
                    .replace("$", "").replace(",", "")
                if (cand.toDoubleOrNull() != null) {
                    numericCount++
                    if (cand.contains('.')) hasDecimal = true
                }
            }
            val isNumeric = nonEmptyCount > 0 && numericCount * 100 >= nonEmptyCount * 85
            val inferredType = when {
                isNumeric && hasDollar -> VariableType.DOLLAR
                isNumeric -> VariableType.NUMERIC
                else -> VariableType.STRING
            }
            variables.add(
                VariableDef(
                    name = baseName,
                    type = inferredType,
                    width = if (inferredType == VariableType.STRING) maxLen.coerceIn(8, 64) else 8,
                    decimals = if (inferredType == VariableType.STRING) 0 else if (hasDecimal) 2 else 0,
                    label = rawHeader.ifBlank { baseName },
                    align = if (inferredType == VariableType.STRING) CellAlignment.LEFT else CellAlignment.RIGHT,
                    measure = if (inferredType == VariableType.STRING) MeasurementLevel.NOMINAL else MeasurementLevel.SCALE
                )
            )
        }

        val cellPool = HashMap<String, String>(1024)
        val colIndex = CompactRowMap.buildIndex(variables.map { it.name })
        val cases = ArrayList<Map<String, String>>(dataCount)
        for (rIdx in dataStartIdx until sheet.rows.size) {
            val row = sheet.rows[rIdx]
            val vals = Array(colCount) { idx ->
                val v = variables[idx]
                val raw = row.getOrNull(idx).orEmpty().trim()
                val cellVal = if (v.type == VariableType.STRING) {
                    raw
                } else {
                    val norm = (if (normalizePersianDigits) normalizeDigits(raw) else raw)
                        .replace("$", "").replace(",", "").trim()
                    if (norm.toDoubleOrNull() != null) norm else ""
                }
                internCell(cellPool, cellVal)
            }
            cases.add(CompactRowMap(colIndex, vals))
        }

        return Dataset(
            name = "${workbookFileName} [${sheet.name}]",
            fileName = "${workbookFileName} (${sheet.name})",
            description = "Excel sheet '${sheet.name}' from $workbookFileName (${cases.size} cases, ${variables.size} variables)",
            variables = variables,
            cases = cases
        )
    }

    private fun applyTrim(s: String, leading: Boolean, trailing: Boolean): String {
        var r = s
        if (leading) r = r.trimStart()
        if (trailing) r = r.trimEnd()
        return r
    }

    private fun sanitizeVarName(raw: String): String {
        val cleaned = raw.trim().replace(" ", "_").replace(VAR_NAME_SANITIZE_REGEX, "")
        val prefixed = if (cleaned.isEmpty() || (!cleaned.first().isLetter() && cleaned.first() != '_')) "v_$cleaned" else cleaned
        return prefixed.take(32)
    }

    fun openStreamForUri(uri: Uri): InputStream? = runCatching {
        context.contentResolver.openInputStream(uri)
    }.getOrNull()

    fun queryUriFileSizeBytes(uri: Uri): Long? = runCatching {
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
            val len = afd.length
            if (len >= 0L) return@runCatching len
        }
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (idx >= 0 && cursor.moveToFirst() && !cursor.isNull(idx)) {
                return@runCatching cursor.getLong(idx)
            }
        }
        null
    }.getOrNull()

    fun readHeaderBytesFromUri(uri: Uri, maxBytes: Int = 512): ByteArray? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val buf = ByteArray(maxBytes)
            val n = input.read(buf)
            if (n <= 0) ByteArray(0) else if (n == maxBytes) buf else buf.copyOf(n)
        }
    }.getOrNull()

    fun parseExcelFromUri(uri: Uri, fileName: String): ExcelWorkbook =
        ExcelReader.parseWorkbookPreviewFromStream({ openStreamForUri(uri) }, fileName, maxPreviewRows = 50)

    fun importExcelSheetFromUri(
        uri: Uri,
        workbookFileName: String,
        targetPath: String,
        sheetName: String,
        hasHeaderRow: Boolean,
        normalizePersianDigits: Boolean,
        onProgress: ((String) -> Unit)? = null
    ): Dataset {
        if (ExcelReader.isZipStream { openStreamForUri(uri) } && targetPath.isNotBlank()) {
            return ExcelReader.parseSingleXlsxSheetToDataset(
                openStream = { openStreamForUri(uri) },
                targetPath = targetPath,
                sheetName = sheetName,
                workbookFileName = workbookFileName,
                hasHeaderRow = hasHeaderRow,
                normalizePersianDigits = normalizePersianDigits,
                sanitizeVarName = { sanitizeVarName(it) },
                onProgress = onProgress
            )
        }
        val wb = ExcelReader.parseWorkbookFromStream({ openStreamForUri(uri) }, workbookFileName)
        val chosen = wb.sheets.firstOrNull { it.name == sheetName } ?: wb.sheets.firstOrNull()
        return if (chosen != null) {
            datasetFromExcelSheet(workbookFileName, chosen, hasHeaderRow, normalizePersianDigits)
        } else {
            SampleDatasets.createEmptyDataset(sheetName)
        }
    }

    fun readBytesFromUri(uri: Uri): ByteArray? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { raw ->
            BufferedInputStream(raw, IO_BUFFER_SIZE).readBytes()
        }
    }.getOrNull()

    fun peekTextFromUri(
        uri: Uri,
        encoding: TextEncodingOption = TextEncodingOption.AUTO,
        maxChars: Int = 24_000,
        maxSampleBytes: Int = 64 * 1024
    ): String? = runCatching {
        val sample = context.contentResolver.openInputStream(uri)?.use { raw ->
            val buf = ByteArray(maxSampleBytes)
            var total = 0
            while (total < maxSampleBytes) {
                val n = raw.read(buf, total, maxSampleBytes - total)
                if (n <= 0) break
                total += n
            }
            if (total == buf.size) buf else buf.copyOf(total)
        } ?: return@runCatching null
        val decoded = ExcelReader.decodeTextBytes(sample, encoding)
        if (decoded.length <= maxChars) decoded else decoded.substring(0, maxChars)
    }.getOrNull()

    fun readTextFromUri(uri: Uri): String? =
        readBytesFromUri(uri)?.let { ExcelReader.decodeTextBytes(it, TextEncodingOption.AUTO) }

    fun copyUriToTempDb(uri: Uri): File? = runCatching {
        val temp = File(context.cacheDir, "imported_${System.currentTimeMillis()}.db")
        context.contentResolver.openInputStream(uri)?.use { input ->
            BufferedOutputStream(temp.outputStream(), IO_BUFFER_SIZE).use { output ->
                input.copyTo(output, IO_BUFFER_SIZE)
            }
        }
        temp
    }.getOrNull()

    @Synchronized
    fun saveDataset(dataset: Dataset) {
        val safeName = dataset.id.replace(SAFE_FILE_ID_REGEX, "_") + ".json"
        val outFile = File(datasetsDir, safeName)
        BufferedOutputStream(outFile.outputStream(), IO_BUFFER_SIZE).use { bos ->
            writeDatasetJsonStream(dataset, bos)
        }
        upsertDatasetSummaryIndex(
            SavedDatasetSummary(
                id = dataset.id,
                name = dataset.name,
                fileName = dataset.fileName,
                caseCount = dataset.cases.size,
                varCount = dataset.variables.size,
                lastModifiedMillis = outFile.lastModified().takeIf { it > 0 } ?: System.currentTimeMillis()
            )
        )
    }

    fun loadSavedDatasetById(datasetId: String): Dataset? {
        val safeName = datasetId.replace(SAFE_FILE_ID_REGEX, "_") + ".json"
        val directFile = File(datasetsDir, safeName)
        if (directFile.exists()) {
            runCatching {
                BufferedInputStream(directFile.inputStream(), IO_BUFFER_SIZE).use { bis ->
                    tryParseStatLabJsonStream(bis)?.let { return it }
                }
            }
        }
        val files = datasetsDir.listFiles { f -> f.extension == "json" } ?: return null
        for (file in files) {
            val summary = readDatasetSummaryOnly(file)
            if (summary?.id == datasetId) {
                runCatching {
                    BufferedInputStream(file.inputStream(), IO_BUFFER_SIZE).use { bis ->
                        return tryParseStatLabJsonStream(bis)
                    }
                }
            }
        }
        return null
    }

    fun listSavedDatasetSummaries(): List<SavedDatasetSummary> {
        val indexed = readDatasetIndexFile()
        val files = datasetsDir.listFiles { f -> f.extension == "json" }?.toList().orEmpty()
        if (files.isEmpty()) return emptyList()

        val bySafeName = HashMap<String, SavedDatasetSummary>(indexed.size * 2)
        indexed.forEach { s ->
            val safeName = s.id.replace(SAFE_FILE_ID_REGEX, "_") + ".json"
            bySafeName[safeName] = s
        }

        val result = ArrayList<SavedDatasetSummary>(files.size)
        var dirty = false
        for (file in files.sortedByDescending { it.lastModified() }) {
            val cached = bySafeName[file.name]
            if (cached != null && cached.lastModifiedMillis >= file.lastModified() - 500) {
                result.add(cached)
            } else {
                val parsed = readDatasetSummaryOnly(file)
                if (parsed != null) {
                    result.add(parsed)
                    dirty = true
                }
            }
        }
        if (dirty) writeDatasetIndexFile(result)
        return result.sortedByDescending { it.lastModifiedMillis }
    }

    fun listSavedDatasets(): List<Dataset> {
        return datasetsDir.listFiles { f -> f.extension == "json" }
            ?.sortedByDescending { it.lastModified() }
            ?.mapNotNull { file ->
                runCatching {
                    BufferedInputStream(file.inputStream(), IO_BUFFER_SIZE).use { bis ->
                        tryParseStatLabJsonStream(bis)
                    }
                }.getOrNull()
            } ?: emptyList()
    }

    fun tryParseStatLabJsonStream(inputStream: InputStream): Dataset? {
        return runCatching {
            BufferedReader(InputStreamReader(BufferedInputStream(inputStream, IO_BUFFER_SIZE), Charsets.UTF_8), IO_BUFFER_SIZE).use { br ->
                br.mark(4)
                val first = br.read()
                if (first != 0xFEFF) br.reset()
                JsonReader(br).use { reader ->
                    if (reader.peek() != JsonToken.BEGIN_OBJECT) return@runCatching null
                    readDatasetFromJsonReader(reader)
                }
            }
        }.getOrNull()
    }

    fun tryParseStatLabJson(bytes: ByteArray): Dataset? {
        if (bytes.isEmpty()) return null
        val isUtf8Stream = bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        if (isUtf8Stream || (bytes.isNotEmpty() && bytes.first() == '{'.code.toByte())) {
            tryParseStatLabJsonStream(bytes.inputStream())?.let { return it }
        }
        val head = ExcelReader.decodeTextBytes(bytes, TextEncodingOption.AUTO).trimStart()
        if (!head.startsWith("{")) return null
        return tryParseStatLabJsonStream(head.byteInputStream(Charsets.UTF_8))
    }

    fun tryParseSpssSav(bytes: ByteArray, fileName: String = "imported.sav"): Dataset? {
        if (!SavFileCodec.isSavFile(bytes, fileName)) return null
        return runCatching { SavFileCodec.readSav(bytes, fileName) }.getOrNull()
    }

    fun saveDatasetToStream(
        dataset: Dataset,
        format: DatasetSaveFormat,
        outputStream: OutputStream
    ) {
        when (format) {
            DatasetSaveFormat.SPSS_SAV -> {
                SavFileCodec.writeSav(dataset, outputStream)
            }
            DatasetSaveFormat.STATLAB_JSON -> {
                writeDatasetJsonStream(dataset, outputStream)
            }
            DatasetSaveFormat.CSV_UTF8 -> {
                BufferedWriter(OutputStreamWriter(outputStream, Charsets.UTF_8)).use { w ->
                    // UTF-8 BOM guarantees Excel opens Persian/Arabic characters cleanly
                    w.write("\uFEFF")
                    w.write(dataset.variables.joinToString(",") { csvEscape(it.name) })
                    w.newLine()
                    val varNames = dataset.variables.map { it.name }
                    for (row in dataset.cases) {
                        val line = varNames.joinToString(",") { vName -> csvEscape(row[vName].orEmpty()) }
                        w.write(line)
                        w.newLine()
                    }
                    w.flush()
                }
            }
            DatasetSaveFormat.EXCEL_XLSX -> {
                writeDatasetAsXlsx(dataset, outputStream)
            }
        }
    }

    private fun writeDatasetAsXlsx(dataset: Dataset, outputStream: OutputStream) {
        ZipOutputStream(outputStream).use { zos ->
            fun putEntry(name: String, content: String) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            putEntry(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
</Types>"""
            )
            putEntry(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""
            )
            putEntry(
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>
    <sheet name="Data" sheetId="1" r:id="rId1"/>
  </sheets>
</workbook>"""
            )
            putEntry(
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
</Relationships>"""
            )

            zos.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
            val w = BufferedWriter(OutputStreamWriter(zos, Charsets.UTF_8))
            w.write("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
            // Header row (r=1)
            w.write("""<row r="1">""")
            dataset.variables.forEachIndexed { colIdx, v ->
                val ref = "${colIndexToExcelRef(colIdx)}1"
                w.write("""<c r="$ref" t="inlineStr"><is><t>${xmlEscape(v.name)}</t></is></c>""")
            }
            w.write("</row>")

            val vars = dataset.variables
            for (rIdx in dataset.cases.indices) {
                val excelRowNum = rIdx + 2
                val row = dataset.cases[rIdx]
                w.write("""<row r="$excelRowNum">""")
                for (cIdx in vars.indices) {
                    val v = vars[cIdx]
                    val raw = row[v.name].orEmpty()
                    if (raw.isEmpty()) continue
                    val ref = "${colIndexToExcelRef(cIdx)}$excelRowNum"
                    val num = if (v.type.isNumericLike) com.example.model.toLocalizedDoubleOrNull(raw) else null
                    if (num != null && !num.isNaN() && !num.isInfinite()) {
                        val cleanNum = com.example.model.normalizeNegativeZero(num, 8)
                        val txtVal = if (cleanNum % 1.0 == 0.0 && cleanNum in -9e15..9e15) {
                            cleanNum.toLong().toString()
                        } else {
                            cleanNum.toString()
                        }
                        w.write("""<c r="$ref"><v>$txtVal</v></c>""")
                    } else {
                        w.write("""<c r="$ref" t="inlineStr"><is><t>${xmlEscape(raw)}</t></is></c>""")
                    }
                }
                w.write("</row>")
            }
            w.write("</sheetData></worksheet>")
            w.flush()
            zos.closeEntry()
            zos.finish()
        }
    }

    private fun colIndexToExcelRef(index: Int): String {
        var idx = index + 1
        val sb = StringBuilder()
        while (idx > 0) {
            val rem = (idx - 1) % 26
            sb.append(('A'.code + rem).toChar())
            idx = (idx - 1) / 26
        }
        return sb.reverse().toString()
    }

    private fun csvEscape(value: String): String {
        return if (value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')) {
            "\"" + value.replace("\"", "\"\"") + "\""
        } else {
            value
        }
    }

    private fun xmlEscape(value: String): String = buildString(value.length + 8) {
        for (ch in value) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }

    fun loadRecentFiles(): List<RecentFileEntry> {
        if (!recentFilesFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(recentFilesFile.readText())
            List(arr.length()) { i ->
                val obj = arr.getJSONObject(i)
                RecentFileEntry(
                    id = obj.getString("id"),
                    displayName = obj.getString("displayName"),
                    sourceType = runCatching { RecentFileSource.valueOf(obj.getString("sourceType")) }
                        .getOrDefault(RecentFileSource.WORKSPACE),
                    uriString = obj.optString("uriString").takeIf { it.isNotBlank() },
                    workspaceDatasetId = obj.optString("workspaceDatasetId").takeIf { it.isNotBlank() },
                    formatExtension = obj.optString("formatExtension", "json"),
                    caseCount = obj.optInt("caseCount", 0),
                    varCount = obj.optInt("varCount", 0),
                    lastOpenedMillis = obj.optLong("lastOpenedMillis", 0L)
                )
            }
        }.getOrDefault(emptyList())
    }

    fun recordRecentFile(entry: RecentFileEntry, maxItems: Int = 10): List<RecentFileEntry> {
        val current = loadRecentFiles()
        val deduped = current.filterNot { existing ->
            (entry.uriString != null && existing.uriString == entry.uriString) ||
                (entry.workspaceDatasetId != null && existing.workspaceDatasetId == entry.workspaceDatasetId && entry.uriString == null) ||
                existing.id == entry.id
        }
        val updated = (listOf(entry) + deduped).take(maxItems)
        saveRecentFiles(updated)
        return updated
    }

    fun clearRecentFiles(): List<RecentFileEntry> {
        if (recentFilesFile.exists()) recentFilesFile.delete()
        return emptyList()
    }

    private fun saveRecentFiles(list: List<RecentFileEntry>) {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(JSONObject().apply {
                put("id", item.id)
                put("displayName", item.displayName)
                put("sourceType", item.sourceType.name)
                put("uriString", item.uriString ?: "")
                put("workspaceDatasetId", item.workspaceDatasetId ?: "")
                put("formatExtension", item.formatExtension)
                put("caseCount", item.caseCount)
                put("varCount", item.varCount)
                put("lastOpenedMillis", item.lastOpenedMillis)
            })
        }
        recentFilesFile.writeText(arr.toString())
    }

    fun saveOptions(options: AppOptions) {
        val json = JSONObject().apply {
            put("defaultTableLookId", options.defaultTableLookId)
            put("viewerAlignTitleCenter", options.viewerAlignTitleCenter)
            put("viewerShowWarnings", options.viewerShowWarnings)
            put("viewerShowLog", options.viewerShowLog)
            put("outputVarDisplay", options.outputVarDisplay.name)
            put("outputValDisplay", options.outputValDisplay.name)
            put("showValueLabelsInEditor", options.showValueLabelsInEditor)
            put("showGridLines", options.showGridLines)
            if (options.darkThemeOverride != null) put("darkThemeOverride", options.darkThemeOverride)
            put("language", options.language.name)
            put("legalAccepted", options.legalAccepted)
            put("defaultAlpha", options.defaultAlpha)
            put("defaultMissingPairwise", options.defaultMissingPairwise)
            put("highlightSigAtAlpha", options.highlightSigAtAlpha)
        }
        optionsFile.writeText(json.toString())
    }

    fun loadOptions(): AppOptions {
        if (!optionsFile.exists()) return AppOptions()
        return runCatching {
            val j = JSONObject(optionsFile.readText())
            AppOptions(
                defaultTableLookId = j.optString("defaultTableLookId", "system_default"),
                viewerAlignTitleCenter = j.optBoolean("viewerAlignTitleCenter", true),
                viewerShowWarnings = j.optBoolean("viewerShowWarnings", true),
                viewerShowLog = j.optBoolean("viewerShowLog", true),
                outputVarDisplay = OutputLabelDisplayMode.valueOf(j.optString("outputVarDisplay", "LABELS")),
                outputValDisplay = OutputValueDisplayMode.valueOf(j.optString("outputValDisplay", "LABELS")),
                showValueLabelsInEditor = j.optBoolean("showValueLabelsInEditor", false),
                showGridLines = j.optBoolean("showGridLines", true),
                darkThemeOverride = if (j.has("darkThemeOverride")) j.getBoolean("darkThemeOverride") else null,
                language = runCatching { AppLanguage.valueOf(j.optString("language", "EN")) }.getOrDefault(AppLanguage.EN),
                legalAccepted = j.optBoolean("legalAccepted", false),
                defaultAlpha = j.optDouble("defaultAlpha", 0.05).coerceIn(0.0001, 0.25),
                defaultMissingPairwise = j.optBoolean("defaultMissingPairwise", true),
                highlightSigAtAlpha = j.optBoolean("highlightSigAtAlpha", true)
            )
        }.getOrDefault(AppOptions())
    }

    internal fun writeDatasetJsonStream(ds: Dataset, outputStream: OutputStream) {
        val writer = JsonWriter(BufferedWriter(OutputStreamWriter(outputStream, Charsets.UTF_8), IO_BUFFER_SIZE))
        writer.beginObject()
        writer.name("id").value(ds.id)
        writer.name("name").value(ds.name)
        writer.name("fileName").value(ds.fileName)
        writer.name("description").value(ds.description)
        writer.name("variables")
        writer.beginArray()
        for (v in ds.variables) {
            writer.beginObject()
            writer.name("name").value(v.name)
            writer.name("type").value(v.type.name)
            writer.name("width").value(v.width)
            writer.name("decimals").value(v.decimals)
            writer.name("label").value(v.label)
            writer.name("valueLabels")
            writer.beginObject()
            for ((k, lbl) in v.valueLabels) {
                writer.name(k).value(lbl)
            }
            writer.endObject()
            writer.name("missing")
            writer.beginObject()
            when (val m = v.missing) {
                is MissingSpec.None -> writer.name("kind").value("none")
                is MissingSpec.Discrete -> {
                    writer.name("kind").value("discrete")
                    writer.name("values")
                    writer.beginArray()
                    m.values.forEach { writer.value(it) }
                    writer.endArray()
                }
                is MissingSpec.RangePlusDiscrete -> {
                    writer.name("kind").value("range")
                    writer.name("low").value(m.low)
                    writer.name("high").value(m.high)
                    writer.name("discrete").value(m.discrete ?: "")
                }
            }
            writer.endObject()
            writer.name("align").value(v.align.name)
            writer.name("measure").value(v.measure.name)
            writer.endObject()
        }
        writer.endArray()

        writer.name("cases")
        writer.beginArray()
        val varNames = ds.variables.map { it.name }
        for (i in ds.cases.indices) {
            EngineCancellation.checkInterrupt(i)
            val row = ds.cases[i]
            writer.beginObject()
            for (vName in varNames) {
                val cell = row[vName]
                if (!cell.isNullOrEmpty()) {
                    writer.name(vName).value(cell)
                }
            }
            writer.endObject()
        }
        writer.endArray()
        writer.endObject()
        writer.flush()
    }

    private fun readDatasetFromJsonReader(reader: JsonReader): Dataset? {
        var id = ""
        var name = ""
        var fileName = ""
        var description = ""
        val vars = mutableListOf<VariableDef>()
        var hasVariablesKey = false
        var hasCasesKey = false
        val pendingCaseMaps = ArrayList<HashMap<String, String>>()
        var directCases: ArrayList<Map<String, String>>? = null
        var directColIndex: Map<String, Int>? = null
        val cellPool = HashMap<String, String>(1024)

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "id" -> id = reader.nextString()
                "name" -> name = reader.nextString()
                "fileName" -> fileName = reader.nextString()
                "description" -> description = reader.nextString()
                "variables" -> {
                    hasVariablesKey = true
                    reader.beginArray()
                    while (reader.hasNext()) {
                        vars.add(readVariableDef(reader))
                    }
                    reader.endArray()
                }
                "cases" -> {
                    hasCasesKey = true
                    reader.beginArray()
                    var rowCounter = 0
                    if (hasVariablesKey && vars.isNotEmpty()) {
                        val colIndex = CompactRowMap.buildIndex(vars.map { it.name })
                        directColIndex = colIndex
                        val list = ArrayList<Map<String, String>>(64)
                        val varCount = vars.size
                        while (reader.hasNext()) {
                            EngineCancellation.checkInterrupt(rowCounter++)
                            val vals = Array(varCount) { "" }
                            reader.beginObject()
                            while (reader.hasNext()) {
                                val k = reader.nextName()
                                val v = when (reader.peek()) {
                                    JsonToken.NULL -> { reader.nextNull(); "" }
                                    JsonToken.BOOLEAN -> reader.nextBoolean().toString()
                                    else -> reader.nextString()
                                }
                                val cIdx = colIndex[k]
                                if (cIdx != null && v.isNotEmpty()) {
                                    vals[cIdx] = internCell(cellPool, v)
                                }
                            }
                            reader.endObject()
                            list.add(CompactRowMap(colIndex, vals))
                        }
                        directCases = list
                    } else {
                        while (reader.hasNext()) {
                            EngineCancellation.checkInterrupt(rowCounter++)
                            val rowMap = HashMap<String, String>()
                            reader.beginObject()
                            while (reader.hasNext()) {
                                val k = reader.nextName()
                                val v = when (reader.peek()) {
                                    JsonToken.NULL -> { reader.nextNull(); "" }
                                    JsonToken.BOOLEAN -> reader.nextBoolean().toString()
                                    else -> reader.nextString()
                                }
                                if (v.isNotEmpty()) rowMap[k] = v
                            }
                            reader.endObject()
                            pendingCaseMaps.add(rowMap)
                        }
                    }
                    reader.endArray()
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        if (!hasVariablesKey || !hasCasesKey) return null

        val cases: ArrayList<Map<String, String>> = if (directCases != null) {
            directCases
        } else {
            val colIndex = directColIndex ?: CompactRowMap.buildIndex(vars.map { it.name })
            val out = ArrayList<Map<String, String>>(pendingCaseMaps.size)
            for (i in pendingCaseMaps.indices) {
                EngineCancellation.checkInterrupt(i)
                val r = pendingCaseMaps[i]
                val vals = Array(vars.size) { vIdx ->
                    internCell(cellPool, r[vars[vIdx].name].orEmpty())
                }
                out.add(CompactRowMap(colIndex, vals))
            }
            pendingCaseMaps.clear()
            out
        }
        cellPool.clear()

        val resolvedName = name.ifBlank { "Dataset" }
        return Dataset(
            id = id.ifBlank { "ds_${System.currentTimeMillis()}" },
            name = resolvedName,
            fileName = fileName.ifBlank { resolvedName },
            description = description,
            variables = vars,
            cases = cases
        )
    }

    private fun readVariableDef(reader: JsonReader): VariableDef {
        var name = "VAR"
        var type = VariableType.NUMERIC
        var width = 8
        var decimals = 2
        var label = ""
        var vl = emptyMap<String, String>()
        var missing: MissingSpec = MissingSpec.None
        var align = CellAlignment.RIGHT
        var measure = MeasurementLevel.SCALE

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "name" -> name = reader.nextString()
                "type" -> type = runCatching { VariableType.valueOf(reader.nextString()) }.getOrDefault(VariableType.NUMERIC)
                "width" -> width = reader.nextInt()
                "decimals" -> decimals = reader.nextInt()
                "label" -> label = if (reader.peek() == JsonToken.NULL) { reader.nextNull(); "" } else reader.nextString()
                "valueLabels" -> {
                    val map = linkedMapOf<String, String>()
                    reader.beginObject()
                    while (reader.hasNext()) {
                        val k = reader.nextName()
                        val v = if (reader.peek() == JsonToken.NULL) { reader.nextNull(); "" } else reader.nextString()
                        map[k] = v
                    }
                    reader.endObject()
                    vl = map
                }
                "missing" -> {
                    var kind = "none"
                    val vals = mutableListOf<String>()
                    var low = 0.0
                    var high = 0.0
                    var disc = ""
                    reader.beginObject()
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "kind" -> kind = reader.nextString()
                            "values" -> {
                                reader.beginArray()
                                while (reader.hasNext()) vals.add(reader.nextString())
                                reader.endArray()
                            }
                            "low" -> low = reader.nextDouble()
                            "high" -> high = reader.nextDouble()
                            "discrete" -> disc = if (reader.peek() == JsonToken.NULL) { reader.nextNull(); "" } else reader.nextString()
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                    missing = when (kind) {
                        "discrete" -> MissingSpec.Discrete(vals)
                        "range" -> MissingSpec.RangePlusDiscrete(low, high, disc.takeIf { it.isNotBlank() })
                        else -> MissingSpec.None
                    }
                }
                "align" -> align = runCatching { CellAlignment.valueOf(reader.nextString()) }.getOrDefault(CellAlignment.RIGHT)
                "measure" -> measure = runCatching { MeasurementLevel.valueOf(reader.nextString()) }.getOrDefault(MeasurementLevel.SCALE)
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        return VariableDef(
            name = name,
            type = type,
            width = width,
            decimals = decimals,
            label = label,
            valueLabels = vl,
            missing = missing,
            align = align,
            measure = measure
        )
    }

    private fun readDatasetSummaryOnly(file: File): SavedDatasetSummary? {
        return runCatching {
            BufferedReader(InputStreamReader(BufferedInputStream(file.inputStream(), 16 * 1024), Charsets.UTF_8)).use { br ->
                JsonReader(br).use { reader ->
                    if (reader.peek() != JsonToken.BEGIN_OBJECT) return@runCatching null
                    var id = ""
                    var name = ""
                    var fileName = ""
                    var varCount = 0
                    var caseCount = 0
                    reader.beginObject()
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "id" -> id = reader.nextString()
                            "name" -> name = reader.nextString()
                            "fileName" -> fileName = reader.nextString()
                            "variables" -> {
                                reader.beginArray()
                                while (reader.hasNext()) {
                                    varCount++
                                    reader.skipValue()
                                }
                                reader.endArray()
                            }
                            "cases" -> {
                                reader.beginArray()
                                while (reader.hasNext()) {
                                    caseCount++
                                    reader.skipValue()
                                }
                                reader.endArray()
                            }
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                    if (id.isBlank()) return@runCatching null
                    SavedDatasetSummary(
                        id = id,
                        name = name.ifBlank { id },
                        fileName = fileName.ifBlank { name },
                        caseCount = caseCount,
                        varCount = varCount,
                        lastModifiedMillis = file.lastModified()
                    )
                }
            }
        }.getOrNull()
    }

    private fun readDatasetIndexFile(): List<SavedDatasetSummary> {
        if (!datasetsIndexFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(datasetsIndexFile.readText())
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                SavedDatasetSummary(
                    id = o.getString("id"),
                    name = o.optString("name", o.getString("id")),
                    fileName = o.optString("fileName", ""),
                    caseCount = o.optInt("caseCount", 0),
                    varCount = o.optInt("varCount", 0),
                    lastModifiedMillis = o.optLong("lastModifiedMillis", 0L)
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun writeDatasetIndexFile(list: List<SavedDatasetSummary>) {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("name", s.name)
                put("fileName", s.fileName)
                put("caseCount", s.caseCount)
                put("varCount", s.varCount)
                put("lastModifiedMillis", s.lastModifiedMillis)
            })
        }
        datasetsIndexFile.writeText(arr.toString())
    }

    private fun upsertDatasetSummaryIndex(summary: SavedDatasetSummary) {
        val existing = readDatasetIndexFile().filterNot { it.id == summary.id }
        writeDatasetIndexFile(listOf(summary) + existing)
    }
}
