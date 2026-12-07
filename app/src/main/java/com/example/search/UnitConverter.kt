package com.example.search

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

data class ConversionResult(
    val category: String,
    val expressionLabel: String,
    val formattedValue: String,
    val copyValue: String,
    val detailHint: String? = null
)

/**
 * Pure, bounded, offline Spotlight converter for daily on-phone queries.
 * Supports:
 * - Units: length, weight, temperature, volume, storage/data, speed, time
 *   e.g. "5 km to mi", "180 cm in ft", "70 kg to lb", "98.6 f to c", "2.5 gb to mb"
 * - Percentages: "15% of 1200"
 * - Tips: "tip 15% on 850" or "tip 15 on 850"
 * - Bill split: "split 1200 by 4" or "split 1200 / 4"
 */
object UnitConverter {
    private const val MAX_QUERY_LEN = 64

    private val UNIT_REGEX = Regex(
        """^(-?\d+(?:\.\d+)?)\s*([a-zA-Z°/]+)\s+(?:to|in|as|->|=)\s+([a-zA-Z°/]+)$""",
        RegexOption.IGNORE_CASE
    )
    private val PERCENT_REGEX = Regex(
        """^(-?\d+(?:\.\d+)?)\s*%\s+of\s+(-?\d+(?:\.\d+)?)$""",
        RegexOption.IGNORE_CASE
    )
    private val TIP_REGEX = Regex(
        """^tip\s+(\d+(?:\.\d+)?)\s*%?\s+(?:on|of|for)\s+(\d+(?:\.\d+)?)$""",
        RegexOption.IGNORE_CASE
    )
    private val SPLIT_REGEX = Regex(
        """^split\s+(\d+(?:\.\d+)?)\s+(?:by|between|among|/)\s+(\d+)$""",
        RegexOption.IGNORE_CASE
    )

    private enum class Category(val title: String) {
        LENGTH("Length"),
        WEIGHT("Weight"),
        VOLUME("Volume"),
        DATA("Storage"),
        SPEED("Speed"),
        TIME("Time")
    }

    private data class LinearUnit(
        val category: Category,
        val displaySymbol: String,
        val toBaseFactor: Double
    )

