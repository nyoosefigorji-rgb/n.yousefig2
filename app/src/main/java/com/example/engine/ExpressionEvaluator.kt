package com.example.engine

import com.example.model.Dataset
import com.example.model.VariableType
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

data class SpssFunctionSpec(
    val name: String,
    val group: String,
    val template: String,
    val description: String
)

sealed class ExprValue {
    data class Num(val value: Double) : ExprValue()
    data class Str(val value: String) : ExprValue()
    data class Bool(val value: Boolean) : ExprValue()
    data object Missing : ExprValue()

    fun asDouble(): Double? = when (this) {
        is Num -> if (value.isNaN() || value.isInfinite()) null else value
        is Bool -> if (value) 1.0 else 0.0
        is Str -> com.example.model.toLocalizedDoubleOrNull(value)
        is Missing -> null
    }

    fun asBoolean(): Boolean? = when (this) {
        is Bool -> value
        is Num -> value != 0.0
        is Str -> value.equals("true", true) || com.example.model.normalizeDigits(value).trim() == "1"
        is Missing -> null
    }

    fun asDisplayString(): String = when (this) {
        is Num -> {
            val clean = com.example.model.normalizeNegativeZero(value, 4)
            if (clean % 1.0 == 0.0 && clean in -9e15..9e15) {
                clean.toLong().toString()
            } else {
                com.example.model.formatCleanDecimal(clean, 4).trimEnd('0').trimEnd('.')
            }
        }
        is Str -> value
        is Bool -> if (value) "1" else "0"
        is Missing -> ""
    }
}

object ExpressionEvaluator {

    val functionGroups: List<String> = listOf(
        "All",
        "Arithmetic",
        "Statistical",
        "Logical",
        "Date Arithmetic",
        "Current Date/Time",
        "Missing-Value",
        "String",
        "Distribution"
    )

