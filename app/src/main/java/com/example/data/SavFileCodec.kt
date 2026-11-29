package com.example.data

import com.example.engine.EngineCancellation
import com.example.model.CellAlignment
import com.example.model.CompactRowMap
import com.example.model.Dataset
import com.example.model.MeasurementLevel
import com.example.model.MissingSpec
import com.example.model.VariableDef
import com.example.model.VariableType
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.zip.InflaterInputStream
import kotlin.math.abs

/**
 * Genuine IBM SPSS Statistics System File (.sav) binary codec ($FL2 / $FL3).
 *
 * Supports:
 * - Writing standard little-endian $FL2 .sav files with UTF-8 encoding (Subtype 20),
 *   machine info (Subtype 3 & 4), variable display attributes (Subtype 11),
 *   long/Unicode/Persian variable names (Subtype 13), variable labels,
 *   short & long-string value labels (Type 3/4 and Subtype 21), and missing values.
 * - Reading $FL2 and $FL3 (.sav) files (uncompressed, bytecode-compressed, and zlib-compressed)
 *   with automatic charset detection (UTF-8, Windows-1256 Persian, Windows-1252).
 */
object SavFileCodec {

    private const val MAGIC_FL2 = "\$FL2"
    private const val MAGIC_FL3 = "\$FL3"

    // Standard IEEE 754 bit pattern for SPSS SYSMIS (-Double.MAX_VALUE)
    private const val SYSMIS_BITS: Long = -0x0010000000000001L // 0xFFEFFFFFFFFFFFFFL
    private const val LOWEST_BITS: Long = -0x0010000000000002L // 0xFFEFFFFFFFFFFFFEL
    private const val HIGHEST_BITS: Long = 0x7FEFFFFFFFFFFFFFL

    // SPSS epoch: 1582-10-14 00:00:00 UTC in Java epoch milliseconds (-12219292800000L)
    private const val SPSS_EPOCH_MILLIS: Long = -12219292800000L

    private const val FMT_A = 1
    private const val FMT_N = 4
    private const val FMT_F = 5
    private const val FMT_E = 17
    private const val FMT_DATE = 20
    private const val FMT_DOLLAR = 25
    private const val FMT_COMMA = 26
    private const val FMT_DOT = 27

    fun isSavFile(bytes: ByteArray, fileName: String = ""): Boolean {
        if (bytes.size >= 4) {
            val magic = String(bytes, 0, 4, Charsets.US_ASCII)
            if (magic == MAGIC_FL2 || magic == MAGIC_FL3) return true
        }
        return fileName.lowercase(Locale.ROOT).endsWith(".sav") && bytes.size >= 176
    }

    // =========================================================================
    // WRITER (Dataset -> Standard IBM SPSS .sav binary stream)
    // =========================================================================

    fun writeSav(dataset: Dataset, outputStream: OutputStream) {
        val out = BufferedOutputStream(outputStream, 32 * 1024)
        val rawVars = dataset.variables.ifEmpty {
            listOf(VariableDef(name = "VAR00001", type = VariableType.NUMERIC))
        }

        val specs = prepareWriteSpecs(dataset, rawVars)
        val totalSlots = specs.sumOf { it.slotCount }

        val scratch8 = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        val scratch4 = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)

        fun writeInt32(v: Int) {
            scratch4.clear()
            scratch4.putInt(v)
            out.write(scratch4.array(), 0, 4)
        }

        fun writeFloat64(v: Double) {
            scratch8.clear()
            scratch8.putDouble(v)
            out.write(scratch8.array(), 0, 8)
        }

        fun writeRawLong64(bits: Long) {
            scratch8.clear()
            scratch8.putLong(bits)
            out.write(scratch8.array(), 0, 8)
        }

        fun writePaddedUtf8(text: String, maxBytes: Int, paddedLength: Int) {
            out.write(encodeFixedUtf8Bytes(text, maxBytes, paddedLength))
        }

        // 1. Header Record (176 bytes)
        out.write(MAGIC_FL2.toByteArray(Charsets.US_ASCII)) // 4 bytes
        val prodName = "@(#) IBM SPSS STATISTICS StatLab Studio 1.0"
        writePaddedUtf8(prodName, 60, 60) // 60 bytes
        writeInt32(2) // layout_code = 2
        writeInt32(totalSlots) // nominal_case_size (number of 8-byte slots per case)
        writeInt32(0) // compression = 0 (uncompressed for 100% universal compatibility)
        writeInt32(0) // weight_index = 0
        writeInt32(dataset.cases.size) // ncases
        writeFloat64(100.0) // bias = 100.0

        val now = System.currentTimeMillis()
        val dateStr = SimpleDateFormat("dd MMM yy", Locale.US).format(now)
        val timeStr = SimpleDateFormat("HH:mm:ss", Locale.US).format(now)
        writePaddedUtf8(dateStr, 9, 9) // 9 bytes
        writePaddedUtf8(timeStr, 8, 8) // 8 bytes
        val fileLabelText = dataset.description.ifBlank { dataset.name }
        writePaddedUtf8(fileLabelText, 64, 64) // 64 bytes
        out.write(ByteArray(3)) // 3 zero padding bytes

