package com.jlj.kuiklybase.holm.gltf

/**
 * @CreateDate: 2026/12/02
 * @Author: jlj
 * @Description: 最小 PNG → RGBA（非交错 8-bit；供 Ohos/JS 默认解码）。
 */
internal object GltfPngDecoder {
    private val SIGNATURE = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
    )

    fun decode(bytes: ByteArray): GltfImage {
        if (bytes.size < 8 || !bytes.copyOfRange(0, 8).contentEquals(SIGNATURE)) {
            throw GltfParseException("Not a PNG")
        }
        var off = 8
        var width = 0
        var height = 0
        var bitDepth = 0
        var colorType = 0
        val idat = ArrayList<ByteArray>()
        var palette: ByteArray? = null
        while (off + 8 <= bytes.size) {
            val len = readU32(bytes, off)
            val type = bytes.decodeToString(off + 4, off + 8)
            val dataStart = off + 8
            val dataEnd = dataStart + len
            if (dataEnd + 4 > bytes.size) {
                throw GltfParseException("PNG chunk overrun")
            }
            val data = bytes.copyOfRange(dataStart, dataEnd)
            when (type) {
                "IHDR" -> {
                    if (data.size < 13) throw GltfParseException("PNG IHDR short")
                    width = readU32(data, 0)
                    height = readU32(data, 4)
                    bitDepth = data[8].toInt() and 0xff
                    colorType = data[9].toInt() and 0xff
                    val interlace = data[12].toInt() and 0xff
                    if (bitDepth != 8) {
                        throw GltfParseException("PNG bitDepth $bitDepth unsupported")
                    }
                    if (interlace != 0) {
                        throw GltfParseException("PNG interlaced unsupported")
                    }
                }
                "PLTE" -> palette = data
                "IDAT" -> idat += data
                "IEND" -> {
                    off = dataEnd + 4
                    return assemble(width, height, colorType, palette, idat)
                }
            }
            off = dataEnd + 4
        }
        throw GltfParseException("PNG missing IEND")
    }

    private fun assemble(
        width: Int,
        height: Int,
        colorType: Int,
        palette: ByteArray?,
        idatChunks: List<ByteArray>,
    ): GltfImage {
        if (width <= 0 || height <= 0) {
            throw GltfParseException("PNG bad size ${width}x$height")
        }
        val compressed = ByteArray(idatChunks.sumOf { it.size })
        var o = 0
        for (c in idatChunks) {
            c.copyInto(compressed, o)
            o += c.size
        }
        // zlib wrapper: skip 2-byte CMF/FLG; inflate; ignore Adler
        if (compressed.size < 6) {
            throw GltfParseException("PNG IDAT too short")
        }
        val raw = inflateZlib(compressed)
        val bpp = when (colorType) {
            0 -> 1
            2 -> 3
            3 -> 1
            4 -> 2
            6 -> 4
            else -> throw GltfParseException("PNG colorType $colorType unsupported")
        }
        val stride = width * bpp
        val expected = (stride + 1) * height
        if (raw.size < expected) {
            throw GltfParseException("PNG inflate short ${raw.size} < $expected")
        }
        val rows = Array(height) { ByteArray(stride) }
        var src = 0
        for (y in 0 until height) {
            val filter = raw[src++].toInt() and 0xff
            val row = rows[y]
            raw.copyInto(row, 0, src, src + stride)
            src += stride
            when (filter) {
                0 -> Unit
                1 -> filterSub(row, bpp)
                2 -> filterUp(row, rows.getOrNull(y - 1))
                3 -> filterAverage(row, rows.getOrNull(y - 1), bpp)
                4 -> filterPaeth(row, rows.getOrNull(y - 1), bpp)
                else -> throw GltfParseException("PNG filter $filter unsupported")
            }
        }
        val rgba = ByteArray(width * height * 4)
        var di = 0
        for (y in 0 until height) {
            val row = rows[y]
            var si = 0
            for (x in 0 until width) {
                when (colorType) {
                    0 -> {
                        val g = row[si++]
                        rgba[di++] = g
                        rgba[di++] = g
                        rgba[di++] = g
                        rgba[di++] = 0xff.toByte()
                    }
                    2 -> {
                        rgba[di++] = row[si++]
                        rgba[di++] = row[si++]
                        rgba[di++] = row[si++]
                        rgba[di++] = 0xff.toByte()
                    }
                    3 -> {
                        val idx = row[si++].toInt() and 0xff
                        val p = palette ?: throw GltfParseException("PNG PLTE missing")
                        val pi = idx * 3
                        if (pi + 2 >= p.size) throw GltfParseException("PNG palette OOB")
                        rgba[di++] = p[pi]
                        rgba[di++] = p[pi + 1]
                        rgba[di++] = p[pi + 2]
                        rgba[di++] = 0xff.toByte()
                    }
                    4 -> {
                        val g = row[si++]
                        val a = row[si++]
                        rgba[di++] = g
                        rgba[di++] = g
                        rgba[di++] = g
                        rgba[di++] = a
                    }
                    6 -> {
                        rgba[di++] = row[si++]
                        rgba[di++] = row[si++]
                        rgba[di++] = row[si++]
                        rgba[di++] = row[si++]
                    }
                }
            }
        }
        return GltfImage(width = width, height = height, rgba = rgba)
    }

    private fun filterSub(row: ByteArray, bpp: Int) {
        for (i in bpp until row.size) {
            row[i] = ((row[i].toInt() and 0xff) + (row[i - bpp].toInt() and 0xff)).toByte()
        }
    }

    private fun filterUp(row: ByteArray, prev: ByteArray?) {
        if (prev == null) return
        for (i in row.indices) {
            row[i] = ((row[i].toInt() and 0xff) + (prev[i].toInt() and 0xff)).toByte()
        }
    }

    private fun filterAverage(row: ByteArray, prev: ByteArray?, bpp: Int) {
        for (i in row.indices) {
            val a = if (i >= bpp) row[i - bpp].toInt() and 0xff else 0
            val b = prev?.get(i)?.toInt()?.and(0xff) ?: 0
            row[i] = ((row[i].toInt() and 0xff) + ((a + b) / 2)).toByte()
        }
    }

    private fun filterPaeth(row: ByteArray, prev: ByteArray?, bpp: Int) {
        for (i in row.indices) {
            val a = if (i >= bpp) row[i - bpp].toInt() and 0xff else 0
            val b = prev?.get(i)?.toInt()?.and(0xff) ?: 0
            val c = if (i >= bpp && prev != null) prev[i - bpp].toInt() and 0xff else 0
            row[i] = ((row[i].toInt() and 0xff) + paethPredictor(a, b, c)).toByte()
        }
    }

    private fun paethPredictor(a: Int, b: Int, c: Int): Int {
        val p = a + b - c
        val pa = kotlin.math.abs(p - a)
        val pb = kotlin.math.abs(p - b)
        val pc = kotlin.math.abs(p - c)
        return when {
            pa <= pb && pa <= pc -> a
            pb <= pc -> b
            else -> c
        }
    }

    private fun readU32(b: ByteArray, o: Int): Int {
        return ((b[o].toInt() and 0xff) shl 24) or
            ((b[o + 1].toInt() and 0xff) shl 16) or
            ((b[o + 2].toInt() and 0xff) shl 8) or
            (b[o + 3].toInt() and 0xff)
    }
}

/** zlib（含头）→ raw；各端 actual。 */
internal expect fun inflateZlib(zlibBytes: ByteArray): ByteArray
