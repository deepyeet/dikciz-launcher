package org.fossify.home.dikciz

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.Normalizer
import java.util.Locale
import java.util.zip.CRC32
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * The embedding student (Release B): a distilled
 * MiniLM teacher answering from label + package only.
 * Exact Kotlin port of the reference decoder for
 * `embedding-student-v1.bin`; the parity fixture pins
 * memberships to 1e-6. Suggest-only: [decide] returns
 * an anchor domain or abstains, and the classifier
 * tier that carries it is never auto-assign eligible.
 *
 * Memory: the pack bytes plus the two key tables as
 * [IntArray]; rows are read through offsets, with no
 * decoded float copy.
 */
internal class DikcizEmbeddingPrediction(
    /** Top base bucket index (ties: earlier bucket). */
    val base: Int,
    val membership: DoubleArray,
    /** Unit-length student embedding, d dimensions. */
    val embedding: DoubleArray,
)

internal fun interface DikcizStudentDecider {
    fun decide(label: String, packageName: String): DikcizAppDomain?
}

internal class DikcizEmbeddingStudent private constructor(
    private val bytes: ByteArray,
    val dimension: Int,
    private val ngramKeys: IntArray,
    private val pieceKeys: IntArray,
    private val idfOffset: Int,
    private val scalesOffset: Int,
    private val ngramRowsOffset: Int,
    private val pieceRowsOffset: Int,
    private val centersOffset: Int,
    private val logStrengthOffset: Int,
    private val temperature: Double,
    private val gamma: Double,
    val tauFinance: Double,
    val tauAbstain: Double,
) : DikcizStudentDecider {
    private val buffer: ByteBuffer =
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

    fun predict(
        label: String,
        packageName: String,
    ): DikcizEmbeddingPrediction? {
        val words = normWords(predictText(label, packageName))
        val counts = HashMap<String, Int>()
        for (feature in ngramFeatures(words)) {
            counts.merge(feature, 1, Int::plus)
        }
        // (position, weight); position order is stored
        // (signed-key) order, matching the reference.
        val known = ArrayList<Pair<Int, Double>>()
        for ((feature, count) in counts) {
            val pos = ngramKeys.binarySearch(fnv1a32(feature))
            if (pos >= 0) {
                known += pos to
                    (1.0 + ln(count.toDouble())) * idf(pos, 0)
            }
        }
        known.sortBy { it.first }
        val pieceCounts = HashMap<Int, Int>()
        if (pieceKeys.isNotEmpty()) {
            for (word in words) {
                if (word.length > MAX_PIECE_WORD) continue
                var at = 0
                val current = ArrayList<Int>()
                var failed = false
                while (at < word.length) {
                    var found = -1
                    var end = word.length
                    while (end > at) {
                        val candidate = if (at == 0) {
                            word.substring(at, end)
                        } else {
                            "##" + word.substring(at, end)
                        }
                        val pos =
                            pieceKeys.binarySearch(fnv1a32(candidate))
                        if (pos >= 0) {
                            found = pos
                            break
                        }
                        end--
                    }
                    if (found < 0) {
                        failed = true
                        break
                    }
                    current += found
                    at = end
                }
                if (!failed) {
                    for (pos in current) {
                        pieceCounts.merge(pos, 1, Int::plus)
                    }
                }
            }
        }
        if (known.isEmpty() && pieceCounts.isEmpty()) return null
        val width = dimension + LABELS
        val z = DoubleArray(width)
        if (known.isNotEmpty()) {
            val norm = sqrt(known.sumOf { it.second * it.second })
            for ((pos, weight) in known) {
                addRow(
                    z,
                    ngramRowsOffset + pos * width,
                    weight / norm * scale(pos, 0),
                )
            }
        }
        if (pieceCounts.isNotEmpty()) {
            val totalIdf = pieceCounts.entries.sumOf {
                it.value * idf(it.key, ngramKeys.size)
            }
            for ((pos, count) in pieceCounts.entries
                .sortedBy { it.key }) {
                val weight =
                    count * idf(pos, ngramKeys.size) / totalIdf
                addRow(
                    z,
                    pieceRowsOffset + pos * width,
                    weight * scale(pos, ngramKeys.size),
                )
            }
        }
        val d = dimension
        var normSq = 0.0
        for (j in 0 until d) normSq += z[j] * z[j]
        val norm = sqrt(normSq)
        val embedding = DoubleArray(d) {
            if (norm > 0) z[it] / norm else 0.0
        }
        val logits = DoubleArray(LABELS) { i ->
            var dot = 0.0
            val base = centersOffset + i * d * FLOAT_BYTES
            for (j in 0 until d) {
                dot += buffer.getFloat(base + j * FLOAT_BYTES)
                    .toDouble() * embedding[j]
            }
            temperature * dot +
                buffer.getFloat(
                    logStrengthOffset + i * FLOAT_BYTES,
                ).toDouble() +
                gamma * z[d + i]
        }
        val top = logits.max()
        var total = 0.0
        val membership = DoubleArray(LABELS) {
            exp(logits[it] - top).also { value -> total += value }
        }
        for (i in membership.indices) membership[i] /= total
        var best = 0
        for (i in 1 until LABELS) {
            if (membership[i] > membership[best]) best = i
        }
        return DikcizEmbeddingPrediction(best, membership, embedding)
    }

    private fun addRow(z: DoubleArray, offset: Int, coeff: Double) {
        for (j in z.indices) {
            z[j] += coeff * bytes[offset + j].toDouble()
        }
    }

    private fun idf(pos: Int, tableStart: Int): Double =
        buffer.getFloat(idfOffset + (tableStart + pos) * FLOAT_BYTES)
            .toDouble()

    private fun scale(pos: Int, tableStart: Int): Double =
        buffer.getFloat(
            scalesOffset + (tableStart + pos) * FLOAT_BYTES,
        ).toDouble()

    /**
     * Device rule: Finance only above [tauFinance];
     * Finance on top but below it abstains (never the
     * runner-up); otherwise the top bucket at or above
     * [tauAbstain]. Null abstains.
     */
    override fun decide(
        label: String,
        packageName: String,
    ): DikcizAppDomain? =
        predict(label, packageName)?.let {
            decideFromMembership(it.membership)
        }

    internal fun decideFromMembership(
        membership: DoubleArray,
    ): DikcizAppDomain? {
        require(membership.size == LABELS)
        if (membership[FINANCE] > tauFinance) {
            return ANCHORS[FINANCE]
        }
        var top = 0
        for (i in 1 until LABELS) {
            if (membership[i] > membership[top]) top = i
        }
        if (top == FINANCE) return null
        return if (membership[top] >= tauAbstain) {
            ANCHORS[top]
        } else {
            null
        }
    }

    companion object {
        const val LABELS = 20
        const val FINANCE = 5
        private const val HEADER_LEN = 64
        private const val FLOAT_BYTES = 4
        private const val MAX_PIECE_WORD = 100
        private const val MAX_LABEL_CHARS = 256

        /** Canonical bucket spelling and order. */
        val BUCKETS = listOf(
            "AI", "Communication", "Dev", "Education",
            "Entertainment", "Finance", "Food & Dining",
            "Games", "Health", "Home", "Media", "News",
            "Photos & Camera", "Productivity", "Security",
            "Shopping", "Social", "System", "Travel",
            "Utilities",
        )

        /** One anchor leaf domain per base bucket. */
        val ANCHORS = listOf(
            DikcizAppDomain.GeneralAssistant,
            DikcizAppDomain.Messaging,
            DikcizAppDomain.FilesDevAdmin,
            DikcizAppDomain.LearningEducation,
            DikcizAppDomain.VideoStreaming,
            DikcizAppDomain.Banking,
            DikcizAppDomain.FoodDeliveryDining,
            DikcizAppDomain.GamesCasualPuzzle,
            DikcizAppDomain.MedicalWellness,
            DikcizAppDomain.SmartHomeHardware,
            DikcizAppDomain.VideoStreaming,
            DikcizAppDomain.News,
            DikcizAppDomain.PhotoGalleryEdit,
            DikcizAppDomain.NotesTasks,
            DikcizAppDomain.PasswordAuth,
            DikcizAppDomain.RetailMarketplace,
            DikcizAppDomain.SocialFeeds,
            DikcizAppDomain.DeviceTools,
            DikcizAppDomain.FlightsHotelsAuto,
            DikcizAppDomain.DeviceTools,
        )

        /** @throws IllegalArgumentException if malformed. */
        fun parse(bytes: ByteArray): DikcizEmbeddingStudent {
            require(bytes.size >= HEADER_LEN + 4) { "pack too short" }
            val buffer = ByteBuffer.wrap(bytes)
                .order(ByteOrder.LITTLE_ENDIAN)
            require(
                bytes[0] == 'D'.code.toByte() &&
                    bytes[1] == 'K'.code.toByte() &&
                    bytes[2] == 'E'.code.toByte() &&
                    bytes[3] == 'M'.code.toByte(),
            ) { "bad magic" }
            require(buffer.getShort(4).toInt() == 1) { "bad version" }
            require(bytes[6].toInt() == 8) { "bad bits" }
            val d = bytes[7].toInt() and 0xFF
            require(d > 0) { "bad d" }
            require(buffer.getShort(8).toInt() == LABELS) {
                "bad labels"
            }
            require(buffer.getShort(10).toInt() == 0) { "reserved" }
            val nNgram = buffer.getInt(12)
            val nPiece = buffer.getInt(16)
            require(nNgram >= 0 && nPiece >= 0) { "bad counts" }
            val temperature = buffer.getFloat(20).toDouble()
            val gamma = buffer.getFloat(24).toDouble()
            require(temperature.isFinite() && gamma.isFinite()) {
                "bad temperature/gamma"
            }
            require(buffer.getInt(28) == bytes.size) {
                "length mismatch"
            }
            val tauFinance = buffer.getDouble(32)
            val tauAbstain = buffer.getDouble(40)
            require(tauFinance in 0.0..1.0) { "tauFinance range" }
            require(tauAbstain in 0.0..1.0) { "tauAbstain range" }
            require((48 until HEADER_LEN).all { bytes[it] == 0.toByte() }) {
                "reserved header bytes not zero"
            }
            val crc = CRC32()
            crc.update(bytes, 0, bytes.size - 4)
            require(
                crc.value.toInt() == buffer.getInt(bytes.size - 4),
            ) { "bad CRC-32" }
            var offset = HEADER_LEN
            val names = ArrayList<String>(LABELS)
            repeat(LABELS) {
                require(offset < bytes.size - 4) { "truncated names" }
                val length = bytes[offset].toInt() and 0xFF
                offset++
                require(offset + length <= bytes.size - 4) {
                    "truncated names"
                }
                names += String(
                    bytes, offset, length, Charsets.UTF_8,
                )
                offset += length
            }
            require(names == BUCKETS) { "bucket names/order" }
            val rows = nNgram.toLong() + nPiece.toLong()
            val expected = offset.toLong() +
                rows * (12L + d + LABELS) +
                80L * d + 80L + 4L
            require(expected == bytes.size.toLong()) {
                "body length mismatch"
            }
            fun keys(count: Int): IntArray {
                val table = IntArray(count) {
                    buffer.getInt(offset + it * FLOAT_BYTES)
                }
                offset += count * FLOAT_BYTES
                for (i in 1 until count) {
                    require(table[i] > table[i - 1]) {
                        "keys not strictly increasing"
                    }
                }
                return table
            }
            val ngramKeys = keys(nNgram)
            val pieceKeys = keys(nPiece)
            val idfOffset = offset
            offset += (nNgram + nPiece) * FLOAT_BYTES
            val scalesOffset = offset
            offset += (nNgram + nPiece) * FLOAT_BYTES
            val width = d + LABELS
            val ngramRowsOffset = offset
            offset += nNgram * width
            val pieceRowsOffset = offset
            offset += nPiece * width
            val centersOffset = offset
            offset += LABELS * d * FLOAT_BYTES
            val logStrengthOffset = offset
            offset += LABELS * FLOAT_BYTES
            require(offset == bytes.size - 4) { "body length" }
            return DikcizEmbeddingStudent(
                bytes = bytes,
                dimension = d,
                ngramKeys = ngramKeys,
                pieceKeys = pieceKeys,
                idfOffset = idfOffset,
                scalesOffset = scalesOffset,
                ngramRowsOffset = ngramRowsOffset,
                pieceRowsOffset = pieceRowsOffset,
                centersOffset = centersOffset,
                logStrengthOffset = logStrengthOffset,
                temperature = temperature,
                gamma = gamma,
                tauFinance = tauFinance,
                tauAbstain = tauAbstain,
            )
        }

        internal fun predictText(
            label: String,
            packageName: String,
        ): String {
            val cut = if (
                label.codePointCount(0, label.length) >
                MAX_LABEL_CHARS
            ) {
                label.substring(
                    0,
                    label.offsetByCodePoints(0, MAX_LABEL_CHARS),
                )
            } else {
                label
            }
            return cut + " " + packageName.replace('.', ' ')
        }

        /**
         * Shared normaliser: NFD, drop category Mn,
         * space at each [a-z][A-Z] boundary, lowercase
         * (root locale), every [a-z0-9]+ run is a word.
         */
        internal fun normWords(text: String): List<String> {
            val decomposed = Normalizer.normalize(
                text, Normalizer.Form.NFD,
            )
            val stripped = StringBuilder(decomposed.length)
            var index = 0
            while (index < decomposed.length) {
                val codePoint = decomposed.codePointAt(index)
                if (Character.getType(codePoint) !=
                    Character.NON_SPACING_MARK.toInt()
                ) {
                    stripped.appendCodePoint(codePoint)
                }
                index += Character.charCount(codePoint)
            }
            val camel = StringBuilder(stripped.length + 8)
            for (i in stripped.indices) {
                val char = stripped[i]
                if (i > 0 && stripped[i - 1] in 'a'..'z' &&
                    char in 'A'..'Z'
                ) {
                    camel.append(' ')
                }
                camel.append(char)
            }
            val lowered = camel.toString().lowercase(Locale.ROOT)
            val words = ArrayList<String>()
            var start = -1
            for (i in lowered.indices) {
                val char = lowered[i]
                val wordChar = char in 'a'..'z' || char in '0'..'9'
                if (wordChar && start < 0) start = i
                if (!wordChar && start >= 0) {
                    words += lowered.substring(start, i)
                    start = -1
                }
            }
            if (start >= 0) words += lowered.substring(start)
            return words
        }

        internal fun ngramFeatures(
            words: List<String>,
        ): List<String> {
            val features = ArrayList<String>(words.size * 4)
            features += words
            for (i in 0 until words.size - 1) {
                features += words[i] + "_" + words[i + 1]
            }
            val joined = words.joinToString("")
            for (n in 3..5) {
                for (i in 0..joined.length - n) {
                    features += "#" + joined.substring(i, i + n)
                }
            }
            return features
        }

        internal fun fnv1a32(feature: String): Int {
            var hash = 0x811C9DC5.toInt()
            for (char in feature) {
                hash = (hash xor char.code) * 0x01000193
            }
            return hash
        }
    }
}
