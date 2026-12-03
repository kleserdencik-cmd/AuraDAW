package com.example.plugins.fm

/**
 * Exact Yamaha DX7 32-Algorithm topology table (`Alg 1..32`, 0-indexed `0..31`).
 *
 * Operator indices are 0-based (`0 = OP1 .. 5 = OP6`).
 * In every DX7 algorithm, forward modulation edges always flow from a higher operator
 * index to a lower operator index (`src > dst`), allowing single-pass reverse evaluation
 * `OP6 -> OP5 -> OP4 -> OP3 -> OP2 -> OP1` with zero allocations.
 *
 * Feedback flows from [feedbackSourceOp] to [feedbackTargetOp] using the classic DX7
 * 2-sample average `(prev1 + prev2) * 0.5f` so high feedback creates warm saw-like harmonics
 * without metallic chaotic aliasing.
 */
data class Dx7NodePos(
    val opIndex: Int, // 0..5 (OP1..OP6)
    val x: Float,     // 0f..1f normalized horizontal position
    val y: Float      // 0f..1f normalized vertical position (top=0, bottom=carrier row ~0.82)
)

class Dx7AlgorithmSpec(
    val number: Int,                    // 1..32
    val carriersMask: Int,              // bitmask of carrier ops (bit i => OP(i+1) is carrier)
    val modSources: Array<IntArray>,    // modSources[dstOp] = array of srcOp indices modulating dstOp
    val feedbackSourceOp: Int,          // 0..5 operator whose output feeds feedback delay
    val feedbackTargetOp: Int,          // 0..5 operator receiving the feedback phase modulation
    val nodes: Array<Dx7NodePos>        // 6 layout coordinates for interactive Canvas diagram
) {
    val carrierCount: Int = Integer.bitCount(carriersMask).coerceAtLeast(1)
    val carrierNormGain: Float = 1f / kotlin.math.sqrt(carrierCount.toDouble()).toFloat()

    fun isCarrier(opIndex: Int): Boolean = ((carriersMask ushr opIndex) and 1) != 0
}

object Dx7Algorithms {

    private fun mask(vararg ops1Based: Int): Int {
        var m = 0
        for (op in ops1Based) {
            m = m or (1 shl (op - 1))
        }
        return m
    }

    /**
     * Helper to build an algorithm using 1-based DX7 operator numbers (`1..6`) for readability and
     * exact verification against the official Yamaha DX7 manual.
     *
     * @param edges pairs of `(modulatorOp1Based to targetOp1Based)`
     * @param fb pair of `(feedbackSource1Based to feedbackTarget1Based)`
     * @param coords map of `op1Based -> Pair(x, y)` in normalized `[0..1]` canvas space
     */
    private fun alg(
        number: Int,
        carriers: IntArray,
        edges: List<Pair<Int, Int>>,
        fb: Pair<Int, Int>,
        coords: Array<Pair<Float, Float>> // index 0 = OP1 .. index 5 = OP6
    ): Dx7AlgorithmSpec {
        val sources = Array(6) { dstIdx ->
            val dst1 = dstIdx + 1
            edges.filter { it.second == dst1 }.map { it.first - 1 }.toIntArray()
        }
        var cMask = 0
        for (c in carriers) cMask = cMask or (1 shl (c - 1))
        val nodes = Array(6) { idx ->
            val (x, y) = coords[idx]
            Dx7NodePos(idx, x, y)
        }
        return Dx7AlgorithmSpec(
            number = number,
            carriersMask = cMask,
            modSources = sources,
            feedbackSourceOp = fb.first - 1,
            feedbackTargetOp = fb.second - 1,
            nodes = nodes
        )
    }

    // Standard vertical row anchors (y0 = top, y3 = bottom carrier row)
    private const val R0 = 0.14f
    private const val R1 = 0.37f
    private const val R2 = 0.60f
    private const val R3 = 0.84f