    val builtInFunctions: List<SpssFunctionSpec> = listOf(
        // Arithmetic
        SpssFunctionSpec("ABS", "Arithmetic", "ABS(?)", "Absolute value of numeric expression."),
        SpssFunctionSpec("SQRT", "Arithmetic", "SQRT(?)", "Square root of non-negative expression."),
        SpssFunctionSpec("ROUND", "Arithmetic", "ROUND(?)", "Rounds to nearest integer."),
        SpssFunctionSpec("TRUNC", "Arithmetic", "TRUNC(?)", "Truncates fractional part toward zero."),
        SpssFunctionSpec("MOD", "Arithmetic", "MOD(?, ?)", "Remainder of dividing first argument by second."),
        SpssFunctionSpec("EXP", "Arithmetic", "EXP(?)", "Exponential e^x."),
        SpssFunctionSpec("LN", "Arithmetic", "LN(?)", "Natural logarithm (base e)."),
        SpssFunctionSpec("LG10", "Arithmetic", "LG10(?)", "Base-10 logarithm."),
        SpssFunctionSpec("SIN", "Arithmetic", "SIN(?)", "Sine of angle in radians."),
        SpssFunctionSpec("COS", "Arithmetic", "COS(?)", "Cosine of angle in radians."),
        SpssFunctionSpec("TAN", "Arithmetic", "TAN(?)", "Tangent of angle in radians."),
        SpssFunctionSpec("ARSIN", "Arithmetic", "ARSIN(?)", "Inverse sine (radians)."),
        SpssFunctionSpec("ARTAN", "Arithmetic", "ARTAN(?)", "Inverse tangent (radians)."),
        // Statistical
        SpssFunctionSpec("MEAN", "Statistical", "MEAN(?, ?)", "Arithmetic mean of valid numeric arguments."),
        SpssFunctionSpec("SUM", "Statistical", "SUM(?, ?)", "Sum of valid numeric arguments."),
        SpssFunctionSpec("MIN", "Statistical", "MIN(?, ?)", "Minimum of valid numeric arguments."),
        SpssFunctionSpec("MAX", "Statistical", "MAX(?, ?)", "Maximum of valid numeric arguments."),
        SpssFunctionSpec("SD", "Statistical", "SD(?, ?)", "Sample standard deviation across arguments."),
        SpssFunctionSpec("VARIANCE", "Statistical", "VARIANCE(?, ?)", "Sample variance across arguments."),
        SpssFunctionSpec("MEDIAN", "Statistical", "MEDIAN(?, ?)", "Median of valid numeric arguments."),
        SpssFunctionSpec("CFVAR", "Statistical", "CFVAR(?, ?)", "Coefficient of variation (SD / Mean)."),
        // Logical
        SpssFunctionSpec("ANY", "Logical", "ANY(?, ?, ?)", "Returns 1 if first value matches any subsequent value."),
        SpssFunctionSpec("RANGE", "Logical", "RANGE(?, ?, ?)", "Returns 1 if value falls inclusively between low and high."),
        // Date Arithmetic & Current Date/Time
        SpssFunctionSpec("\$TIME", "Current Date/Time", "\$TIME", "Current date and time in seconds."),
        SpssFunctionSpec("DATEDIFF", "Date Arithmetic", "DATEDIFF(?, ?, \"years\")", "Duration between two dates in years, months, weeks, or days."),
        SpssFunctionSpec("DATESUM", "Date Arithmetic", "DATESUM(?, ?, \"years\")", "Adds a duration to a date variable."),
        SpssFunctionSpec("XDATE.YEAR", "Date Arithmetic", "XDATE.YEAR(?)", "Extracts 4-digit year from a date."),
        SpssFunctionSpec("XDATE.MONTH", "Date Arithmetic", "XDATE.MONTH(?)", "Extracts month (1-12) from a date."),
        SpssFunctionSpec("XDATE.MDAY", "Date Arithmetic", "XDATE.MDAY(?)", "Extracts day of month (1-31) from a date."),
        SpssFunctionSpec("DATE.DMY", "Date Arithmetic", "DATE.DMY(?, ?, ?)", "Constructs a date from day, month, and year."),
        // Missing-Value
        SpssFunctionSpec("SYSMIS", "Missing-Value", "SYSMIS(?)", "Returns 1 if value is system-missing."),
        SpssFunctionSpec("MISSING", "Missing-Value", "MISSING(?)", "Returns 1 if value is system- or user-missing."),
        SpssFunctionSpec("NMISS", "Missing-Value", "NMISS(?, ?)", "Count of missing arguments."),
        SpssFunctionSpec("NVALID", "Missing-Value", "NVALID(?, ?)", "Count of non-missing arguments."),
        // String
        SpssFunctionSpec("UPCASE", "String", "UPCASE(?)", "Converts string to uppercase."),
        SpssFunctionSpec("LOWER", "String", "LOWER(?)", "Converts string to lowercase."),
        SpssFunctionSpec("LENGTH", "String", "LENGTH(?)", "Number of characters in string."),
        SpssFunctionSpec("LTRIM", "String", "LTRIM(?)", "Removes leading spaces."),
        SpssFunctionSpec("RTRIM", "String", "RTRIM(?)", "Removes trailing spaces."),
        SpssFunctionSpec("CONCAT", "String", "CONCAT(?, ?)", "Concatenates strings."),
        SpssFunctionSpec("SUBSTR", "String", "SUBSTR(?, ?, ?)", "Extracts substring (1-based start, length)."),
        // Distribution
        SpssFunctionSpec("NORMAL", "Distribution", "NORMAL(?)", "Normal deviate with mean 0 and specified SD."),
        SpssFunctionSpec("UNIFORM", "Distribution", "UNIFORM(?)", "Uniform pseudo-random number in [0, max)."),
        SpssFunctionSpec("RV.UNIFORM", "Distribution", "RV.UNIFORM(?, ?)", "Uniform random variate on [min, max)."),
        SpssFunctionSpec("RV.NORMAL", "Distribution", "RV.NORMAL(?, ?)", "Normal random variate with mean and SD."),
        SpssFunctionSpec("RV.BINOM", "Distribution", "RV.BINOM(?, ?)", "Binomial random variate (n trials, probability p)."),
        SpssFunctionSpec("RV.POISSON", "Distribution", "RV.POISSON(?)", "Poisson random variate with mean lambda."),
        SpssFunctionSpec("CDF.NORMAL", "Distribution", "CDF.NORMAL(?, ?, ?)", "Cumulative normal probability (x, mean, sd)."),
        SpssFunctionSpec("IDF.NORMAL", "Distribution", "IDF.NORMAL(?, ?, ?)", "Inverse normal CDF quantile (p, mean, sd).")
    )

