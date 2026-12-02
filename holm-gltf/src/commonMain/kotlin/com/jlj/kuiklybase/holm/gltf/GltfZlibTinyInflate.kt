package com.jlj.kuiklybase.holm.gltf

/**
 * @CreateDate: 2026/12/02
 * @Author: jlj
 * @Description: 极简 zlib/deflate inflate（够 PNG IDAT；供无系统 zlib 的端回退）。
 */
internal object GltfZlibTinyInflate {
    fun inflateZlib(input: ByteArray): ByteArray {
        if (input.size < 2) throw GltfParseException("zlib too short")
        val cmf = input[0].toInt() and 0xff
        val flg = input[1].toInt() and 0xff
        if (cmf and 0x0f != 8) throw GltfParseException("zlib not deflate")
        if ((cmf * 256 + flg) % 31 != 0) throw GltfParseException("zlib header check failed")
        if (flg and 0x20 != 0) throw GltfParseException("zlib dict unsupported")
        return inflateRaw(input, 2)
    }

    private fun inflateRaw(input: ByteArray, start: Int): ByteArray {
        val bit = BitReader(input, start)
        val out = ArrayList<Byte>(input.size * 2)
        while (true) {
            val bfinal = bit.bits(1)
            val btype = bit.bits(2)
            when (btype) {
                0 -> {
                    bit.alignByte()
                    val len = bit.u16le()
                    val nlen = bit.u16le()
                    if (len xor 0xffff != nlen) throw GltfParseException("deflate stored nlen")
                    repeat(len) { out += bit.u8().toByte() }
                }
                1 -> inflateBlock(bit, out, FIXED_LIT, FIXED_DIST)
                2 -> {
                    val hlit = bit.bits(5) + 257
                    val hdist = bit.bits(5) + 1
                    val hclen = bit.bits(4) + 4
                    val order = intArrayOf(
                        16, 17, 18, 0, 8, 7, 9, 6, 10, 5, 11, 4, 12, 3, 13, 2, 14, 1, 15,
                    )
                    val clen = IntArray(19)
                    for (i in 0 until hclen) clen[order[i]] = bit.bits(3)
                    val codeLenTree = buildTree(clen)
                    val lengths = IntArray(hlit + hdist)
                    var i = 0
                    while (i < lengths.size) {
                        val sym = decode(bit, codeLenTree)
                        when {
                            sym <= 15 -> lengths[i++] = sym
                            sym == 16 -> {
                                val rep = bit.bits(2) + 3
                                val v = if (i == 0) 0 else lengths[i - 1]
                                repeat(rep) { lengths[i++] = v }
                            }
                            sym == 17 -> {
                                val rep = bit.bits(3) + 3
                                repeat(rep) { lengths[i++] = 0 }
                            }
                            sym == 18 -> {
                                val rep = bit.bits(7) + 11
                                repeat(rep) { lengths[i++] = 0 }
                            }
                            else -> throw GltfParseException("bad code length sym $sym")
                        }
                    }
                    val lit = buildTree(lengths.copyOfRange(0, hlit))
                    val dist = buildTree(lengths.copyOfRange(hlit, hlit + hdist))
                    inflateBlock(bit, out, lit, dist)
                }
                else -> throw GltfParseException("deflate btype $btype")
            }
            if (bfinal == 1) break
        }
        return out.toByteArray()
    }

    private fun inflateBlock(
        bit: BitReader,
        out: ArrayList<Byte>,
        lit: Huffman,
        dist: Huffman,
    ) {
        while (true) {
            val sym = decode(bit, lit)
            when {
                sym < 256 -> out += sym.toByte()
                sym == 256 -> return
                else -> {
                    val len = lengthBase(sym) + bit.bits(lengthExtra(sym))
                    val dsym = decode(bit, dist)
                    val distance = distBase(dsym) + bit.bits(distExtra(dsym))
                    if (distance <= 0 || distance > out.size) {
                        throw GltfParseException("bad distance $distance")
                    }
                    var from = out.size - distance
                    repeat(len) {
                        out += out[from]
                        from++
                    }
                }
            }
        }
    }

    private fun decode(bit: BitReader, tree: Huffman): Int {
        var node = 0
        while (true) {
            val b = bit.bits(1)
            node = if (b == 0) tree.left[node] else tree.right[node]
            if (node < 0) return -node - 1
            if (node == 0 && tree.left.isEmpty()) throw GltfParseException("empty huffman")
        }
    }