    val ALL: Array<Dx7AlgorithmSpec> = arrayOf(
        // ALG 1: [2->1] + [6(fb)->5->4->3]
        alg(
            1, intArrayOf(1, 3),
            listOf(2 to 1, 6 to 5, 5 to 4, 4 to 3), 6 to 6,
            arrayOf(0.28f to R3, 0.28f to R2, 0.72f to R3, 0.72f to R2, 0.72f to R1, 0.72f to R0)
        ),
        // ALG 2: [2(fb)->1] + [6->5->4->3]
        alg(
            2, intArrayOf(1, 3),
            listOf(2 to 1, 6 to 5, 5 to 4, 4 to 3), 2 to 2,
            arrayOf(0.28f to R3, 0.28f to R2, 0.72f to R3, 0.72f to R2, 0.72f to R1, 0.72f to R0)
        ),
        // ALG 3: [3->2->1] + [6(fb)->5->4]
        alg(
            3, intArrayOf(1, 4),
            listOf(3 to 2, 2 to 1, 6 to 5, 5 to 4), 6 to 6,
            arrayOf(0.28f to R3, 0.28f to R2, 0.28f to R1, 0.72f to R3, 0.72f to R2, 0.72f to R1)
        ),
        // ALG 4: [3->2->1] + [6->5->4, fb 4->6]
        alg(
            4, intArrayOf(1, 4),
            listOf(3 to 2, 2 to 1, 6 to 5, 5 to 4), 4 to 6,
            arrayOf(0.28f to R3, 0.28f to R2, 0.28f to R1, 0.72f to R3, 0.72f to R2, 0.72f to R1)
        ),
        // ALG 5: [2->1] + [4->3] + [6(fb)->5] (Classic DX7 E.PIANO 1!)
        alg(
            5, intArrayOf(1, 3, 5),
            listOf(2 to 1, 4 to 3, 6 to 5), 6 to 6,
            arrayOf(0.20f to R3, 0.20f to R1, 0.50f to R3, 0.50f to R1, 0.80f to R3, 0.80f to R1)
        ),
        // ALG 6: [2->1] + [4->3] + [6->5, fb 5->6]
        alg(
            6, intArrayOf(1, 3, 5),
            listOf(2 to 1, 4 to 3, 6 to 5), 5 to 6,
            arrayOf(0.20f to R3, 0.20f to R1, 0.50f to R3, 0.50f to R1, 0.80f to R3, 0.80f to R1)
        ),
        // ALG 7: [2->1] + [(4 + 6(fb)->5)->3]
        alg(
            7, intArrayOf(1, 3),
            listOf(2 to 1, 4 to 3, 6 to 5, 5 to 3), 6 to 6,
            arrayOf(0.20f to R3, 0.20f to R2, 0.62f to R3, 0.48f to R2, 0.76f to R2, 0.76f to R0)
        ),
        // ALG 8: [2->1] + [(4(fb) + 6->5)->3]
        alg(
            8, intArrayOf(1, 3),
            listOf(2 to 1, 4 to 3, 6 to 5, 5 to 3), 4 to 4,
            arrayOf(0.20f to R3, 0.20f to R2, 0.62f to R3, 0.48f to R2, 0.76f to R2, 0.76f to R0)
        ),
        // ALG 9: [2(fb)->1] + [(4 + 6->5)->3]
        alg(
            9, intArrayOf(1, 3),
            listOf(2 to 1, 4 to 3, 6 to 5, 5 to 3), 2 to 2,
            arrayOf(0.20f to R3, 0.20f to R2, 0.62f to R3, 0.48f to R2, 0.76f to R2, 0.76f to R0)
        ),
        // ALG 10: [3(fb)->2->1] + [(5 + 6)->4]
        alg(
            10, intArrayOf(1, 4),
            listOf(3 to 2, 2 to 1, 5 to 4, 6 to 4), 3 to 3,
            arrayOf(0.24f to R3, 0.24f to R2, 0.24f to R0, 0.70f to R3, 0.58f to R1, 0.82f to R1)
        ),
        // ALG 11: [3->2->1] + [(5 + 6(fb))->4]
        alg(
            11, intArrayOf(1, 4),
            listOf(3 to 2, 2 to 1, 5 to 4, 6 to 4), 6 to 6,
            arrayOf(0.24f to R3, 0.24f to R2, 0.24f to R0, 0.70f to R3, 0.58f to R1, 0.82f to R1)
        ),
        // ALG 12: [2(fb)->1] + [(4 + 5 + 6)->3]
        alg(
            12, intArrayOf(1, 3),
            listOf(2 to 1, 4 to 3, 5 to 3, 6 to 3), 2 to 2,
            arrayOf(0.18f to R3, 0.18f to R1, 0.66f to R3, 0.46f to R1, 0.66f to R1, 0.86f to R1)
        ),
        // ALG 13: [2->1] + [(4 + 5 + 6(fb))->3]
        alg(
            13, intArrayOf(1, 3),
            listOf(2 to 1, 4 to 3, 5 to 3, 6 to 3), 6 to 6,
            arrayOf(0.18f to R3, 0.18f to R1, 0.66f to R3, 0.46f to R1, 0.66f to R1, 0.86f to R1)
        ),
        // ALG 14: [2->1] + [(5 + 6(fb))->4->3]
        alg(
            14, intArrayOf(1, 3),
            listOf(2 to 1, 5 to 4, 6 to 4, 4 to 3), 6 to 6,
            arrayOf(0.22f to R3, 0.22f to R2, 0.68f to R3, 0.68f to R2, 0.56f to R0, 0.80f to R0)
        ),
        // ALG 15: [2(fb)->1] + [(5 + 6)->4->3]
        alg(
            15, intArrayOf(1, 3),
            listOf(2 to 1, 5 to 4, 6 to 4, 4 to 3), 2 to 2,
            arrayOf(0.22f to R3, 0.22f to R2, 0.68f to R3, 0.68f to R2, 0.56f to R0, 0.80f to R0)
        ),
        // ALG 16: [(2 + 4->3 + 6(fb)->5)->1] (Slap Bass classic!)
        alg(
            16, intArrayOf(1),
            listOf(2 to 1, 4 to 3, 3 to 1, 6 to 5, 5 to 1), 6 to 6,
            arrayOf(0.50f to R3, 0.20f to R2, 0.50f to R2, 0.50f to R0, 0.80f to R2, 0.80f to R0)
        ),
        // ALG 17: [(2(fb) + 4->3 + 6->5)->1]
        alg(
            17, intArrayOf(1),
            listOf(2 to 1, 4 to 3, 3 to 1, 6 to 5, 5 to 1), 2 to 2,
            arrayOf(0.50f to R3, 0.20f to R2, 0.50f to R2, 0.50f to R0, 0.80f to R2, 0.80f to R0)
        ),
        // ALG 18: [(2 + 3(fb) + 6->5->4)->1]
        alg(
            18, intArrayOf(1),
            listOf(2 to 1, 3 to 1, 6 to 5, 5 to 4, 4 to 1), 3 to 3,
            arrayOf(0.45f to R3, 0.18f to R2, 0.45f to R2, 0.76f to R2, 0.76f to R1, 0.76f to R0)
        ),
        // ALG 19: [3->2->1] + [6(fb)->4 & 6(fb)->5] (FM Clavinet / Hyperpop!)
        alg(
            19, intArrayOf(1, 4, 5),
            listOf(3 to 2, 2 to 1, 6 to 4, 6 to 5), 6 to 6,
            arrayOf(0.22f to R3, 0.22f to R2, 0.22f to R0, 0.56f to R3, 0.82f to R3, 0.69f to R1)
        ),
        // ALG 20: [3(fb)->1 & 3(fb)->2] + [(5 + 6)->4]
        alg(
            20, intArrayOf(1, 2, 4),
            listOf(3 to 1, 3 to 2, 5 to 4, 6 to 4), 3 to 3,
            arrayOf(0.16f to R3, 0.40f to R3, 0.28f to R1, 0.72f to R3, 0.60f to R1, 0.84f to R1)
        ),
        // ALG 21: [3(fb)->1 & 3(fb)->2] + [6->4 & 6->5]
        alg(
            21, intArrayOf(1, 2, 4, 5),
            listOf(3 to 1, 3 to 2, 6 to 4, 6 to 5), 3 to 3,
            arrayOf(0.14f to R3, 0.36f to R3, 0.25f to R1, 0.62f to R3, 0.84f to R3, 0.73f to R1)
        ),
        // ALG 22: [2->1] + [6(fb)->3, 4, 5]
        alg(
            22, intArrayOf(1, 3, 4, 5),
            listOf(2 to 1, 6 to 3, 6 to 4, 6 to 5), 6 to 6,
            arrayOf(0.15f to R3, 0.15f to R1, 0.42f to R3, 0.64f to R3, 0.86f to R3, 0.64f to R1)
        ),
        // ALG 23: [1] + [3->2] + [6(fb)->4 & 6(fb)->5]
        alg(
            23, intArrayOf(1, 2, 4, 5),
            listOf(3 to 2, 6 to 4, 6 to 5), 6 to 6,
            arrayOf(0.14f to R3, 0.36f to R3, 0.36f to R1, 0.62f to R3, 0.86f to R3, 0.74f to R1)
        ),
        // ALG 24: [1] + [2] + [6(fb)->3, 4, 5]
        alg(
            24, intArrayOf(1, 2, 3, 4, 5),
            listOf(6 to 3, 6 to 4, 6 to 5), 6 to 6,
            arrayOf(0.12f to R3, 0.30f to R3, 0.50f to R3, 0.68f to R3, 0.86f to R3, 0.68f to R1)
        ),
        // ALG 25: [1] + [2] + [3] + [6(fb)->4 & 6(fb)->5]
        alg(
            25, intArrayOf(1, 2, 3, 4, 5),
            listOf(6 to 4, 6 to 5), 6 to 6,
            arrayOf(0.12f to R3, 0.30f to R3, 0.48f to R3, 0.68f to R3, 0.86f to R3, 0.77f to R1)
        ),
        // ALG 26: [1] + [3->2] + [(5 + 6(fb))->4]
        alg(
            26, intArrayOf(1, 2, 4),
            listOf(3 to 2, 5 to 4, 6 to 4), 6 to 6,
            arrayOf(0.15f to R3, 0.38f to R3, 0.38f to R1, 0.74f to R3, 0.62f to R1, 0.86f to R1)
        ),
        // ALG 27: [1] + [3(fb)->2] + [(5 + 6)->4]
        alg(
            27, intArrayOf(1, 2, 4),
            listOf(3 to 2, 5 to 4, 6 to 4), 3 to 3,
            arrayOf(0.15f to R3, 0.38f to R3, 0.38f to R1, 0.74f to R3, 0.62f to R1, 0.86f to R1)
        ),
        // ALG 28: [2->1] + [5(fb)->4->3] + [6]
        alg(
            28, intArrayOf(1, 3, 6),
            listOf(2 to 1, 5 to 4, 4 to 3), 5 to 5,
            arrayOf(0.20f to R3, 0.20f to R2, 0.52f to R3, 0.52f to R2, 0.52f to R0, 0.82f to R3)
        ),
        // ALG 29: [1] + [2] + [4->3] + [6(fb)->5]
        alg(
            29, intArrayOf(1, 2, 3, 5),
            listOf(4 to 3, 6 to 5), 6 to 6,
            arrayOf(0.14f to R3, 0.36f to R3, 0.60f to R3, 0.60f to R1, 0.84f to R3, 0.84f to R1)
        ),
        // ALG 30: [1] + [2] + [5(fb)->4->3] + [6]
        alg(
            30, intArrayOf(1, 2, 3, 6),
            listOf(5 to 4, 4 to 3), 5 to 5,
            arrayOf(0.14f to R3, 0.36f to R3, 0.62f to R3, 0.62f to R2, 0.62f to R0, 0.86f to R3)
        ),
        // ALG 31: [1] + [2] + [3] + [4] + [6(fb)->5]
        alg(
            31, intArrayOf(1, 2, 3, 4, 5),
            listOf(6 to 5), 6 to 6,
            arrayOf(0.12f to R3, 0.30f to R3, 0.48f to R3, 0.66f to R3, 0.84f to R3, 0.84f to R1)
        ),
        // ALG 32: [1] + [2] + [3] + [4] + [5] + [6(fb)] (6 parallel additive carriers!)
        alg(
            32, intArrayOf(1, 2, 3, 4, 5, 6),
            emptyList(), 6 to 6,
            arrayOf(0.10f to R3, 0.26f to R3, 0.42f to R3, 0.58f to R3, 0.74f to R3, 0.90f to R3)
        )
    )

    fun get(index0Based: Int): Dx7AlgorithmSpec = ALL[index0Based.coerceIn(0, 31)]
}