    interface CompiledExpression {
        fun evaluate(row: Map<String, String>, rowIndex: Int = 0): ExprValue
    }

    private class CompiledExpressionImpl(
        private val tokens: List<Tok>,
        private val varMap: Map<String, com.example.model.VariableDef>,
        private val rng: kotlin.random.Random
    ) : CompiledExpression {
        override fun evaluate(row: Map<String, String>, rowIndex: Int): ExprValue {
            if (tokens.isEmpty()) return ExprValue.Missing
            val parser = Parser(tokens, row, varMap, rowIndex, rng)
            return runCatching { parser.parseOr() }.getOrElse { ExprValue.Missing }
        }
    }

    fun compile(expression: String, dataset: Dataset): CompiledExpression {
        val rng = SpssRandomState.createRandom()
        if (expression.isBlank()) return CompiledExpressionImpl(emptyList(), emptyMap(), rng)
        val varMap = HashMap<String, com.example.model.VariableDef>(dataset.variables.size * 2)
        for (v in dataset.variables) {
            varMap[v.name.uppercase(Locale.US)] = v
        }
        return CompiledExpressionImpl(tokenize(expression), varMap, rng)
    }

    fun evaluate(expression: String, row: Map<String, String>, dataset: Dataset, rowIndex: Int = 0): ExprValue {
        if (expression.isBlank()) return ExprValue.Missing
        return compile(expression, dataset).evaluate(row, rowIndex)
    }

    private sealed class Tok {
        data class Num(val v: Double) : Tok()
        data class Str(val v: String) : Tok()
        data class Ident(val name: String) : Tok()
        data class Op(val op: String) : Tok()
        data object LParen : Tok()
        data object RParen : Tok()
        data object Comma : Tok()
    }