        // 2. Variable Records (Record Type 2)
        for (spec in specs) {
            val v = spec.variable
            val varLabelBytes = if (v.label.isNotBlank() && v.label != v.name) {
                truncateUtf8(v.label, 256)
            } else null

            val missingSpec = prepareMissingValues(spec)

            writeInt32(2) // rec_type = 2
            writeInt32(if (spec.isString) spec.byteWidth else 0) // type: 0 = numeric, 1..255 = string width
            writeInt32(if (varLabelBytes != null) 1 else 0) // has_var_label
            writeInt32(missingSpec.code) // n_missing_values
            writeInt32(spec.packedFormat) // print format
            writeInt32(spec.packedFormat) // write format
            writePaddedUtf8(spec.shortName, 8, 8) // 8-byte short ASCII name

            if (varLabelBytes != null) {
                writeInt32(varLabelBytes.size)
                val paddedLen = ((varLabelBytes.size + 3) / 4) * 4
                out.write(varLabelBytes)
                repeat(paddedLen - varLabelBytes.size) { out.write(' '.code) }
            }

            for (rawBlock in missingSpec.blocks) {
                out.write(rawBlock)
            }

            // Continuation slots (type = -1) for string variables wider than 8 bytes
            repeat(spec.slotCount - 1) {
                writeInt32(2) // rec_type = 2
                writeInt32(-1) // continuation slot
                writeInt32(0) // has_var_label
                writeInt32(0) // n_missing_values
                writeInt32(0) // print
                writeInt32(0) // write
                out.write("        ".toByteArray(Charsets.US_ASCII))
            }
        }

        // 3. Value Labels (Record Types 3 & 4 for numeric and <= 8-byte strings)
        for (spec in specs) {
            if (spec.variable.valueLabels.isEmpty()) continue
            if (spec.isString && spec.byteWidth > 8) continue // handled via Subtype 21 below

            val entries = mutableListOf<Pair<ByteArray, ByteArray>>()
            for ((rawKey, rawLbl) in spec.variable.valueLabels) {
                val lblBytes = truncateUtf8(rawLbl, 120)
                if (spec.isString) {
                    val keyBlock = encodeFixedUtf8Bytes(rawKey, 8, 8)
                    entries.add(keyBlock to lblBytes)
                } else {
                    val numVal = com.example.model.toLocalizedDoubleOrNull(rawKey) ?: continue
                    val valBuf = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putDouble(numVal).array()
                    entries.add(valBuf to lblBytes)
                }
            }
            if (entries.isNotEmpty()) {
                writeInt32(3) // rec_type = 3
                writeInt32(entries.size)
                for ((valBlock, lblBytes) in entries) {
                    out.write(valBlock)
                    out.write(lblBytes.size and 0xFF)
                    out.write(lblBytes)
                    val totalWithLen = 1 + lblBytes.size
                    val rem = totalWithLen % 8
                    if (rem != 0) {
                        repeat(8 - rem) { out.write(' '.code) }
                    }
                }
                writeInt32(4) // rec_type = 4
                writeInt32(1) // var_count
                writeInt32(spec.oneBasedSlotIndex) // 1-based slot index
            }
        }

        // 4. Extension Records (Record Type 7)
        // Subtype 3: Machine integer info (marks UTF-8 codepage 65001)
        writeInt32(7)
        writeInt32(3)
        writeInt32(4)
        writeInt32(8)
        writeInt32(27) // major
        writeInt32(0)  // minor
        writeInt32(1)  // revision
        writeInt32(-1) // machine_code
        writeInt32(1)  // IEEE 754 floating point
        writeInt32(1)  // compression_code
        writeInt32(2)  // little-endian
        writeInt32(65001) // UTF-8 character code

        // Subtype 4: Machine floating-point info (SYSMIS, HIGHEST, LOWEST)
        writeInt32(7)
        writeInt32(4)
        writeInt32(8)
        writeInt32(3)
        writeRawLong64(SYSMIS_BITS)
        writeRawLong64(HIGHEST_BITS)
        writeRawLong64(LOWEST_BITS)

        // Subtype 11: Variable display parameters (Measurement Level, Width, Alignment)
        writeInt32(7)
        writeInt32(11)
        writeInt32(4)
        writeInt32(specs.size * 3)
        for (spec in specs) {
            val v = spec.variable
            val measureCode = when (v.measure) {
                MeasurementLevel.NOMINAL -> 1
                MeasurementLevel.ORDINAL -> 2
                MeasurementLevel.SCALE -> 3
            }
            val alignCode = when (v.align) {
                CellAlignment.LEFT -> 0
                CellAlignment.RIGHT -> 1
                CellAlignment.CENTER -> 2
            }
            writeInt32(measureCode)
            writeInt32(v.width.coerceIn(1, 255))
            writeInt32(alignCode)
        }

        // Subtype 13: Long / Unicode / Persian variable names mapping (SHORT=LongName)
        val longNamePairs = specs.joinToString("\t") { spec ->
            val cleanLong = spec.variable.name.replace('\t', ' ').replace('=', '_').ifBlank { spec.shortName }
            val truncatedLong = String(truncateUtf8(cleanLong, 64), Charsets.UTF_8)
            "${spec.shortName}=$truncatedLong"
        }.toByteArray(Charsets.UTF_8)
        if (longNamePairs.isNotEmpty()) {
            writeInt32(7)
            writeInt32(13)
            writeInt32(1)
            writeInt32(longNamePairs.size)
            out.write(longNamePairs)
        }

        // Subtype 20: Character Encoding ("UTF-8")
        val utf8Tag = "UTF-8".toByteArray(Charsets.US_ASCII)
        writeInt32(7)
        writeInt32(20)
        writeInt32(1)
        writeInt32(utf8Tag.size)
        out.write(utf8Tag)

        // Subtype 21: Long String Value Labels (for string vars with byteWidth > 8)
        val longStrSpecs = specs.filter { it.isString && it.byteWidth > 8 && it.variable.valueLabels.isNotEmpty() }
        if (longStrSpecs.isNotEmpty()) {
            val buf = ByteArrayOutputStream()
            val bb = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
            fun putB32(v: Int) {
                bb.clear(); bb.putInt(v); buf.write(bb.array(), 0, 4)
            }
            for (spec in longStrSpecs) {
                val cleanLong = spec.variable.name.replace('\t', ' ').replace('=', '_').ifBlank { spec.shortName }
                val varNameBytes = truncateUtf8(cleanLong, 64)
                putB32(varNameBytes.size)
                buf.write(varNameBytes)
                putB32(spec.byteWidth)
                putB32(spec.variable.valueLabels.size)
                for ((k, lbl) in spec.variable.valueLabels) {
                    val keyBytes = encodeFixedUtf8Bytes(k, spec.byteWidth, spec.byteWidth)
                    val lblBytes = lbl.toByteArray(Charsets.UTF_8)
                    putB32(keyBytes.size)
                    buf.write(keyBytes)
                    putB32(lblBytes.size)
                    buf.write(lblBytes)
                }
            }
            val payload = buf.toByteArray()
            writeInt32(7)
            writeInt32(21)
            writeInt32(1)
            writeInt32(payload.size)
            out.write(payload)
        }

