package dev.searchlight.lookout.search

/** Offline unit conversions. Currency is intentionally absent (it would need the network). */
object Units {
    enum class Dim { LENGTH, MASS, VOLUME, TEMP, SPEED, DATA, TIME, AREA }

    data class U(val symbol: String, val dim: Dim, val factor: Double, val names: List<String>, val pair: String)

    private val units = listOf(
        U("mm", Dim.LENGTH, 0.001, listOf("mm", "millimeter", "millimeters", "millimetre", "millimetres"), "in"),
        U("cm", Dim.LENGTH, 0.01, listOf("cm", "centimeter", "centimeters", "centimetre", "centimetres"), "in"),
        U("m", Dim.LENGTH, 1.0, listOf("m", "meter", "meters", "metre", "metres"), "ft"),
        U("km", Dim.LENGTH, 1000.0, listOf("km", "kms", "kilometer", "kilometers", "kilometre", "kilometres"), "mi"),
        U("in", Dim.LENGTH, 0.0254, listOf("in", "inch", "inches", "\""), "cm"),
        U("ft", Dim.LENGTH, 0.3048, listOf("ft", "foot", "feet", "'"), "m"),
        U("yd", Dim.LENGTH, 0.9144, listOf("yd", "yard", "yards"), "m"),
        U("mi", Dim.LENGTH, 1609.344, listOf("mi", "mile", "miles"), "km"),
        U("mg", Dim.MASS, 0.001, listOf("mg", "milligram", "milligrams"), "g"),
        U("g", Dim.MASS, 1.0, listOf("g", "gram", "grams", "gr"), "oz"),
        U("kg", Dim.MASS, 1000.0, listOf("kg", "kgs", "kilo", "kilos", "kilogram", "kilograms"), "lb"),
        U("oz", Dim.MASS, 28.349523125, listOf("oz", "ounce", "ounces"), "g"),
        U("lb", Dim.MASS, 453.59237, listOf("lb", "lbs", "pound", "pounds"), "kg"),
        U("st", Dim.MASS, 6350.29318, listOf("st", "stone", "stones"), "kg"),
        U("ml", Dim.VOLUME, 0.001, listOf("ml", "milliliter", "milliliters", "millilitre", "millilitres"), "fl oz"),
        U("l", Dim.VOLUME, 1.0, listOf("l", "liter", "liters", "litre", "litres"), "gal"),
        U("fl oz", Dim.VOLUME, 0.0295735295625, listOf("fl oz", "floz", "fluid ounce", "fluid ounces"), "ml"),
        U("cup", Dim.VOLUME, 0.2365882365, listOf("cup", "cups"), "ml"),
        U("pt", Dim.VOLUME, 0.473176473, listOf("pt", "pint", "pints"), "l"),
        U("gal", Dim.VOLUME, 3.785411784, listOf("gal", "gallon", "gallons"), "l"),
        U("tsp", Dim.VOLUME, 0.00492892159375, listOf("tsp", "teaspoon", "teaspoons"), "ml"),
        U("tbsp", Dim.VOLUME, 0.01478676478125, listOf("tbsp", "tablespoon", "tablespoons"), "ml"),
        U("°C", Dim.TEMP, 0.0, listOf("c", "°c", "celsius", "centigrade", "degc"), "°F"),
        U("°F", Dim.TEMP, 0.0, listOf("f", "°f", "fahrenheit", "degf"), "°C"),
        U("K", Dim.TEMP, 0.0, listOf("k", "kelvin"), "°C"),
        U("km/h", Dim.SPEED, 1 / 3.6, listOf("km/h", "kmh", "kph", "kmph"), "mph"),
        U("mph", Dim.SPEED, 0.44704, listOf("mph", "mi/h"), "km/h"),
        U("m/s", Dim.SPEED, 1.0, listOf("m/s", "mps"), "km/h"),
        U("kn", Dim.SPEED, 0.514444, listOf("kn", "knot", "knots"), "km/h"),
        U("B", Dim.DATA, 1.0, listOf("b", "byte", "bytes"), "KB"),
        U("KB", Dim.DATA, 1e3, listOf("kb", "kilobyte", "kilobytes"), "MB"),
        U("MB", Dim.DATA, 1e6, listOf("mb", "megabyte", "megabytes"), "GB"),
        U("GB", Dim.DATA, 1e9, listOf("gb", "gigabyte", "gigabytes"), "MB"),
        U("TB", Dim.DATA, 1e12, listOf("tb", "terabyte", "terabytes"), "GB"),
        U("s", Dim.TIME, 1.0, listOf("s", "sec", "secs", "second", "seconds"), "min"),
        U("min", Dim.TIME, 60.0, listOf("min", "mins", "minute", "minutes"), "h"),
        U("h", Dim.TIME, 3600.0, listOf("h", "hr", "hrs", "hour", "hours"), "min"),
        U("days", Dim.TIME, 86400.0, listOf("d", "day", "days"), "h"),
        U("weeks", Dim.TIME, 604800.0, listOf("wk", "week", "weeks"), "days"),
        U("m²", Dim.AREA, 1.0, listOf("m2", "m²", "sqm", "square meter", "square meters", "square metres"), "ft²"),
        U("ft²", Dim.AREA, 0.09290304, listOf("ft2", "ft²", "sqft", "square foot", "square feet"), "m²"),
        U("acres", Dim.AREA, 4046.8564224, listOf("acre", "acres"), "ha"),
        U("ha", Dim.AREA, 10000.0, listOf("ha", "hectare", "hectares"), "acres"),
    )

    private val byName: Map<String, U> = buildMap { units.forEach { u -> u.names.forEach { put(it, u) } } }
    private val bySymbol = units.associateBy { it.symbol }
    private val pattern = Regex("^(-?\\d+(?:[.,]\\d+)?)\\s*([a-z°\"'/² ]+?)(?:\\s+(?:to|in|into|as|=|->)\\s+([a-z°\"'/² ]+))?$")

    data class Result(val from: String, val to: String)

    fun convert(raw: String): Result? {
        val m = pattern.find(raw.trim().lowercase()) ?: return null
        val value = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val from = byName[m.groupValues[2].trim()] ?: return null
        val toName = m.groupValues[3].trim()
        val to = if (toName.isNotEmpty()) byName[toName] ?: return null else bySymbol[from.pair] ?: return null
        if (from.dim != to.dim || from == to) return null
        val out = if (from.dim == Dim.TEMP) temp(value, from.symbol, to.symbol) else value * from.factor / to.factor
        return Result("${Calc.format(value)} ${from.symbol}", "${Calc.format(out)} ${to.symbol}")
    }

    private fun temp(v: Double, from: String, to: String): Double {
        val c = when (from) { "°F" -> (v - 32) * 5 / 9; "K" -> v - 273.15; else -> v }
        return when (to) { "°F" -> c * 9 / 5 + 32; "K" -> c + 273.15; else -> c }
    }
}