    private val LINEAR_UNITS: Map<String, LinearUnit> = buildMap {
        fun add(unit: LinearUnit, vararg aliases: String) {
            aliases.forEach { put(it.lowercase(Locale.US), unit) }
        }
        // Length (base: meter)
        add(LinearUnit(Category.LENGTH, "mm", 0.001), "mm", "millimeter", "millimeters", "millimetre", "millimetres")
        add(LinearUnit(Category.LENGTH, "cm", 0.01), "cm", "centimeter", "centimeters", "centimetre", "centimetres")
        add(LinearUnit(Category.LENGTH, "m", 1.0), "m", "meter", "meters", "metre", "metres")
        add(LinearUnit(Category.LENGTH, "km", 1000.0), "km", "kilometer", "kilometers", "kilometre", "kilometres")
        add(LinearUnit(Category.LENGTH, "in", 0.0254), "in", "inch", "inches")
        add(LinearUnit(Category.LENGTH, "ft", 0.3048), "ft", "foot", "feet")
        add(LinearUnit(Category.LENGTH, "yd", 0.9144), "yd", "yard", "yards")
        add(LinearUnit(Category.LENGTH, "mi", 1609.344), "mi", "mile", "miles")

        // Weight / Mass (base: gram)
        add(LinearUnit(Category.WEIGHT, "mg", 0.001), "mg", "milligram", "milligrams")
        add(LinearUnit(Category.WEIGHT, "g", 1.0), "g", "gram", "grams")
        add(LinearUnit(Category.WEIGHT, "kg", 1000.0), "kg", "kilogram", "kilograms", "kilo", "kilos")
        add(LinearUnit(Category.WEIGHT, "oz", 28.349523125), "oz", "ounce", "ounces")
        add(LinearUnit(Category.WEIGHT, "lb", 453.59237), "lb", "lbs", "pound", "pounds")

        // Volume (base: milliliter)
        add(LinearUnit(Category.VOLUME, "ml", 1.0), "ml", "milliliter", "milliliters", "millilitre", "millilitres")
        add(LinearUnit(Category.VOLUME, "L", 1000.0), "l", "liter", "liters", "litre", "litres")
        add(LinearUnit(Category.VOLUME, "tsp", 4.92892159375), "tsp", "teaspoon", "teaspoons")
        add(LinearUnit(Category.VOLUME, "tbsp", 14.78676478125), "tbsp", "tablespoon", "tablespoons")
        add(LinearUnit(Category.VOLUME, "fl oz", 29.5735295625), "floz")
        add(LinearUnit(Category.VOLUME, "cup", 236.5882365), "cup", "cups")
        add(LinearUnit(Category.VOLUME, "gal", 3785.411784), "gal", "gallon", "gallons")

        // Digital storage (base: megabyte, binary 1024 convention for phone storage clarity)
        add(LinearUnit(Category.DATA, "B", 1.0 / (1024.0 * 1024.0)), "b", "byte", "bytes")
        add(LinearUnit(Category.DATA, "KB", 1.0 / 1024.0), "kb", "kilobyte", "kilobytes")
        add(LinearUnit(Category.DATA, "MB", 1.0), "mb", "megabyte", "megabytes")
        add(LinearUnit(Category.DATA, "GB", 1024.0), "gb", "gigabyte", "gigabytes")
        add(LinearUnit(Category.DATA, "TB", 1024.0 * 1024.0), "tb", "terabyte", "terabytes")

        // Speed (base: m/s)
        add(LinearUnit(Category.SPEED, "m/s", 1.0), "m/s", "mps")
        add(LinearUnit(Category.SPEED, "km/h", 1.0 / 3.6), "km/h", "kmh", "kph")
        add(LinearUnit(Category.SPEED, "mph", 0.44704), "mph")
        add(LinearUnit(Category.SPEED, "kt", 0.514444), "kt", "knot", "knots")

        // Time (base: second)
        add(LinearUnit(Category.TIME, "s", 1.0), "s", "sec", "secs", "second", "seconds")
        add(LinearUnit(Category.TIME, "min", 60.0), "min", "mins", "minute", "minutes")
        add(LinearUnit(Category.TIME, "hr", 3600.0), "h", "hr", "hrs", "hour", "hours")
        add(LinearUnit(Category.TIME, "day", 86400.0), "d", "day", "days")
        add(LinearUnit(Category.TIME, "wk", 604800.0), "w", "wk", "wks", "week", "weeks")
    }

    fun evaluate(rawQuery: String): ConversionResult? {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_QUERY_LEN) return null

        PERCENT_REGEX.matchEntire(trimmed)?.let { m ->
            val pct = m.groupValues[1].toDoubleOrNull() ?: return null
            val base = m.groupValues[2].toDoubleOrNull() ?: return null
            val result = (pct / 100.0) * base
            val formatted = formatNumber(result) ?: return null
            return ConversionResult(
                category = "Percentage",
                expressionLabel = "${formatNumber(pct) ?: pct}% of ${formatNumber(base) ?: base}",
                formattedValue = formatted,
                copyValue = formatted
            )
        }

        TIP_REGEX.matchEntire(trimmed)?.let { m ->
            val pct = m.groupValues[1].toDoubleOrNull() ?: return null
            val bill = m.groupValues[2].toDoubleOrNull() ?: return null
            if (pct > 200.0) return null
            val tip = (pct / 100.0) * bill
            val total = bill + tip
            val tipStr = formatNumber(tip, maxDecimals = 2) ?: return null
            val totalStr = formatNumber(total, maxDecimals = 2) ?: return null
            return ConversionResult(
                category = "Tip",
                expressionLabel = "${formatNumber(pct) ?: pct}% tip on ${formatNumber(bill, 2) ?: bill}",
                formattedValue = "$tipStr tip",
                copyValue = totalStr,
                detailHint = "Total $totalStr"
            )
        }

