// Port of Mzinga (https://github.com/jonthysell/Mzinga), Copyright (c) 2015-2025 Jon Thysell,
// used under the MIT License (see LICENSE-Mzinga.md).
// Translation and changes Copyright (c) 2026 Sergio Davies, licensed under the
// GNU General Public License version 3 or later (see LICENSE and NOTICE.md).
// SPDX-License-Identifier: GPL-3.0-or-later AND MIT

package io.github.sergiodavies.bughex.engine.ai

import io.github.sergiodavies.bughex.engine.BugType
import io.github.sergiodavies.bughex.engine.GameType

object BugTypeWeight {
    const val InPlayWeight = 0
    const val IsPinnedWeight = 1
    const val IsCoveredWeight = 2
    const val NoisyMoveWeight = 3
    const val QuietMoveWeight = 4
    const val FriendlyNeighborWeight = 5
    const val EnemyNeighborWeight = 6

    val names = arrayOf(
        "InPlayWeight", "IsPinnedWeight", "IsCoveredWeight", "NoisyMoveWeight",
        "QuietMoveWeight", "FriendlyNeighborWeight", "EnemyNeighborWeight",
    )
}

class MetricWeights {
    private val bugTypeWeights = DoubleArray(BugType.NumBugTypes * NumBugTypeWeights)

    fun get(bugType: Int, bugTypeWeight: Int): Double = bugTypeWeights[getKey(bugType, bugTypeWeight)]

    fun set(bugType: Int, bugTypeWeight: Int, value: Double) {
        bugTypeWeights[getKey(bugType, bugTypeWeight)] = value
    }

    /** Direct array access for the evaluation hot loop. */
    internal val raw: DoubleArray get() = bugTypeWeights

    fun clone(): MetricWeights {
        val c = MetricWeights()
        bugTypeWeights.copyInto(c.bugTypeWeights)
        return c
    }

    companion object {
        const val NumBugTypeWeights = 7

        private fun getKey(bugType: Int, bugTypeWeight: Int): Int = (bugType * NumBugTypeWeights) + bugTypeWeight

        /** Parses the body of a MetricWeights XML element: <BugType.Weight>value</BugType.Weight> lines. */
        fun parseXmlBody(body: String): MetricWeights {
            val mw = MetricWeights()
            val element = Regex("""<([A-Za-z]+)\.([A-Za-z]+)>\s*([^<]+?)\s*</\1\.\2>""")
            for (m in element.findAll(body)) {
                val bugType = BugType.parse(m.groupValues[1])
                val weight = BugTypeWeight.names.indexOf(m.groupValues[2])
                if (bugType >= 0 && weight >= 0) {
                    val value = m.groupValues[3].toDouble()
                    // Mzinga adds to the existing value, so repeated keys sum
                    mw.set(bugType, weight, value + mw.get(bugType, weight))
                }
            }
            return mw
        }
    }
}

/** Options of Mzinga's GameAIConfig. Null means "use Mzinga's default". */
class GameAIConfig(
    val startMetricWeights: MetricWeights? = null,
    val endMetricWeights: MetricWeights? = null,
    val maxBranchingFactor: Int? = null,
    val quiescentSearchMaxDepth: Int? = null,
    val transpositionTableSizeMB: Int? = null,
    val useNullAspirationWindow: Boolean? = null,
) {
    companion object {
        const val DefaultMaxBranchingFactor = 256 // To prevent search explosion
        const val DefaultQuiescentSearchMaxDepth = 6 // To prevent runaway stack overflows
        const val DefaultTranspositionTableSizeMB = 2
        const val DefaultUseNullAspirationWindow = true
    }
}

/**
 * The AI part of Mzinga's EngineConfig, loaded from Mzinga's DefaultEngineConfig.xml
 * (shipped unchanged as a resource). Holds the trained evaluation weights for each game type.
 */
class EngineConfig private constructor(
    val transpositionTableSizeMB: Int?,
    private val metricWeightSet: Map<GameType, Array<MetricWeights?>>,
) {
    /**
     * Port of EngineConfig.GetMetricWeights. Mzinga overwrites the Base entry in place when an
     * expansion game type is requested (so a later Base game in the same engine process would use
     * the expansion's weights); this version copies the array instead.
     */
    fun getMetricWeights(gameType: GameType): Array<MetricWeights?> {
        val result = metricWeightSet[GameType.Base]?.copyOf() ?: arrayOfNulls(2)
        if (gameType != GameType.Base) {
            metricWeightSet[gameType]?.let { mw ->
                result[0] = mw[0] ?: result[0]
                result[1] = mw[1] ?: result[1]
            }
        }
        return result
    }

    /** The stronger search ([StrongAI]) with this game type's trained weights. */
    fun getStrongAI(gameType: GameType, transpositionTableSizeMB: Int = 32): StrongAI {
        val mw = getMetricWeights(gameType)
        // The inner GameAI only scores positions: its own transposition table stays unused
        return StrongAI(GameAIConfig(startMetricWeights = mw[0], endMetricWeights = mw[1], transpositionTableSizeMB = 1), transpositionTableSizeMB)
    }

    fun getGameAI(
        gameType: GameType,
        transpositionTableSizeMB: Int? = this.transpositionTableSizeMB,
        quiescentSearchMaxDepth: Int? = null,
        maxBranchingFactor: Int? = null,
    ): GameAI {
        val mw = getMetricWeights(gameType)
        return GameAI(
            GameAIConfig(
                startMetricWeights = mw[0],
                endMetricWeights = mw[1],
                maxBranchingFactor = maxBranchingFactor,
                quiescentSearchMaxDepth = quiescentSearchMaxDepth,
                transpositionTableSizeMB = transpositionTableSizeMB,
            ),
        )
    }

    companion object {
        fun parse(xml: String): EngineConfig {
            val ttSize = Regex("""<TranspositionTableSizeMB>\s*(\d+)\s*</TranspositionTableSizeMB>""")
                .find(xml)?.groupValues?.get(1)?.toInt()?.coerceIn(0, 1024)

            val set = LinkedHashMap<GameType, Array<MetricWeights?>>()
            val block = Regex("""<(StartMetricWeights|EndMetricWeights|MetricWeights)(?:\s+GameType="([^"]*)")?\s*>(.*?)</\1>""", RegexOption.DOT_MATCHES_ALL)
            for (m in block.findAll(xml)) {
                // Mzinga: an unparseable or missing GameType attribute yields GameType.INVALID
                val gameType = GameType.parse(m.groupValues[2]) ?: continue
                val weights = MetricWeights.parseXmlBody(m.groupValues[3])
                val entry = set.getOrPut(gameType) { arrayOfNulls(2) }
                when (m.groupValues[1]) {
                    "StartMetricWeights" -> entry[0] = weights
                    "EndMetricWeights" -> entry[1] = weights
                    "MetricWeights" -> {
                        entry[0] = weights
                        entry[1] = weights.clone()
                    }
                }
            }
            return EngineConfig(ttSize, set)
        }

        fun loadDefault(): EngineConfig {
            val stream = EngineConfig::class.java.getResourceAsStream("/io/github/sergiodavies/bughex/engine/DefaultEngineConfig.xml")
                ?: error("DefaultEngineConfig.xml resource not found")
            return parse(stream.bufferedReader(Charsets.UTF_8).use { it.readText() })
        }
    }
}
