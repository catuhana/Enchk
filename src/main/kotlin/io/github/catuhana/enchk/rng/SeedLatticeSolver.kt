package io.github.catuhana.enchk.rng

import kotlin.math.*

object SeedLatticeSolver {
    private const val DIMENSION = 10
    private const val FLOAT_SCALE = (1 shl 24).toFloat()
    private const val FINAL_SEED_MULTIPLIER = 0x641598C21879L
    private const val FINAL_SEED_ADDEND = 0x60DD589D4B7EL
    private const val RADIUS_MARGIN = 1.00001

    private val BASIS = arrayOf(
        longArrayOf(
            -1195365115254L,
            -5679800731350L,
            640106947018L,
            -3267137833878L,
            5400936288522L,
            2253073635242L,
            -2267191383990L,
            -1080258272534L,
            -5081056286838L,
            -116916971990L
        ),
        longArrayOf(
            3852219222202L,
            -306865366438L,
            157387531770L,
            -4345004733542L,
            2368567782202L,
            5842831762650L,
            1678969706618L,
            3409402619418L,
            -2720839930438L,
            5465947000666L
        ),
        longArrayOf(
            -1709322855552L,
            -106228001920L,
            3300974070656L,
            -1254619593856L,
            912335108992L,
            3757312914304L,
            519258827648L,
            -8895423569024L,
            -377728607360L,
            5553745105792L
        ),
        longArrayOf(
            -48315513555L,
            -3239213806851L,
            -2910249525811L,
            3424471829917L,
            -7123823269267L,
            -952442780611L,
            -3140018279667L,
            6265610694365L,
            -1918539735123L,
            3755978919293L
        ),
        longArrayOf(
            3393757322326L,
            2848489262006L,
            740397289750L,
            2787016330358L,
            4318953135574L,
            3573202232630L,
            5769831154326L,
            -3969342351882L,
            -7391184289962L,
            2408721604278L
        ),
        longArrayOf(
            2498816517101L,
            123233195453L,
            -7743424965491L,
            3550621036637L,
            -4817388373715L,
            7109360631549L,
            1125573595597L,
            -490181869155L,
            -1494558728595L,
            1461372844093L
        ),
        longArrayOf(
            -6043381991598L,
            5221338831474L,
            2515247681426L,
            3850147591858L,
            1731084775378L,
            -302688281870L,
            -2438146030L,
            5171119720242L,
            -2297688684462L,
            -4553427387534L
        ),
        longArrayOf(
            -6157071022542L,
            -6043381991598L,
            5221338831474L,
            2515247681426L,
            3850147591858L,
            1731084775378L,
            -302688281870L,
            -2438146030L,
            5171119720242L,
            -2297688684462L
        ),
        longArrayOf(
            4557812117558L,
            846625291670L,
            -513957740298L,
            5573572729430L,
            2660867123638L,
            2012518240022L,
            -4488601179530L,
            1504239279062L,
            2786450211638L,
            -7815165296490L
        ),
        longArrayOf(
            3425470229575L,
            -2104617023049L,
            9428110167591L,
            395646708119L,
            -414038668281L,
            5123338052983L,
            4171680196071L,
            3195229912407L,
            -5807819826233L,
            -4141864783561L
        )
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

    private val gramSchmidtCoefficients = Array(DIMENSION) { DoubleArray(DIMENSION) }
    private val orthogonalNormSquared = DoubleArray(DIMENSION)
    private val orthogonalProjection = Array(DIMENSION) { DoubleArray(DIMENSION) }

    init {
        val orthogonalBasis = Array(DIMENSION) { DoubleArray(DIMENSION) }

        for (i in 0 until DIMENSION) {
            for (d in 0 until DIMENSION) {
                orthogonalBasis[i][d] = BASIS[i][d].toDouble()
            }

            for (j in 0 until i) {
                var dotProduct = 0.0
                for (d in 0 until DIMENSION) {
                    dotProduct += BASIS[i][d] * orthogonalBasis[j][d]
                }

                val factor = dotProduct / orthogonalNormSquared[j]
                gramSchmidtCoefficients[i][j] = factor

                for (d in 0 until DIMENSION) {
                    orthogonalBasis[i][d] -= factor * orthogonalBasis[j][d]
                }
            }

            var normSquared = 0.0
            for (d in 0 until DIMENSION) {
                normSquared += orthogonalBasis[i][d] * orthogonalBasis[i][d]
            }

            orthogonalNormSquared[i] = normSquared

            for (d in 0 until DIMENSION) {
                orthogonalProjection[i][d] = orthogonalBasis[i][d] / normSquared
            }
        }
    }

    fun findSeeds(observations: FloatArray, maxError: Float): LongArray {
        require(observations.size == DIMENSION) { "Expected $DIMENSION observations, got ${observations.size}" }

        val lower = LongArray(DIMENSION)
        val upper = LongArray(DIMENSION)
        val target = DoubleArray(DIMENSION)
        var radiusSquared = 0.0

        for (i in 0 until DIMENSION) {
            val minFloat = max(0f, observations[i] - maxError)
            val maxFloat = min(1f, observations[i] + maxError)
            if (minFloat >= maxFloat)
                return LongArray(0)

            val lowerBound = (minFloat * FLOAT_SCALE).toLong() shl 24
            val upperBound = (maxFloat * FLOAT_SCALE).toLong() shl 24
            lower[i] = lowerBound
            upper[i] = upperBound

            val midpoint = 0.5 * (lowerBound + upperBound)
            val halfWidth = 0.5 * (upperBound - lowerBound)
            target[i] = midpoint - ORIGIN[i]
            radiusSquared += halfWidth * halfWidth
        }

        val maxDistanceSquared = radiusSquared * RADIUS_MARGIN
        val projectedTarget = DoubleArray(DIMENSION)

        for (i in 0 until DIMENSION) {
            var projection = 0.0
            for (d in 0 until DIMENSION) {
                projection += target[d] * orthogonalProjection[i][d]
            }

            projectedTarget[i] = projection
        }

        val results = ArrayList<Long>(2)
        val coefficients = LongArray(DIMENSION)

        enumerate(DIMENSION - 1, 0.0, maxDistanceSquared, projectedTarget, coefficients, lower, upper, results)

        return results.toLongArray()
    }

    private fun enumerate(
        level: Int,
        partialDistanceSquared: Double,
        maxDistanceSquared: Double,
        projectedTarget: DoubleArray,
        coefficients: LongArray,
        lower: LongArray,
        upper: LongArray,
        results: MutableList<Long>
    ) {
        var centre = projectedTarget[level]
        for (j in (level + 1) until DIMENSION) {
            centre -= coefficients[j] * gramSchmidtCoefficients[j][level]
        }

        val span = sqrt(max(0.0, maxDistanceSquared - partialDistanceSquared) / orthogonalNormSquared[level])
        val minCoefficient = ceil(centre - span).toLong()
        val maxCoefficient = floor(centre + span).toLong()

        for (candidate in minCoefficient..maxCoefficient) {
            val offset = candidate - centre
            val nextDistanceSquared = partialDistanceSquared + offset * offset * orthogonalNormSquared[level]
            if (nextDistanceSquared > maxDistanceSquared)
                continue

            coefficients[level] = candidate

            if (level == 0) {
                var initialSeed = 0L
                var inBounds = true

                for (d in 0 until DIMENSION) {
                    var value = ORIGIN[d]
                    for (j in 0 until DIMENSION) {
                        value += coefficients[j] * BASIS[j][d]
                    }

                    if (value < lower[d] || value > upper[d]) {
                        inBounds = false
                        break
                    }

                    if (d == 0) {
                        initialSeed = value
                    }
                }

                if (inBounds) {
                    val finalSeed = (initialSeed * FINAL_SEED_MULTIPLIER + FINAL_SEED_ADDEND) and PlayerRng.MASK
                    results.add(finalSeed)
                }
            } else {
                enumerate(
                    level - 1,
                    nextDistanceSquared,
                    maxDistanceSquared,
                    projectedTarget,
                    coefficients,
                    lower,
                    upper,
                    results
                )
            }
        }
    }
}
