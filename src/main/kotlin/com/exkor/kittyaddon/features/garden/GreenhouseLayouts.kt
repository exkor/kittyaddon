package com.exkor.kittyaddon.features.garden

import com.google.gson.JsonParser
import java.io.ByteArrayInputStream
import java.util.Base64
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/**
 * Reads greenhouse layout links from SkyMutations (skymutations.eu) and SkyShards Greenhouse (greenhouse.skyshards.com)
 * into a 10x10 grid indexed [x][z] from the north west corner: -1 where the layout says nothing, 0 for a spot where
 * the mutation should grow (so it must stay empty) and otherwise a [GreenhouseCrops] id. Formats as Skyblocker reads them.
 */
object GreenhouseLayouts {
    const val SIZE = 10

    fun emptyGrid() = Array(SIZE) { IntArray(SIZE) { -1 } }

    /** The grid for a link or a bare code, or null if neither site's format fits. */
    fun decode(link: String): Array<IntArray>? {
        val code = codeOf(link)
        if (code.isEmpty()) return null
        val host = link.trim().lowercase().substringAfter("://").takeWhile { it != '/' && it != '?' && it != '#' }
        return when {
            "skyshards" in host -> skyShards(code)
            "skymutations" in host -> skyMutations(code)
            // SkyShards codes are checked strictly, so they go first
            else -> skyShards(code) ?: skyMutations(code)
        }
    }

    /** Both sites put the code in a layout= parameter; SkyShards share links have it after /share/. */
    fun codeOf(link: String): String {
        val s = link.trim()
        val start = s.indexOf("layout=").takeIf { it >= 0 }?.plus(7) ?: s.indexOf("/share/").takeIf { it >= 0 }?.plus(7) ?: return s
        return s.substring(start).takeWhile { it.isLetterOrDigit() || it in "-_=+$" }
    }

    // SkyMutations: an lz-string (URI component) compressed JSON array of [x, z, "Crop Name", 1 to place / 0 for the mutation]
    private fun skyMutations(code: String): Array<IntArray>? = runCatching {
        val json = LzString.decompressFromUri(code) ?: return null
        val grid = emptyGrid()
        var any = false
        for (e in JsonParser.parseString(json).asJsonArray) {
            val a = e.asJsonArray
            val x = SIZE - 1 - a[0].asInt
            val z = a[1].asInt
            if (x !in 0 until SIZE || z !in 0 until SIZE) continue
            if (a[3].asInt == 0) { grid[x][z] = 0; any = true; continue }
            val crop = GreenhouseCrops.BY_NAME[a[2].asString] ?: continue
            grid[x][z] = crop.id; any = true
        }
        if (any) grid else null
    }.getOrNull()

    // SkyShards lists these first, in its own order, before the 40 mutations
    private val SKYSHARDS_CROPS = listOf("Wheat Seeds", "Potato", "Carrot", "Pumpkin Seeds", "Melon Seeds", "Cocoa Beans", "Sugar Cane",
        "Cactus", "Nether Wart", "Red Mushroom", "Brown Mushroom", "Moonflower", "Sunflower", "Wild Rose", "Fire", "Dead Plants", "Fermento")

    // SkyShards: raw deflate, base64url, of "inputs|targets|grid". The palettes are comma separated base 36 indices; the
    // grid is 100 cells of one or two letters (lowercase an input, uppercase a target, "." empty) marking a placement's top left
    private fun skyShards(code: String): Array<IntArray>? = runCatching {
        val bytes = Base64.getUrlDecoder().decode(code)
        val text = InflaterInputStream(ByteArrayInputStream(bytes), Inflater(true)).use { input ->
            val out = input.readNBytes(4096)
            if (input.read() != -1) return null
            String(out, Charsets.UTF_8)
        }
        val parts = text.split('|')
        if (parts.size != 3) return null
        val inputs = palette(parts[0]) ?: return null
        val targets = palette(parts[1]) ?: return null
        val cells = parts[2]
        val width = when (cells.length) { SIZE * SIZE -> 1; SIZE * SIZE * 2 -> 2; else -> return null }
        val grid = emptyGrid()
        for (cell in 0 until SIZE * SIZE) {
            val chars = cells.substring(cell * width, (cell + 1) * width)
            val upper = chars == chars.uppercase()
            if (!upper && chars != chars.lowercase()) continue
            var index = 0
            if (chars.any { it.lowercaseChar() !in 'a'..'z' }) continue
            for (c in chars) index = index * 26 + (c.lowercaseChar() - 'a')
            val crop = (if (upper) targets else inputs).getOrNull(index) ?: continue
            val value = if (upper) 0 else crop
            // The top of the layout is north: rows run along +z, columns along +x
            val row = cell / SIZE
            val col = cell % SIZE
            val n = GreenhouseCrops.size(crop)
            for (dr in 0 until n) for (dc in 0 until n) if (row + dr < SIZE && col + dc < SIZE) grid[col + dc][row + dr] = value
        }
        grid
    }.getOrNull()