        // 5. Dictionary Termination Record (Type 999)
        writeInt32(999)
        writeInt32(0)

        // 6. Data Records (uncompressed: 8 bytes per slot, row by row)
        val dateFormats = listOf(
            SimpleDateFormat("dd-MMM-yyyy", Locale.US),
            SimpleDateFormat("yyyy-MM-dd", Locale.US),
            SimpleDateFormat("MM/dd/yyyy", Locale.US),
            SimpleDateFormat("yyyy/MM/dd", Locale.US)
        ).onEach { it.timeZone = TimeZone.getTimeZone("UTC"); it.isLenient = false }

        for (rIdx in dataset.cases.indices) {
            EngineCancellation.checkInterrupt(rIdx)
            val row = dataset.cases[rIdx]
            for (spec in specs) {
                val rawVal = row[spec.variable.name].orEmpty()
                if (spec.isString) {
                    val paddedTotalBytes = spec.slotCount * 8
                    out.write(encodeFixedUtf8Bytes(rawVal, spec.byteWidth, paddedTotalBytes))
                } else if (spec.isSpssDate) {
                    val spssSeconds = parseDateToSpssSeconds(rawVal, dateFormats)
                    if (spssSeconds != null) {
                        writeFloat64(spssSeconds)
                    } else {
                        writeRawLong64(SYSMIS_BITS)
                    }
                } else {
                    val clean = com.example.model.normalizeDigits(rawVal).trim()
                    val num = if (clean.isEmpty() || clean == ".") null else {
                        com.example.model.toLocalizedDoubleOrNull(clean.replace(",", "").replace("$", ""))
                    }
                    if (num != null && !num.isNaN() && !num.isInfinite()) {
                        writeFloat64(num)
                    } else {
                        writeRawLong64(SYSMIS_BITS)
                    }
                }
            }
        }