    private fun tokenize(input: String): List<Tok> {
        val out = mutableListOf<Tok>()
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            when {
                ch.isWhitespace() -> i++
                ch == '(' -> { out.add(Tok.LParen); i++ }
                ch == ')' -> { out.add(Tok.RParen); i++ }
                ch == ',' -> { out.add(Tok.Comma); i++ }
                ch == '"' || ch == '\'' -> {
                    val quote = ch
                    i++
                    val sb = StringBuilder()
                    while (i < input.length && input[i] != quote) {
                        sb.append(input[i])
                        i++
                    }
                    if (i < input.length) i++
                    out.add(Tok.Str(sb.toString()))
                }
                ch.isDigit() || ((ch == '.' || ch == '٫') && i + 1 < input.length && input[i + 1].isDigit()) -> {
                    val start = i
                    while (i < input.length && (input[i].isDigit() || input[i] == '.' || input[i] == '٫')) i++
                    out.add(Tok.Num(com.example.model.toLocalizedDoubleOrNull(input.substring(start, i)) ?: 0.0))
                }
                ch.isLetter() || ch == '$' || ch == '_' -> {
                    val start = i
                    while (i < input.length && (input[i].isLetterOrDigit() || input[i] == '_' || input[i] == '.' || input[i] == '$')) i++
                    val word = input.substring(start, i)
                    when (word.uppercase(Locale.US)) {
                        "AND" -> out.add(Tok.Op("&"))
                        "OR" -> out.add(Tok.Op("|"))
                        "NOT" -> out.add(Tok.Op("~"))
                        "EQ" -> out.add(Tok.Op("="))
                        "NE" -> out.add(Tok.Op("~="))
                        "LT" -> out.add(Tok.Op("<"))
                        "LE" -> out.add(Tok.Op("<="))
                        "GT" -> out.add(Tok.Op(">"))
                        "GE" -> out.add(Tok.Op(">="))
                        else -> out.add(Tok.Ident(word))
                    }
                }
                else -> {
                    val two = if (i + 1 < input.length) input.substring(i, i + 2) else ""
                    if (two in listOf("**", "<=", ">=", "~=", "!=", "<>", "==")) {
                        out.add(Tok.Op(two))
                        i += 2
                    } else if (ch == '\u2212' || ch == '\uFE63' || ch == '\uFF0D') {
                        out.add(Tok.Op("-"))
                        i++
                    } else if (ch in listOf('+', '-', '*', '/', '=', '<', '>', '&', '|', '~')) {
                        out.add(Tok.Op(ch.toString()))
                        i++
                    } else {
                        i++
                    }
                }
            }
        }
        return out
    }

    private class Parser(
        private val tokens: List<Tok>,
        private val row: Map<String, String>,
        private val varMap: Map<String, com.example.model.VariableDef>,
        private val rowIndex: Int,
        private val rng: kotlin.random.Random
    ) {
        private var pos = 0
        private fun peek(): Tok? = tokens.getOrNull(pos)
        private fun next(): Tok? = tokens.getOrNull(pos++)

        fun parseOr(): ExprValue {
            var left = parseAnd()
            while ((peek() as? Tok.Op)?.op == "|") {
                next()
                val right = parseAnd()
                val lb = left.asBoolean()
                val rb = right.asBoolean()
                left = when {
                    lb == true || rb == true -> ExprValue.Bool(true)
                    lb == false && rb == false -> ExprValue.Bool(false)
                    else -> ExprValue.Missing
                }
            }
            return left
        }

        private fun parseAnd(): ExprValue {
            var left = parseRel()
            while ((peek() as? Tok.Op)?.op == "&") {
                next()
                val right = parseRel()
                val lb = left.asBoolean()
                val rb = right.asBoolean()
                left = when {
                    lb == false || rb == false -> ExprValue.Bool(false)
                    lb == true && rb == true -> ExprValue.Bool(true)
                    else -> ExprValue.Missing
                }
            }
            return left
        }

        private fun parseRel(): ExprValue {
            var left = parseAdd()
            val op = (peek() as? Tok.Op)?.op
            if (op in listOf("=", "==", "~=", "!=", "<>", "<", "<=", ">", ">=")) {
                next()
                val right = parseAdd()
                left = evalComparison(op!!, left, right)
            }
            return left
        }

        private fun parseAdd(): ExprValue {
            var left = parseMul()
            while (true) {
                val op = (peek() as? Tok.Op)?.op
                if (op == "+" || op == "-") {
                    next()
                    val right = parseMul()
                    val l = left.asDouble()
                    val r = right.asDouble()
                    left = if (l == null || r == null) ExprValue.Missing
                    else ExprValue.Num(if (op == "+") l + r else l - r)
                } else break
            }
            return left
        }

        private fun parseMul(): ExprValue {
            var left = parsePow()
            while (true) {
                val op = (peek() as? Tok.Op)?.op
                if (op == "*" || op == "/") {
                    next()
                    val right = parsePow()
                    val l = left.asDouble()
                    val r = right.asDouble()
                    left = if (l == null || r == null || (op == "/" && r == 0.0)) ExprValue.Missing
                    else ExprValue.Num(if (op == "*") l * r else l / r)
                } else break
            }
            return left
        }

        private fun parsePow(): ExprValue {
            var left = parseUnary()
            while ((peek() as? Tok.Op)?.op == "**") {
                next()
                val right = parseUnary()
                val l = left.asDouble()
                val r = right.asDouble()
                left = if (l == null || r == null) ExprValue.Missing else ExprValue.Num(l.pow(r))
            }
            return left
        }

        private fun parseUnary(): ExprValue {
            val op = (peek() as? Tok.Op)?.op
            if (op == "-") {
                next()
                val v = parseUnary().asDouble() ?: return ExprValue.Missing
                return ExprValue.Num(-v)
            }
            if (op == "+") {
                next()
                return parseUnary()
            }
            if (op == "~") {
                next()
                val b = parseUnary().asBoolean() ?: return ExprValue.Missing
                return ExprValue.Bool(!b)
            }
            return parsePrimary()
        }

        private fun parsePrimary(): ExprValue {
            return when (val t = next()) {
                is Tok.Num -> ExprValue.Num(t.v)
                is Tok.Str -> ExprValue.Str(t.v)
                is Tok.LParen -> {
                    val inner = parseOr()
                    if (peek() is Tok.RParen) next()
                    inner
                }
                is Tok.Ident -> {
                    if (peek() is Tok.LParen) {
                        next()
                        val args = mutableListOf<ExprValue>()
                        val rawArgNames = mutableListOf<String>()
                        if (peek() !is Tok.RParen) {
                            while (true) {
                                val startTok = peek()
                                if (startTok is Tok.Ident) rawArgNames.add(startTok.name) else rawArgNames.add("")
                                args.add(parseOr())
                                if (peek() is Tok.Comma) next() else break
                            }
                        }
                        if (peek() is Tok.RParen) next()
                        evalFunction(t.name.uppercase(Locale.US), args, rawArgNames)
                    } else {
                        resolveIdentifier(t.name)
                    }
                }
                else -> ExprValue.Missing
            }
        }

        private fun resolveIdentifier(name: String): ExprValue {
            val upper = name.uppercase(Locale.US)
            if (upper == "\$TIME") {
                return ExprValue.Num(System.currentTimeMillis() / 1000.0)
            }
            if (upper == "\$CASENUM") {
                return ExprValue.Num((rowIndex + 1).toDouble())
            }
            if (upper == "\$SYSMIS") {
                return ExprValue.Missing
            }
            val varDef = varMap[upper]
            val raw = if (varDef != null) row[varDef.name] else (row[name] ?: row.entries.firstOrNull { it.key.equals(name, true) }?.value)
            if (varDef != null && varDef.isMissingValue(raw)) return ExprValue.Missing
            if (raw == null) return ExprValue.Missing
            return if (varDef?.type == VariableType.STRING) {
                ExprValue.Str(raw)
            } else if (varDef?.type == VariableType.DATE) {
                val millis = parseSpssDateMillis(raw)
                if (millis != null) ExprValue.Num(millis / 1000.0) else ExprValue.Str(raw)
            } else {
                com.example.model.toLocalizedDoubleOrNull(raw)?.let { ExprValue.Num(it) } ?: ExprValue.Str(raw)
            }
        }

        private fun evalComparison(op: String, l: ExprValue, r: ExprValue): ExprValue {
            if (l is ExprValue.Missing || r is ExprValue.Missing) return ExprValue.Missing
            val ld = l.asDouble()
            val rd = r.asDouble()
            val res = if (ld != null && rd != null) {
                when (op) {
                    "=", "==" -> ld == rd
                    "~=", "!=", "<>" -> ld != rd
                    "<" -> ld < rd
                    "<=" -> ld <= rd
                    ">" -> ld > rd
                    ">=" -> ld >= rd
                    else -> false
                }
            } else {
                val ls = l.asDisplayString()
                val rs = r.asDisplayString()
                when (op) {
                    "=", "==" -> ls == rs
                    "~=", "!=", "<>" -> ls != rs
                    "<" -> ls < rs
                    "<=" -> ls <= rs
                    ">" -> ls > rs
                    ">=" -> ls >= rs
                    else -> false
                }
            }
            return ExprValue.Bool(res)
        }

        private fun evalFunction(fn: String, args: List<ExprValue>, rawArgNames: List<String>): ExprValue {
            val nums = args.mapNotNull { it.asDouble() }
            return when (fn) {
                "ABS" -> args.firstOrNull()?.asDouble()?.let { ExprValue.Num(abs(it)) } ?: ExprValue.Missing
                "SQRT" -> args.firstOrNull()?.asDouble()?.takeIf { it >= 0 }?.let { ExprValue.Num(sqrt(it)) } ?: ExprValue.Missing
                "ROUND" -> args.firstOrNull()?.asDouble()?.let { ExprValue.Num(round(it)) } ?: ExprValue.Missing
                "TRUNC" -> args.firstOrNull()?.asDouble()?.let { ExprValue.Num(if (it >= 0) floor(it) else ceil(it)) } ?: ExprValue.Missing
                "MOD" -> {
                    val a = args.getOrNull(0)?.asDouble()
                    val b = args.getOrNull(1)?.asDouble()
                    if (a != null && b != null && b != 0.0) ExprValue.Num(a % b) else ExprValue.Missing
                }
                "EXP" -> args.firstOrNull()?.asDouble()?.let { ExprValue.Num(exp(it)) } ?: ExprValue.Missing
                "LN" -> args.firstOrNull()?.asDouble()?.takeIf { it > 0 }?.let { ExprValue.Num(ln(it)) } ?: ExprValue.Missing
                "LG10" -> args.firstOrNull()?.asDouble()?.takeIf { it > 0 }?.let { ExprValue.Num(log10(it)) } ?: ExprValue.Missing
                "SIN" -> args.firstOrNull()?.asDouble()?.let { ExprValue.Num(sin(it)) } ?: ExprValue.Missing
                "COS" -> args.firstOrNull()?.asDouble()?.let { ExprValue.Num(cos(it)) } ?: ExprValue.Missing
                "TAN" -> args.firstOrNull()?.asDouble()?.let { ExprValue.Num(tan(it)) } ?: ExprValue.Missing
                "ARSIN" -> args.firstOrNull()?.asDouble()?.takeIf { it in -1.0..1.0 }?.let { ExprValue.Num(asin(it)) } ?: ExprValue.Missing
                "ARTAN" -> args.firstOrNull()?.asDouble()?.let { ExprValue.Num(atan(it)) } ?: ExprValue.Missing
                "MEAN" -> if (nums.isNotEmpty()) ExprValue.Num(nums.average()) else ExprValue.Missing
                "SUM" -> if (nums.isNotEmpty()) ExprValue.Num(nums.sum()) else ExprValue.Missing
                "MIN" -> nums.minOrNull()?.let { ExprValue.Num(it) } ?: ExprValue.Missing
                "MAX" -> nums.maxOrNull()?.let { ExprValue.Num(it) } ?: ExprValue.Missing
                "SD" -> if (nums.size >= 2) {
                    val m = nums.average()
                    ExprValue.Num(sqrt(nums.sumOf { (it - m).pow(2) } / (nums.size - 1)))
                } else ExprValue.Missing
                "VARIANCE" -> if (nums.size >= 2) {
                    val m = nums.average()
                    ExprValue.Num(nums.sumOf { (it - m).pow(2) } / (nums.size - 1))
                } else ExprValue.Missing
                "MEDIAN" -> if (nums.isNotEmpty()) {
                    val sorted = nums.sorted()
                    val mid = sorted.size / 2
                    val med = if (sorted.size % 2 == 0) (sorted[mid - 1] + sorted[mid]) / 2.0 else sorted[mid]
                    ExprValue.Num(med)
                } else ExprValue.Missing
                "CFVAR" -> if (nums.size >= 2) {
                    val m = nums.average()
                    val sd = sqrt(nums.sumOf { (it - m).pow(2) } / (nums.size - 1))
                    if (m != 0.0) ExprValue.Num(sd / m) else ExprValue.Missing
                } else ExprValue.Missing
                "ANY" -> {
                    val target = args.firstOrNull() ?: return ExprValue.Missing
                    if (target is ExprValue.Missing) return ExprValue.Missing
                    ExprValue.Bool(args.drop(1).any { evalComparison("=", target, it).asBoolean() == true })
                }
                "RANGE" -> {
                    val v = args.getOrNull(0)?.asDouble()
                    val low = args.getOrNull(1)?.asDouble()
                    val high = args.getOrNull(2)?.asDouble()
                    if (v != null && low != null && high != null) ExprValue.Bool(v in low..high) else ExprValue.Missing
                }
                "SYSMIS" -> {
                    val rawName = rawArgNames.firstOrNull().orEmpty()
                    val rawVal = row[rawName]
                    ExprValue.Bool(rawVal.isNullOrBlank() || args.firstOrNull() is ExprValue.Missing)
                }
                "MISSING" -> ExprValue.Bool(args.firstOrNull() is ExprValue.Missing)
                "NMISS" -> ExprValue.Num(args.count { it is ExprValue.Missing }.toDouble())
                "NVALID" -> ExprValue.Num(args.count { it !is ExprValue.Missing }.toDouble())
                "UPCASE" -> ExprValue.Str((args.firstOrNull()?.asDisplayString() ?: "").uppercase(Locale.US))
                "LOWER" -> ExprValue.Str((args.firstOrNull()?.asDisplayString() ?: "").lowercase(Locale.US))
                "LENGTH" -> ExprValue.Num((args.firstOrNull()?.asDisplayString() ?: "").length.toDouble())
                "LTRIM" -> ExprValue.Str((args.firstOrNull()?.asDisplayString() ?: "").trimStart())
                "RTRIM" -> ExprValue.Str((args.firstOrNull()?.asDisplayString() ?: "").trimEnd())
                "CONCAT" -> ExprValue.Str(args.joinToString("") { it.asDisplayString() })
                "SUBSTR" -> {
                    val s = args.getOrNull(0)?.asDisplayString() ?: ""
                    val start = (args.getOrNull(1)?.asDouble()?.toInt() ?: 1).coerceAtLeast(1) - 1
                    val len = args.getOrNull(2)?.asDouble()?.toInt()
                    if (start >= s.length) ExprValue.Str("")
                    else if (len != null) ExprValue.Str(s.substring(start, (start + len).coerceAtMost(s.length)))
                    else ExprValue.Str(s.substring(start))
                }
                "DATEDIFF" -> {
                    val d1 = args.getOrNull(0)?.asDouble()
                    val d2 = args.getOrNull(1)?.asDouble()
                    val unit = args.getOrNull(2)?.asDisplayString()?.lowercase(Locale.US) ?: "days"
                    if (d1 != null && d2 != null) {
                        val diffSec = d1 - d2
                        val res = when {
                            unit.startsWith("year") -> diffSec / (365.25 * 86400.0)
                            unit.startsWith("month") -> diffSec / (30.4375 * 86400.0)
                            unit.startsWith("week") -> diffSec / (7.0 * 86400.0)
                            unit.startsWith("hour") -> diffSec / 3600.0
                            else -> diffSec / 86400.0
                        }
                        ExprValue.Num(res)
                    } else ExprValue.Missing
                }
                "DATESUM" -> {
                    val d1 = args.getOrNull(0)?.asDouble()
                    val amt = args.getOrNull(1)?.asDouble()
                    val unit = args.getOrNull(2)?.asDisplayString()?.lowercase(Locale.US) ?: "days"
                    if (d1 != null && amt != null) {
                        val mult = when {
                            unit.startsWith("year") -> 365.25 * 86400.0
                            unit.startsWith("month") -> 30.4375 * 86400.0
                            unit.startsWith("week") -> 7.0 * 86400.0
                            unit.startsWith("hour") -> 3600.0
                            else -> 86400.0
                        }
                        ExprValue.Num(d1 + amt * mult)
                    } else ExprValue.Missing
                }
                "XDATE.YEAR", "XDATE.MONTH", "XDATE.MDAY" -> {
                    val sec = args.firstOrNull()?.asDouble() ?: return ExprValue.Missing
                    val cal = Calendar.getInstance().apply { timeInMillis = (sec * 1000.0).toLong() }
                    when (fn) {
                        "XDATE.YEAR" -> ExprValue.Num(cal.get(Calendar.YEAR).toDouble())
                        "XDATE.MONTH" -> ExprValue.Num((cal.get(Calendar.MONTH) + 1).toDouble())
                        else -> ExprValue.Num(cal.get(Calendar.DAY_OF_MONTH).toDouble())
                    }
                }
                "DATE.DMY" -> {
                    val d = args.getOrNull(0)?.asDouble()?.toInt() ?: return ExprValue.Missing
                    val m = args.getOrNull(1)?.asDouble()?.toInt() ?: return ExprValue.Missing
                    val y = args.getOrNull(2)?.asDouble()?.toInt() ?: return ExprValue.Missing
                    val cal = Calendar.getInstance().apply { set(y, m - 1, d, 0, 0, 0) }
                    ExprValue.Num(cal.timeInMillis / 1000.0)
                }
                "UNIFORM" -> {
                    val max = args.firstOrNull()?.asDouble() ?: 1.0
                    ExprValue.Num(rng.nextDouble() * max)
                }
                "NORMAL" -> {
                    val sd = args.firstOrNull()?.asDouble() ?: 1.0
                    val u1 = rng.nextDouble().coerceAtLeast(1e-12)
                    val u2 = rng.nextDouble()
                    val z = sqrt(-2.0 * ln(u1)) * cos(2.0 * PI * u2)
                    ExprValue.Num(z * sd)
                }
                "RV.UNIFORM" -> {
                    val min = args.getOrNull(0)?.asDouble() ?: return ExprValue.Missing
                    val max = args.getOrNull(1)?.asDouble() ?: return ExprValue.Missing
                    ExprValue.Num(min + rng.nextDouble() * (max - min))
                }
                "RV.NORMAL" -> {
                    val mean = args.getOrNull(0)?.asDouble() ?: return ExprValue.Missing
                    val sd = args.getOrNull(1)?.asDouble()?.takeIf { it >= 0.0 } ?: return ExprValue.Missing
                    val u1 = rng.nextDouble().coerceAtLeast(1e-12)
                    val u2 = rng.nextDouble()
                    val z = sqrt(-2.0 * ln(u1)) * cos(2.0 * PI * u2)
                    ExprValue.Num(mean + z * sd)
                }
                "RV.BINOM" -> {
                    val nTrials = args.getOrNull(0)?.asDouble()?.toInt() ?: return ExprValue.Missing
                    val p = args.getOrNull(1)?.asDouble() ?: return ExprValue.Missing
                    if (nTrials < 0 || p !in 0.0..1.0) return ExprValue.Missing
                    var successes = 0
                    val capped = nTrials.coerceAtMost(100_000)
                    for (t in 0 until capped) {
                        if (rng.nextDouble() < p) successes++
                    }
                    ExprValue.Num(successes.toDouble())
                }
                "RV.POISSON" -> {
                    val lambda = args.getOrNull(0)?.asDouble() ?: return ExprValue.Missing
                    if (lambda < 0.0) return ExprValue.Missing
                    val kVal = if (lambda <= 30.0) {
                        val lBound = exp(-lambda)
                        var k = 0
                        var pProd = 1.0
                        do {
                            k++
                            pProd *= rng.nextDouble()
                        } while (pProd > lBound && k < 10_000)
                        k - 1
                    } else {
                        val u1 = rng.nextDouble().coerceAtLeast(1e-12)
                        val u2 = rng.nextDouble()
                        val z = sqrt(-2.0 * ln(u1)) * cos(2.0 * PI * u2)
                        round(lambda + sqrt(lambda) * z).toInt().coerceAtLeast(0)
                    }
                    ExprValue.Num(kVal.toDouble())
                }
                "CDF.NORMAL" -> {
                    val x = args.getOrNull(0)?.asDouble() ?: return ExprValue.Missing
                    val mean = args.getOrNull(1)?.asDouble() ?: 0.0
                    val sd = args.getOrNull(2)?.asDouble()?.takeIf { it > 0 } ?: 1.0
                    val z = (x - mean) / sd
                    ExprValue.Num(0.5 * (1.0 + erfApprox(z / sqrt(2.0))))
                }
                "IDF.NORMAL" -> {
                    val p = args.getOrNull(0)?.asDouble() ?: return ExprValue.Missing
                    val mean = args.getOrNull(1)?.asDouble() ?: 0.0
                    val sd = args.getOrNull(2)?.asDouble()?.takeIf { it > 0.0 } ?: return ExprValue.Missing
                    if (p <= 0.0 || p >= 1.0) return ExprValue.Missing
                    val z = ProbabilityDistributions.normalInv(p)
                    ExprValue.Num(mean + z * sd)
                }
                else -> ExprValue.Missing
            }
        }

        private fun erfApprox(x: Double): Double {
            val sign = if (x < 0) -1 else 1
            val ax = abs(x)
            val t = 1.0 / (1.0 + 0.3275911 * ax)
            val y = 1.0 - (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t * exp(-ax * ax)
            return sign * y
        }
    }

    private val threadDateFormats = object : ThreadLocal<List<SimpleDateFormat>>() {
        override fun initialValue(): List<SimpleDateFormat> = listOf(
            SimpleDateFormat("dd-MMM-yyyy", Locale.US),
            SimpleDateFormat("yyyy-MM-dd", Locale.US),
            SimpleDateFormat("MM/dd/yyyy", Locale.US),
            SimpleDateFormat("dd/MM/yyyy", Locale.US),
            SimpleDateFormat("dd.MM.yyyy", Locale.US)
        )
    }

    private val threadSpssOutFormat = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("dd-MMM-yyyy", Locale.US)
    }

    fun parseSpssDateMillis(raw: String): Long? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val formats = threadDateFormats.get()!!
        for (fmt in formats) {
            runCatching { return fmt.parse(trimmed)?.time }
        }
        return null
    }

    fun formatSpssDate(millis: Long): String =
        threadSpssOutFormat.get()!!.format(Date(millis))
}