    private fun palette(s: String): IntArray? {
        if (s.isEmpty()) return IntArray(0)
        val parts = s.split(',')
        return IntArray(parts.size) { i ->
            val index = parts[i].toIntOrNull(36) ?: return null
            when {
                index < 0 || index >= SKYSHARDS_CROPS.size + 40 -> return null
                index < SKYSHARDS_CROPS.size -> GreenhouseCrops.BY_NAME[SKYSHARDS_CROPS[index]]?.id ?: return null
                else -> index - SKYSHARDS_CROPS.size + 1
            }
        }
    }

    /** Turns the grid a quarter turn, left (anticlockwise seen from above) or right. */
    fun rotate(grid: Array<IntArray>, left: Boolean): Array<IntArray> {
        val out = emptyGrid()
        for (x in 0 until SIZE) for (z in 0 until SIZE) {
            if (left) out[z][SIZE - 1 - x] = grid[x][z] else out[SIZE - 1 - z][x] = grid[x][z]
        }
        return out
    }

    /** Flips the grid east to west. */
    fun mirror(grid: Array<IntArray>): Array<IntArray> = Array(SIZE) { x -> grid[SIZE - 1 - x].copyOf() }

    fun serialize(grid: Array<IntArray>) = grid.joinToString(";") { it.joinToString(",") }

    fun deserialize(s: String): Array<IntArray>? = runCatching {
        val rows = s.split(';').map { r -> r.split(',').map { it.toInt() }.toIntArray() }
        if (rows.size != SIZE || rows.any { it.size != SIZE }) null else rows.toTypedArray()
    }.getOrNull()
}

/** The decompressing half of lz-string's URI-safe encoding (pieroxy/lz-string). */
object LzString {
    private const val KEYS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+-$"

    fun decompressFromUri(input: String): String? {
        val s = input.replace(' ', '+')
        if (s.isEmpty()) return null
        val values = IntArray(s.length) { i -> KEYS.indexOf(s[i]).also { if (it < 0) return null } }
        return decompress(values, 32)
    }

    private fun decompress(input: IntArray, resetValue: Int): String? {
        val dict = arrayListOf("", "", "")
        var enlargeIn = 4
        var numBits = 3
        var value = input[0]
        var position = resetValue
        var index = 1

        fun bits(n: Int): Int {
            var result = 0
            var power = 1
            val max = 1 shl n
            while (power != max) {
                val bit = value and position
                position = position shr 1
                if (position == 0) {
                    position = resetValue
                    value = if (index < input.size) input[index] else 0
                    index++
                }
                if (bit > 0) result = result or power
                power = power shl 1
            }
            return result
        }

        val first = when (bits(2)) {
            0 -> bits(8).toChar().toString()
            1 -> bits(16).toChar().toString()
            2 -> return ""
            else -> return null
        }
        dict.add(first)
        var w = first
        val out = StringBuilder(first)
        while (true) {
            if (index > input.size) return ""
            var c = bits(numBits)
            when (c) {
                0, 1 -> {
                    dict.add(bits(if (c == 0) 8 else 16).toChar().toString())
                    c = dict.size - 1
                    if (--enlargeIn == 0) { enlargeIn = 1 shl numBits; numBits++ }
                }
                2 -> return out.toString()
            }
            val entry = when {
                c < dict.size -> dict[c]
                c == dict.size -> w + w[0]
                else -> return null
            }
            out.append(entry)
            dict.add(w + entry[0])
            w = entry
            if (--enlargeIn == 0) { enlargeIn = 1 shl numBits; numBits++ }
        }
    }
}
