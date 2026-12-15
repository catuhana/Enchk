package io.github.catuhana.enchk.rng

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

object SeedLatticeSolver {
    private const val DIM = 10
    private const val FLOAT_SCALE = (1 shl 24).toFloat()
    private const val FINAL_SEED_MULTIPLIER = 0x641598C21879L
    private const val FINAL_SEED_ADDEND = 0x60DD589D4B7EL
    private const val RADIUS_MARGIN = 1.00001

    private val BASIS = arrayOf(
        longArrayOf(-1195365115254L, -5679800731350L, 640106947018L, -3267137833878L, 5400936288522L, 2253073635242L, -2267191383990L, -1080258272534L, -5081056286838L, -116916971990L),
        longArrayOf(3852219222202L, -306865366438L, 157387531770L, -4345004733542L, 2368567782202L, 5842831762650L, 1678969706618L, 3409402619418L, -2720839930438L, 5465947000666L),
        longArrayOf(-1709322855552L, -106228001920L, 3300974070656L, -1254619593856L, 912335108992L, 3757312914304L, 519258827648L, -8895423569024L, -377728607360L, 5553745105792L),
        longArrayOf(-48315513555L, -3239213806851L, -2910249525811L, 3424471829917L, -7123823269267L, -952442780611L, -3140018279667L, 6265610694365L, -1918539735123L, 3755978919293L),
        longArrayOf(3393757322326L, 2848489262006L, 740397289750L, 2787016330358L, 4318953135574L, 3573202232630L, 5769831154326L, -3969342351882L, -7391184289962L, 2408721604278L),
        longArrayOf(2498816517101L, 123233195453L, -7743424965491L, 3550621036637L, -4817388373715L, 7109360631549L, 1125573595597L, -490181869155L, -1494558728595L, 1461372844093L),
        longArrayOf(-6043381991598L, 5221338831474L, 2515247681426L, 3850147591858L, 1731084775378L, -302688281870L, -2438146030L, 5171119720242L, -2297688684462L, -4553427387534L),
        longArrayOf(-6157071022542L, -6043381991598L, 5221338831474L, 2515247681426L, 3850147591858L, 1731084775378L, -302688281870L, -2438146030L, 5171119720242L, -2297688684462L),
        longArrayOf(4557812117558L, 846625291670L, -513957740298L, 5573572729430L, 2660867123638L, 2012518240022L, -4488601179530L, 1504239279062L, 2786450211638L, -7815165296490L),
        longArrayOf(3425470229575L, -2104617023049L, 9428110167591L, 395646708119L, -414038668281L, 5123338052983L, 4171680196071L, 3195229912407L, -5807819826233L, -4141864783561L)
    )

    private val ORIGIN = longArrayOf(
        0L,
        49720483695876L,
        137139456763464L,
        233987836661708L,
        14307911880080L,
        83935042429844L,
        145080971318744L,
        160613567801436L,
        33313044635424L,
        71300602445348L
    )

    private val mu = Array(DIM) { DoubleArray(DIM) }
    private val bStarNormSq = DoubleArray(DIM)
    private val bStarProj = Array(DIM) { DoubleArray(DIM) }

    init {
        val bStar = Array(DIM) { DoubleArray(DIM) }

        for (i in 0 until DIM) {
            for (d in 0 until DIM) {
                bStar[i][d] = BASIS[i][d].toDouble()
            }

            for (j in 0 until i) {
                var dot = 0.0
                for (d in 0 until DIM) {
                    dot += BASIS[i][d] * bStar[j][d]
                }

                val factor = dot / bStarNormSq[j]
                mu[i][j] = factor

                for (d in 0 until DIM) {
                    bStar[i][d] -= factor * bStar[j][d]
                }
            }

            var normSq = 0.0
            for (d in 0 until DIM) {
                normSq += bStar[i][d] * bStar[i][d]
            }

            bStarNormSq[i] = normSq

            for (d in 0 until DIM) {
                bStarProj[i][d] = bStar[i][d] / normSq
            }
        }
    }

    fun findSeeds(observations: FloatArray, maxError: Float): LongArray {
        require(observations.size == DIM) { "Expected $DIM observations, got ${observations.size}" }

        val lower = LongArray(DIM)
        val upper = LongArray(DIM)
        val target = DoubleArray(DIM)
        var radiusSq = 0.0

        for (i in 0 until DIM) {
            val minFloat = max(0f, observations[i] - maxError)
            val maxFloat = min(1f, observations[i] + maxError)
            if (minFloat >= maxFloat)
                return LongArray(0)

            val lo = (minFloat * FLOAT_SCALE).toLong() shl 24
            val hi = (maxFloat * FLOAT_SCALE).toLong() shl 24
            lower[i] = lo
            upper[i] = hi

            val mid = 0.5 * (lo + hi)
            val half = 0.5 * (hi - lo)
            target[i] = mid - ORIGIN[i]
            radiusSq += half * half
        }

        val maxDistSq = radiusSq * RADIUS_MARGIN
        val y = DoubleArray(DIM)

        for (i in 0 until DIM) {
            var proj = 0.0
            for (d in 0 until DIM) {
                proj += target[d] * bStarProj[i][d]
            }

            y[i] = proj
        }

        val results = ArrayList<Long>(2)
        val coeffs = LongArray(DIM)

        enumerate(DIM - 1, 0.0, maxDistSq, y, coeffs, lower, upper, results)

        return results.toLongArray()
    }

    private fun enumerate(
        k: Int,
        partialDistSq: Double,
        maxDistSq: Double,
        y: DoubleArray,
        coeffs: LongArray,
        lower: LongArray,
        upper: LongArray,
        results: MutableList<Long>
    ) {
        var centre = y[k]
        for (j in (k + 1) until DIM) {
            centre -= coeffs[j] * mu[j][k]
        }

        val span = sqrt(max(0.0, maxDistSq - partialDistSq) / bStarNormSq[k])
        val zMin = ceil(centre - span).toLong()
        val zMax = floor(centre + span).toLong()

        for (z in zMin..zMax) {
            val diff = z - centre
            val nextDistSq = partialDistSq + diff * diff * bStarNormSq[k]
            if (nextDistSq > maxDistSq)
                continue

            coeffs[k] = z

            if (k == 0) {
                var x0 = 0L
                var inBounds = true

                for (d in 0 until DIM) {
                    var value = ORIGIN[d]
                    for (j in 0 until DIM) {
                        value += coeffs[j] * BASIS[j][d]
                    }

                    if (value < lower[d] || value > upper[d]) {
                        inBounds = false
                        break
                    }

                    if (d == 0) {
                        x0 = value
                    }
                }

                if (inBounds) {
                    val finalSeed = (x0 * FINAL_SEED_MULTIPLIER + FINAL_SEED_ADDEND) and PlayerRng.MASK
                    results.add(finalSeed)
                }
            } else {
                enumerate(k - 1, nextDistSq, maxDistSq, y, coeffs, lower, upper, results)
            }
        }
    }
}