        out.flush()
    }

    // =========================================================================
    // READER (IBM SPSS .sav binary bytes -> Dataset)
    // =========================================================================

    fun readSav(bytes: ByteArray, fileName: String = "imported.sav"): Dataset? {
        if (bytes.size < 176) return null
        val magic = String(bytes, 0, 4, Charsets.US_ASCII)
        if (magic != MAGIC_FL2 && magic != MAGIC_FL3) return null

        val headerOrder = detectByteOrder(bytes)
        val reader = SavBinaryReader(bytes, headerOrder)
        reader.skip(4) // skip magic
        reader.skip(60) // skip product name
        reader.readInt32() // layout_code (2)
        val nominalCaseSize = reader.readInt32()
        val compression = reader.readInt32()
        reader.readInt32() // weight_index
        val nCasesHeader = reader.readInt32()
        val bias = reader.readFloat64()
        reader.skip(9) // creation_date
        reader.skip(8) // creation_time
        val rawFileLabel = reader.readBytes(64)
        reader.skip(3) // padding

        val slots = mutableListOf<ReadSlot>()
        val primaryVars = mutableListOf<ReadPrimaryVar>()
        val pendingValueLabels = mutableListOf<RawValueLabelEntry>()
        val varDisplayParams = mutableListOf<Triple<Int, Int, Int>>()
        var declaredCharsetName: String? = null
        var declaredCodepage: Int? = null
        var rawLongNamesPayload: ByteArray? = null
        var rawLongStringLengthsPayload: ByteArray? = null
        var rawLongStringValueLabelsPayload: ByteArray? = null
        var sysmisDouble = java.lang.Double.longBitsToDouble(SYSMIS_BITS)

        var currentPrimary: ReadPrimaryVar? = null
        var slotCounter = 0

        loop@ while (reader.remaining() >= 4) {
            val recType = reader.readInt32()
            when (recType) {
                2 -> {
                    val varType = reader.readInt32()
                    val hasVarLabel = reader.readInt32()
                    val nMissing = reader.readInt32()
                    val printFmt = reader.readInt32()
                    val writeFmt = reader.readInt32()
                    val rawShortName = reader.readBytes(8)

                    var rawLabel: ByteArray? = null
                    if (hasVarLabel == 1) {
                        val lblLen = reader.readInt32().coerceIn(0, 65536)
                        val paddedLen = ((lblLen + 3) / 4) * 4
                        val allLblBytes = reader.readBytes(paddedLen)
                        rawLabel = allLblBytes.copyOfRange(0, lblLen.coerceAtMost(allLblBytes.size))
                    }

                    val missingBlocks = mutableListOf<ByteArray>()
                    if (nMissing != 0) {
                        val count = abs(nMissing).coerceIn(0, 3)
                        repeat(count) { missingBlocks.add(reader.readBytes(8)) }
                    }

                    slotCounter++
                    if (varType == -1) {
                        currentPrimary?.let { it.slotCount++ }
                        slots.add(ReadSlot(slotCounter, isContinuation = true, primary = currentPrimary))
                    } else {
                        val pVar = ReadPrimaryVar(
                            oneBasedSlotIndex = slotCounter,
                            rawType = varType,
                            printFormat = printFmt,
                            writeFormat = writeFmt,
                            rawShortName = rawShortName,
                            rawLabel = rawLabel,
                            nMissingCode = nMissing,
                            rawMissingBlocks = missingBlocks
                        )
                        primaryVars.add(pVar)
                        currentPrimary = pVar
                        slots.add(ReadSlot(slotCounter, isContinuation = false, primary = pVar))
                    }
                }
                3 -> {
                    val count = reader.readInt32().coerceIn(0, 100_000)
                    val items = ArrayList<Pair<ByteArray, ByteArray>>(count)
                    repeat(count) {
                        val valBlock = reader.readBytes(8)
                        val lblLen = reader.readByteUnsigned()
                        val lblBytes = if (lblLen > 0) reader.readBytes(lblLen) else ByteArray(0)
                        val rem = (1 + lblLen) % 8
                        if (rem != 0) reader.skip(8 - rem)
                        items.add(valBlock to lblBytes)
                    }
                    // Immediately expect Type 4 record linking these value labels to variable indices
                    if (reader.remaining() >= 8) {
                        val nextType = reader.readInt32()
                        if (nextType == 4) {
                            val varCount = reader.readInt32().coerceIn(0, 100_000)
                            val varIndices = IntArray(varCount) { reader.readInt32() }
                            pendingValueLabels.add(RawValueLabelEntry(items, varIndices))
                        }
                    }
                }
                6 -> {
                    val nLines = reader.readInt32().coerceIn(0, 100_000)
                    reader.skip(nLines * 80)
                }
                7 -> {
                    val subtype = reader.readInt32()
                    val size = reader.readInt32().coerceAtLeast(0)
                    val count = reader.readInt32().coerceAtLeast(0)
                    val totalBytes = (size.toLong() * count.toLong()).coerceAtMost(reader.remaining().toLong()).toInt()
                    val payload = reader.readBytes(totalBytes)
                    val subReader = SavBinaryReader(payload, headerOrder)
                    when (subtype) {
                        3 -> {
                            if (count >= 8 && size == 4) {
                                repeat(7) { subReader.readInt32() }
                                declaredCodepage = subReader.readInt32()
                            }
                        }
                        4 -> {
                            if (count >= 1 && size == 8) {
                                sysmisDouble = subReader.readFloat64()
                            }
                        }
                        11 -> {
                            if (size == 4 && count >= 3) {
                                val varEntries = count / 3
                                repeat(varEntries) {
                                    varDisplayParams.add(
                                        Triple(subReader.readInt32(), subReader.readInt32(), subReader.readInt32())
                                    )
                                }
                            }
                        }
                        13 -> rawLongNamesPayload = payload
                        14 -> rawLongStringLengthsPayload = payload
                        20 -> declaredCharsetName = String(payload, Charsets.US_ASCII).trim('\u0000', ' ')
                        21 -> rawLongStringValueLabelsPayload = payload
                    }
                }
                999 -> {
                    reader.readInt32() // filler (0)
                    break@loop
                }
                else -> break@loop
            }
        }

        if (primaryVars.isEmpty()) return null

        val charset = resolveSavCharset(declaredCharsetName, declaredCodepage, primaryVars, rawLongNamesPayload)
        val fileLabel = decodeTrimmed(rawFileLabel, charset)

        // Resolve long variable names from Subtype 13
        val longNameMap = HashMap<String, String>()
        if (rawLongNamesPayload != null) {
            val text = String(rawLongNamesPayload, charset)
            text.split('\t').forEach { pair ->
                val eq = pair.indexOf('=')
                if (eq > 0) {
                    val shortKey = pair.substring(0, eq).trim()
                    val longVal = pair.substring(eq + 1).trim('\u0000', ' ')
                    if (longVal.isNotEmpty()) longNameMap[shortKey] = longVal
                }
            }
        }

        // Resolve very-long-string (>255 bytes) map from Subtype 14 if present
        val vlsLengthMap = HashMap<String, Int>()
        if (rawLongStringLengthsPayload != null) {
            val text = String(rawLongStringLengthsPayload, charset)
            text.split('\t').forEach { pair ->
                val eq = pair.indexOf('=')
                if (eq > 0) {
                    val shortKey = pair.substring(0, eq).trim()
                    val lenVal = pair.substring(eq + 1).trim('\u0000', ' ').toIntOrNull()
                    if (lenVal != null && lenVal > 0) vlsLengthMap[shortKey] = lenVal
                }
            }
        }

        // Attach Subtype 3/4 value labels
        val slotToPrimary = HashMap<Int, ReadPrimaryVar>(slots.size)
        slots.forEach { if (!it.isContinuation && it.primary != null) slotToPrimary[it.oneBasedSlotIndex] = it.primary }

        for (vlEntry in pendingValueLabels) {
            for (slotIdx in vlEntry.slotIndices) {
                val pVar = slotToPrimary[slotIdx] ?: continue
                for ((valBlock, lblBytes) in vlEntry.pairs) {
                    val labelText = String(lblBytes, charset).trimEnd('\u0000')
                    if (pVar.rawType == 0) {
                        val num = ByteBuffer.wrap(valBlock).order(headerOrder).double
                        val keyStr = formatCleanDouble(num)
                        pVar.valueLabels[keyStr] = labelText
                    } else {
                        val keyStr = decodeTrimmed(valBlock.copyOfRange(0, pVar.rawType.coerceAtMost(8)), charset)
                        pVar.valueLabels[keyStr] = labelText
                    }
                }
            }
        }

        // Build VariableDef list
        val usedNames = HashSet<String>(primaryVars.size * 2)
        val variables = ArrayList<VariableDef>(primaryVars.size)
        val vlsSkipPerVar = IntArray(primaryVars.size) { 0 }

        var idx = 0
        while (idx < primaryVars.size) {
            val pVar = primaryVars[idx]
            val shortName = decodeTrimmed(pVar.rawShortName, charset)
            val candidateName = (longNameMap[shortName] ?: shortName).ifBlank { "VAR_${idx + 1}" }
            var finalName = candidateName
            while (!usedNames.add(finalName)) {
                finalName += "_1"
            }
            pVar.resolvedName = finalName

            val fmtType = (pVar.printFormat ushr 16) and 0xFF
            val fmtWidth = (pVar.printFormat ushr 8) and 0xFF
            val fmtDecimals = pVar.printFormat and 0xFF
            val varType = mapSpssFormatToVariableType(pVar.rawType, fmtType)

            val displayTriple = varDisplayParams.getOrNull(idx)
            val measure = when (displayTriple?.first) {
                1 -> MeasurementLevel.NOMINAL
                2 -> MeasurementLevel.ORDINAL
                3 -> MeasurementLevel.SCALE
                else -> if (varType == VariableType.STRING) MeasurementLevel.NOMINAL else MeasurementLevel.SCALE
            }
            val align = when (displayTriple?.third) {
                0 -> CellAlignment.LEFT
                1 -> CellAlignment.RIGHT
                2 -> CellAlignment.CENTER
                else -> if (varType == VariableType.STRING) CellAlignment.LEFT else CellAlignment.RIGHT
            }
            val vlsTotalLen = vlsLengthMap[shortName]
            val dispWidth = (displayTriple?.second ?: fmtWidth).coerceIn(1, 255)
            val missingSpec = parseMissingSpec(pVar, varType, headerOrder, charset)

            variables.add(
                VariableDef(
                    name = finalName,
                    type = varType,
                    width = if (varType == VariableType.STRING) maxOf(dispWidth, pVar.rawType).coerceIn(1, 255) else dispWidth,
                    decimals = if (varType == VariableType.STRING || varType == VariableType.DATE) 0 else fmtDecimals.coerceIn(0, 16),
                    label = pVar.rawLabel?.let { decodeTrimmed(it, charset) }.orEmpty(),
                    valueLabels = pVar.valueLabels.toMap(),
                    missing = missingSpec,
                    align = align,
                    measure = measure
                )
            )

            // Handle VLS continuation variables in Subtype 14 (>255 bytes strings split across multiple Type 2 records)
            if (vlsTotalLen != null && vlsTotalLen > 255) {
                val extraSegments = ((vlsTotalLen - 252 + 251) / 252).coerceAtLeast(0)
                vlsSkipPerVar[idx] = extraSegments
                idx += extraSegments + 1
            } else {
                idx++
            }
        }

        // Attach Subtype 21 long-string value labels if present
        if (rawLongStringValueLabelsPayload != null) {
            applySubtype21ValueLabels(rawLongStringValueLabelsPayload, headerOrder, charset, variables)
        }

        // Read Data Section
        val dataInputStream: InputStream = when (compression) {
            2 -> {
                // $FL3 zlib compressed: read 24-byte header (zheader_ofs, ztrailer_ofs, ztrailer_len)
                if (reader.remaining() >= 24) {
                    val zHeaderOfs = reader.readInt64()
                    val zTrailerOfs = reader.readInt64()
                    reader.readInt64() // zTrailerLen
                    val start = zHeaderOfs.toInt().coerceIn(0, bytes.size)
                    val end = zTrailerOfs.toInt().coerceIn(start, bytes.size)
                    InflaterInputStream(ByteArrayInputStream(bytes, start, end - start))
                } else {
                    ByteArrayInputStream(ByteArray(0))
                }
            }
            else -> ByteArrayInputStream(bytes, reader.position(), reader.remaining())
        }

        val cases = readDataCases(
            input = BufferedInputStream(dataInputStream, 32 * 1024),
            compression = compression,
            bias = bias,
            headerOrder = headerOrder,
            charset = charset,
            sysmisDouble = sysmisDouble,
            primaryVars = primaryVars,
            variables = variables,
            vlsSkipPerVar = vlsSkipPerVar,
            nominalCaseSize = nominalCaseSize.coerceAtLeast(slotCounter),
            expectedCases = nCasesHeader
        )

        val cleanBaseName = fileName.substringBeforeLast('.').ifBlank { "Stat_Dataset" }
        return Dataset(
            name = cleanBaseName,
            fileName = fileName,
            description = fileLabel.ifBlank { "SAV Statistical Data file ($fileName)" },
            variables = variables,
            cases = cases
        )
    }

    // =========================================================================
    // INTERNAL HELPERS — WRITER
    // =========================================================================

    private data class WriteVarSpec(
        val variable: VariableDef,
        val shortName: String,
        val isString: Boolean,
        val isSpssDate: Boolean,
        val byteWidth: Int,
        val slotCount: Int,
        val packedFormat: Int,
        val oneBasedSlotIndex: Int
    )

    private data class WriteMissingSpec(
        val code: Int,
        val blocks: List<ByteArray>
    )

    private fun prepareWriteSpecs(dataset: Dataset, vars: List<VariableDef>): List<WriteVarSpec> {
        val usedShort = HashSet<String>(vars.size * 2)
        val specs = ArrayList<WriteVarSpec>(vars.size)
        var currentSlot = 1

        val dateFormats = listOf(
            SimpleDateFormat("dd-MMM-yyyy", Locale.US),
            SimpleDateFormat("yyyy-MM-dd", Locale.US),
            SimpleDateFormat("MM/dd/yyyy", Locale.US),
            SimpleDateFormat("yyyy/MM/dd", Locale.US)
        ).onEach { it.timeZone = TimeZone.getTimeZone("UTC"); it.isLenient = false }

        vars.forEachIndexed { idx, v ->
            val shortName = makeUniqueShortName(v.name, idx, usedShort)

            val isSpssDate = if (v.type == VariableType.DATE) {
                var anyNonEmpty = false
                var allDates = true
                for (row in dataset.cases) {
                    val cell = row[v.name]?.trim().orEmpty()
                    if (cell.isEmpty() || cell == ".") continue
                    anyNonEmpty = true
                    if (parseDateToSpssSeconds(cell, dateFormats) == null) {
                        allDates = false
                        break
                    }
                }
                anyNonEmpty && allDates
            } else false

            val isString = v.type == VariableType.STRING || (v.type == VariableType.DATE && !isSpssDate)

            val byteWidth: Int
            val slotCount: Int
            val packedFormat: Int

            if (isString) {
                var maxBytes = v.width.coerceIn(1, 255)
                for (row in dataset.cases) {
                    val cell = row[v.name] ?: continue
                    if (cell.isEmpty()) continue
                    val sz = cell.toByteArray(Charsets.UTF_8).size
                    if (sz > maxBytes) maxBytes = sz
                }
                byteWidth = maxBytes.coerceIn(1, 255)
                slotCount = (byteWidth + 7) / 8
                packedFormat = (FMT_A shl 16) or (byteWidth shl 8)
            } else {
                byteWidth = 0
                slotCount = 1
                val fmtType = when {
                    isSpssDate -> FMT_DATE
                    v.type == VariableType.COMMA -> FMT_COMMA
                    v.type == VariableType.DOT -> FMT_DOT
                    v.type == VariableType.SCIENTIFIC -> FMT_E
                    v.type == VariableType.DOLLAR -> FMT_DOLLAR
                    v.type == VariableType.RESTRICTED_NUMERIC -> FMT_N
                    else -> FMT_F
                }
                val w = v.width.coerceIn(if (isSpssDate) 11 else 1, 40)
                val d = if (isSpssDate) 0 else v.decimals.coerceIn(0, (w - 1).coerceAtLeast(0).coerceAtMost(16))
                packedFormat = (fmtType shl 16) or (w shl 8) or d
            }

            specs.add(
                WriteVarSpec(
                    variable = v,
                    shortName = shortName,
                    isString = isString,
                    isSpssDate = isSpssDate,
                    byteWidth = byteWidth,
                    slotCount = slotCount,
                    packedFormat = packedFormat,
                    oneBasedSlotIndex = currentSlot
                )
            )
            currentSlot += slotCount
        }
        return specs
    }

    private fun makeUniqueShortName(rawName: String, index: Int, used: HashSet<String>): String {
        val ascii = rawName.uppercase(Locale.US).filter { it in 'A'..'Z' || it in '0'..'9' || it == '_' }
        var base = if (ascii.isEmpty() || ascii.first() !in 'A'..'Z') {
            "V${index + 1}"
        } else {
            ascii.take(8)
        }
        var suffix = 1
        while (!used.add(base)) {
            val sfx = "_$suffix"
            base = base.take((8 - sfx.length).coerceAtLeast(1)) + sfx
            suffix++
        }
        return base
    }

    private fun prepareMissingValues(spec: WriteVarSpec): WriteMissingSpec {
        val m = spec.variable.missing
        if (m is MissingSpec.None) return WriteMissingSpec(0, emptyList())

        fun doubleBlock(d: Double): ByteArray =
            ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putDouble(d).array()

        return when (m) {
            is MissingSpec.None -> WriteMissingSpec(0, emptyList())
            is MissingSpec.Discrete -> {
                if (spec.isString) {
                    if (spec.byteWidth > 8) {
                        WriteMissingSpec(0, emptyList())
                    } else {
                        val blocks = m.values.take(3).map { encodeFixedUtf8Bytes(it, 8, 8) }
                        WriteMissingSpec(blocks.size, blocks)
                    }
                } else {
                    val blocks = m.values.mapNotNull { com.example.model.toLocalizedDoubleOrNull(it) }.take(3).map { doubleBlock(it) }
                    WriteMissingSpec(blocks.size, blocks)
                }
            }
            is MissingSpec.RangePlusDiscrete -> {
                if (spec.isString) {
                    WriteMissingSpec(0, emptyList())
                } else {
                    val disc = com.example.model.toLocalizedDoubleOrNull(m.discrete)
                    if (disc != null) {
                        WriteMissingSpec(-3, listOf(doubleBlock(m.low), doubleBlock(m.high), doubleBlock(disc)))
                    } else {
                        WriteMissingSpec(-2, listOf(doubleBlock(m.low), doubleBlock(m.high)))
                    }
                }
            }
        }
    }

    private fun encodeFixedUtf8Bytes(text: String, maxBytes: Int, paddedLength: Int): ByteArray {
        val result = ByteArray(paddedLength) { ' '.code.toByte() }
        if (text.isEmpty() || maxBytes <= 0) return result
        val utf8 = text.toByteArray(Charsets.UTF_8)
        val copyLen = safeUtf8PrefixLength(utf8, minOf(maxBytes, paddedLength))
        System.arraycopy(utf8, 0, result, 0, copyLen)
        return result
    }

    private fun truncateUtf8(text: String, maxBytes: Int): ByteArray {
        val utf8 = text.toByteArray(Charsets.UTF_8)
        if (utf8.size <= maxBytes) return utf8
        val safeLen = safeUtf8PrefixLength(utf8, maxBytes)
        return utf8.copyOfRange(0, safeLen)
    }

    private fun safeUtf8PrefixLength(utf8: ByteArray, limit: Int): Int {
        if (utf8.size <= limit) return utf8.size
        var len = limit
        // Do not cut in the middle of a multi-byte UTF-8 sequence (continuation bytes 10xxxxxx = 0x80..0xBF)
        while (len > 0 && (utf8[len].toInt() and 0xC0) == 0x80) {
            len--
        }
        return len
    }

    private fun parseDateToSpssSeconds(raw: String, formatters: List<SimpleDateFormat>): Double? {
        val clean = raw.trim()
        if (clean.isEmpty()) return null
        for (fmt in formatters) {
            val dt = runCatching { fmt.parse(clean) }.getOrNull()
            if (dt != null) {
                return (dt.time - SPSS_EPOCH_MILLIS) / 1000.0
            }
        }
        return null
    }

    // =========================================================================
    // INTERNAL HELPERS — READER
    // =========================================================================

    private data class ReadPrimaryVar(
        val oneBasedSlotIndex: Int,
        val rawType: Int,
        val printFormat: Int,
        val writeFormat: Int,
        val rawShortName: ByteArray,
        val rawLabel: ByteArray?,
        val nMissingCode: Int,
        val rawMissingBlocks: List<ByteArray>,
        var slotCount: Int = 1,
        var resolvedName: String = "",
        val valueLabels: LinkedHashMap<String, String> = linkedMapOf()
    )

    private data class ReadSlot(
        val oneBasedSlotIndex: Int,
        val isContinuation: Boolean,
        val primary: ReadPrimaryVar?
    )

    private data class RawValueLabelEntry(
        val pairs: List<Pair<ByteArray, ByteArray>>,
        val slotIndices: IntArray
    )

    private class SavBinaryReader(
        private val data: ByteArray,
        private val order: ByteOrder
    ) {
        private var pos = 0
        fun position(): Int = pos
        fun remaining(): Int = (data.size - pos).coerceAtLeast(0)
        fun skip(n: Int) {
            pos = (pos + n).coerceAtMost(data.size)
        }
        fun readByteUnsigned(): Int = if (pos < data.size) data[pos++].toInt() and 0xFF else 0
        fun readBytes(n: Int): ByteArray {
            if (n <= 0) return ByteArray(0)
            val end = (pos + n).coerceAtMost(data.size)
            val slice = data.copyOfRange(pos, end)
            pos = end
            return if (slice.size == n) slice else slice.copyOf(n)
        }
        fun readInt32(): Int {
            val b = readBytes(4)
            return ByteBuffer.wrap(b).order(order).int
        }
        fun readInt64(): Long {
            val b = readBytes(8)
            return ByteBuffer.wrap(b).order(order).long
        }
        fun readFloat64(): Double {
            val b = readBytes(8)
            return ByteBuffer.wrap(b).order(order).double
        }
    }

    private fun detectByteOrder(bytes: ByteArray): ByteOrder {
        if (bytes.size < 68) return ByteOrder.LITTLE_ENDIAN
        val leLayout = ByteBuffer.wrap(bytes, 64, 4).order(ByteOrder.LITTLE_ENDIAN).int
        if (leLayout == 2 || leLayout == 3) return ByteOrder.LITTLE_ENDIAN
        val beLayout = ByteBuffer.wrap(bytes, 64, 4).order(ByteOrder.BIG_ENDIAN).int
        if (beLayout == 2 || beLayout == 3) return ByteOrder.BIG_ENDIAN
        return ByteOrder.LITTLE_ENDIAN
    }

    private fun resolveSavCharset(
        declaredName: String?,
        codepage: Int?,
        vars: List<ReadPrimaryVar>,
        longNamesPayload: ByteArray?
    ): Charset {
        if (!declaredName.isNullOrBlank()) {
            runCatching { return Charset.forName(declaredName) }
        }
        when (codepage) {
            65001 -> return Charsets.UTF_8
            1256 -> runCatching { return Charset.forName("windows-1256") }
            1252 -> runCatching { return Charset.forName("windows-1252") }
        }
        // Heuristic: check if dictionary bytes validate cleanly as UTF-8 vs Windows-1256
        val sample = ByteArrayOutputStream().apply {
            longNamesPayload?.let { write(it) }
            vars.forEach { v ->
                v.rawLabel?.let { write(it) }
            }
        }.toByteArray()
        val validUtf8 = runCatching {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(sample))
            true
        }.getOrDefault(false)
        return if (validUtf8) Charsets.UTF_8 else runCatching { Charset.forName("windows-1256") }.getOrDefault(Charsets.UTF_8)
    }

    private fun decodeTrimmed(bytes: ByteArray, charset: Charset): String =
        String(bytes, charset).trimEnd('\u0000', ' ')

    private fun mapSpssFormatToVariableType(rawType: Int, fmtType: Int): VariableType {
        if (rawType > 0) return VariableType.STRING
        return when (fmtType) {
            FMT_COMMA -> VariableType.COMMA
            FMT_DOT -> VariableType.DOT
            FMT_E -> VariableType.SCIENTIFIC
            FMT_DOLLAR -> VariableType.DOLLAR
            FMT_N -> VariableType.RESTRICTED_NUMERIC
            FMT_DATE, 22, 23, 24, 38, 39 -> VariableType.DATE
            else -> VariableType.NUMERIC
        }
    }

    private fun parseMissingSpec(
        pVar: ReadPrimaryVar,
        varType: VariableType,
        order: ByteOrder,
        charset: Charset
    ): MissingSpec {
        if (pVar.nMissingCode == 0 || pVar.rawMissingBlocks.isEmpty()) return MissingSpec.None
        if (varType == VariableType.STRING) {
            val vals = pVar.rawMissingBlocks.mapNotNull { blk ->
                decodeTrimmed(blk, charset).takeIf { it.isNotEmpty() }
            }
            return if (vals.isEmpty()) MissingSpec.None else MissingSpec.Discrete(vals)
        }
        val nums = pVar.rawMissingBlocks.map { ByteBuffer.wrap(it).order(order).double }
        return when (pVar.nMissingCode) {
            -2 -> if (nums.size >= 2) MissingSpec.RangePlusDiscrete(nums[0], nums[1]) else MissingSpec.None
            -3 -> if (nums.size >= 3) MissingSpec.RangePlusDiscrete(nums[0], nums[1], formatCleanDouble(nums[2])) else MissingSpec.None
            1, 2, 3 -> MissingSpec.Discrete(nums.map { formatCleanDouble(it) })
            else -> MissingSpec.None
        }
    }

    private fun applySubtype21ValueLabels(
        payload: ByteArray,
        order: ByteOrder,
        charset: Charset,
        variables: List<VariableDef>
    ) {
        val byName = variables.mapIndexed { idx, v -> v.name to idx }.toMap()
        val r = SavBinaryReader(payload, order)
        while (r.remaining() >= 12) {
            val nameLen = r.readInt32().coerceIn(0, 1024)
            val name = String(r.readBytes(nameLen), charset).trim()
            r.readInt32() // varWidth
            val nLabels = r.readInt32().coerceIn(0, 100_000)
            val parsedMap = linkedMapOf<String, String>()
            repeat(nLabels) {
                if (r.remaining() < 8) return@repeat
                val valLen = r.readInt32().coerceIn(0, 65536)
                val valText = decodeTrimmed(r.readBytes(valLen), charset)
                val lblLen = r.readInt32().coerceIn(0, 65536)
                val lblText = String(r.readBytes(lblLen), charset).trimEnd('\u0000')
                parsedMap[valText] = lblText
            }
            val vIdx = byName[name]
            if (vIdx != null && parsedMap.isNotEmpty() && variables is MutableList) {
                val old = variables[vIdx]
                variables[vIdx] = old.copy(valueLabels = old.valueLabels + parsedMap)
            }
        }
    }

    private class DataBlockReader(
        private val input: InputStream,
        private val compression: Int,
        private val bias: Double,
        private val order: ByteOrder
    ) {
        private var opcodeIndex = 8
        private val opcodes = ByteArray(8)
        private var reachedEof = false

        fun nextBlock(out: ByteArray): Boolean {
            if (reachedEof) return false
            if (compression == 0) {
                return readExact(out, 8)
            }
            while (true) {
                if (opcodeIndex >= 8) {
                    if (!readExact(opcodes, 8)) {
                        reachedEof = true
                        return false
                    }
                    opcodeIndex = 0
                }
                val code = opcodes[opcodeIndex++].toInt() and 0xFF
                when (code) {
                    0 -> continue // filler zero opcode
                    252 -> {
                        reachedEof = true
                        return false
                    }
                    253 -> {
                        if (!readExact(out, 8)) {
                            reachedEof = true
                            return false
                        }
                        return true
                    }
                    254 -> {
                        out.fill(' '.code.toByte())
                        return true
                    }
                    255 -> {
                        ByteBuffer.wrap(out).order(order).putLong(SYSMIS_BITS)
                        return true
                    }
                    else -> {
                        val value = code.toDouble() - bias
                        ByteBuffer.wrap(out).order(order).putDouble(value)
                        return true
                    }
                }
            }
        }

        private fun readExact(buf: ByteArray, len: Int): Boolean {
            var read = 0
            while (read < len) {
                val n = input.read(buf, read, len - read)
                if (n < 0) return false
                read += n
            }
            return true
        }
    }

    private fun readDataCases(
        input: InputStream,
        compression: Int,
        bias: Double,
        headerOrder: ByteOrder,
        charset: Charset,
        sysmisDouble: Double,
        primaryVars: List<ReadPrimaryVar>,
        variables: List<VariableDef>,
        vlsSkipPerVar: IntArray,
        nominalCaseSize: Int,
        expectedCases: Int
    ): List<Map<String, String>> {
        val blockReader = DataBlockReader(input, compression, bias, headerOrder)
        val colIndex = CompactRowMap.buildIndex(variables.map { it.name })
        val cases = ArrayList<Map<String, String>>(expectedCases.coerceIn(16, 65536))
        val slotBuf = ByteArray(8)
        val slotBlocks = Array(nominalCaseSize.coerceAtLeast(1)) { ByteArray(8) }
        val dateOutFmt = SimpleDateFormat("dd-MMM-yyyy", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }

        while (true) {
            if (!blockReader.nextBlock(slotBlocks[0])) break
            var partial = false
            for (s in 1 until nominalCaseSize) {
                if (!blockReader.nextBlock(slotBlocks[s])) {
                    partial = true
                    break
                }
            }
            if (partial) break

            val rowValues = Array(variables.size) { "" }
            var slotPos = 0
            var varPos = 0
            var pPos = 0

            while (varPos < variables.size && pPos < primaryVars.size) {
                val extraSegs = vlsSkipPerVar[varPos]
                val totalVarsConsumed = 1 + extraSegs
                var slotsForVar = 0
                for (seg in 0 until totalVarsConsumed) {
                    slotsForVar += primaryVars.getOrNull(pPos + seg)?.slotCount?.coerceAtLeast(1) ?: 0
                }
                if (slotsForVar <= 0) slotsForVar = 1

                val vDef = variables[varPos]
                if (vDef.type == VariableType.STRING) {
                    val strBytes = ByteArray(slotsForVar * 8)
                    for (k in 0 until slotsForVar) {
                        val blkIdx = slotPos + k
                        if (blkIdx < slotBlocks.size) {
                            System.arraycopy(slotBlocks[blkIdx], 0, strBytes, k * 8, 8)
                        }
                    }
                    rowValues[varPos] = decodeTrimmed(strBytes, charset)
                } else {
                    val blk = if (slotPos < slotBlocks.size) slotBlocks[slotPos] else slotBuf
                    val bits = ByteBuffer.wrap(blk).order(headerOrder).long
                    val num = java.lang.Double.longBitsToDouble(bits)
                    val isSysMis = bits == SYSMIS_BITS ||
                        num.isNaN() ||
                        num == sysmisDouble ||
                        num <= -1.0e300
                    rowValues[varPos] = if (isSysMis) {
                        ""
                    } else if (vDef.type == VariableType.DATE) {
                        val millis = SPSS_EPOCH_MILLIS + (num * 1000.0).toLong()
                        dateOutFmt.format(java.util.Date(millis))
                    } else {
                        formatCleanDouble(num)
                    }
                }

                slotPos += slotsForVar
                pPos += totalVarsConsumed
                varPos++
            }

            cases.add(CompactRowMap(colIndex, rowValues))
            EngineCancellation.checkInterrupt(cases.size)
            if (expectedCases > 0 && cases.size >= expectedCases) break
        }
        return cases
    }

    private fun formatCleanDouble(num: Double): String {
        if (num == 0.0) return "0"
        val asLong = num.toLong()
        if (num == asLong.toDouble() && abs(num) < 1e15) {
            return asLong.toString()
        }
        return num.toString()
    }
}