    private data class Huffman(val left: IntArray, val right: IntArray)

    private fun buildTree(lengths: IntArray): Huffman {
        val maxBits = lengths.maxOrNull() ?: 0
        if (maxBits == 0) return Huffman(IntArray(0), IntArray(0))
        val blCount = IntArray(maxBits + 1)
        for (l in lengths) if (l > 0) blCount[l]++
        val nextCode = IntArray(maxBits + 1)
        var code = 0
        for (bits in 1..maxBits) {
            code = (code + blCount[bits - 1]) shl 1
            nextCode[bits] = code
        }
        val codes = IntArray(lengths.size) { -1 }
        for (i in lengths.indices) {
            val len = lengths[i]
            if (len != 0) {
                codes[i] = nextCode[len]
                nextCode[len]++
            }
        }
        var nodes = 1
        val left = ArrayList<Int>()
        val right = ArrayList<Int>()
        left += 0
        right += 0
        fun alloc(): Int {
            left += 0
            right += 0
            return nodes++
        }
        for (sym in lengths.indices) {
            val len = lengths[sym]
            if (len == 0) continue
            var node = 0
            val c = codes[sym]
            for (b in len - 1 downTo 0) {
                val bit = (c shr b) and 1
                if (b == 0) {
                    if (bit == 0) left[node] = -sym - 1 else right[node] = -sym - 1
                } else {
                    val next = if (bit == 0) {
                        if (left[node] == 0) left[node] = alloc()
                        left[node]
                    } else {
                        if (right[node] == 0) right[node] = alloc()
                        right[node]
                    }
                    node = next
                }
            }
        }
        return Huffman(left.toIntArray(), right.toIntArray())
    }

    private class BitReader(private val data: ByteArray, private var pos: Int) {
        private var bitBuf = 0
        private var bitCount = 0

        fun bits(n: Int): Int {
            while (bitCount < n) {
                if (pos >= data.size) throw GltfParseException("deflate truncated")
                bitBuf = bitBuf or ((data[pos++].toInt() and 0xff) shl bitCount)
                bitCount += 8
            }
            val v = bitBuf and ((1 shl n) - 1)
            bitBuf = bitBuf ushr n
            bitCount -= n
            return v
        }

        fun alignByte() {
            bitBuf = 0
            bitCount = 0
        }

        fun u8(): Int {
            alignByte()
            if (pos >= data.size) throw GltfParseException("deflate truncated")
            return data[pos++].toInt() and 0xff
        }

        fun u16le(): Int = u8() or (u8() shl 8)
    }

    private fun lengthBase(sym: Int): Int = LENGTH_BASE[sym - 257]
    private fun lengthExtra(sym: Int): Int = LENGTH_EXTRA[sym - 257]
    private fun distBase(sym: Int): Int = DIST_BASE[sym]
    private fun distExtra(sym: Int): Int = DIST_EXTRA[sym]

    private val LENGTH_BASE = intArrayOf(
        3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 15, 17, 19, 23, 27, 31,
        35, 43, 51, 59, 67, 83, 99, 115, 131, 163, 195, 227, 258,
    )
    private val LENGTH_EXTRA = intArrayOf(
        0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2,
        3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 0,
    )
    private val DIST_BASE = intArrayOf(
        1, 2, 3, 4, 5, 7, 9, 13, 17, 25, 33, 49, 65, 97, 129, 193,
        257, 385, 513, 769, 1025, 1537, 2049, 3073, 4097, 6145, 8193, 12289, 16385, 24577,
    )
    private val DIST_EXTRA = intArrayOf(
        0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6,
        7, 7, 8, 8, 9, 9, 10, 10, 11, 11, 12, 12, 13, 13,
    )

    private val FIXED_LIT: Huffman by lazy {
        val lengths = IntArray(288)
        for (i in 0..143) lengths[i] = 8
        for (i in 144..255) lengths[i] = 9
        for (i in 256..279) lengths[i] = 7
        for (i in 280..287) lengths[i] = 8
        buildTree(lengths)
    }
    private val FIXED_DIST: Huffman by lazy {
        buildTree(IntArray(32) { 5 })
    }
}