        SPLIT_REGEX.matchEntire(trimmed)?.let { m ->
            val total = m.groupValues[1].toDoubleOrNull() ?: return null
            val people = m.groupValues[2].toIntOrNull() ?: return null
            if (people <= 0 || people > 1000) return null
            val each = total / people
            val eachStr = formatNumber(each, maxDecimals = 2) ?: return null
            return ConversionResult(
                category = "Bill Split",
                expressionLabel = "${formatNumber(total, 2) ?: total} ÷ $people",
                formattedValue = "$eachStr each",
                copyValue = eachStr,
                detailHint = "$people ways"
            )
        }

        UNIT_REGEX.matchEntire(trimmed)?.let { m ->
            val inputVal = m.groupValues[1].toDoubleOrNull() ?: return null
            val fromRaw = m.groupValues[2].lowercase(Locale.US).removePrefix("°")
            val toRaw = m.groupValues[3].lowercase(Locale.US).removePrefix("°")
            if (fromRaw == toRaw) return null

            evaluateTemperature(inputVal, fromRaw, toRaw)?.let { return it }

            val fromUnit = LINEAR_UNITS[fromRaw] ?: return null
            val toUnit = LINEAR_UNITS[toRaw] ?: return null
            if (fromUnit.category != toUnit.category) return null
            val converted = (inputVal * fromUnit.toBaseFactor) / toUnit.toBaseFactor
            val numStr = formatNumber(converted) ?: return null
            val inStr = formatNumber(inputVal) ?: m.groupValues[1]
            return ConversionResult(
                category = fromUnit.category.title,
                expressionLabel = "$inStr ${fromUnit.displaySymbol}",
                formattedValue = "$numStr ${toUnit.displaySymbol}",
                copyValue = numStr
            )
        }

        return null
    }

    private fun normalizeTemp(token: String): String? = when (token) {
        "c", "celsius", "centigrade" -> "c"
        "f", "fahrenheit" -> "f"
        "k", "kelvin" -> "k"
        else -> null
    }

    private fun tempSymbol(norm: String): String = when (norm) {
        "c" -> "°C"
        "f" -> "°F"
        else -> "K"
    }

    private fun evaluateTemperature(value: Double, fromRaw: String, toRaw: String): ConversionResult? {
        val from = normalizeTemp(fromRaw) ?: return null
        val to = normalizeTemp(toRaw) ?: return null
        if (from == to) return null
        val celsius = when (from) {
            "c" -> value
            "f" -> (value - 32.0) * 5.0 / 9.0
            else -> value - 273.15
        }
        val out = when (to) {
            "c" -> celsius
            "f" -> celsius * 9.0 / 5.0 + 32.0
            else -> celsius + 273.15
        }
        val outStr = formatNumber(out, maxDecimals = 2) ?: return null
        val inStr = formatNumber(value, maxDecimals = 2) ?: value.toString()
        return ConversionResult(
            category = "Temperature",
            expressionLabel = "$inStr ${tempSymbol(from)}",
            formattedValue = "$outStr ${tempSymbol(to)}",
            copyValue = outStr
        )
    }

    private fun formatNumber(value: Double, maxDecimals: Int = 4): String? {
        if (value.isNaN() || value.isInfinite()) return null
        val bd = runCatching {
            BigDecimal.valueOf(value)
                .setScale(maxDecimals, RoundingMode.HALF_UP)
                .stripTrailingZeros()
        }.getOrNull() ?: return null
        val plain = bd.toPlainString()
        return if (plain == "-0") "0" else plain
    }
}
