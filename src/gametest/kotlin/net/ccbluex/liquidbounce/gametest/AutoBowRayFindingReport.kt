/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * LiquidBounce is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with LiquidBounce. If not, see <https://www.gnu.org/licenses/>.
 */
package net.ccbluex.liquidbounce.gametest

import net.ccbluex.liquidbounce.utils.client.logger
import java.util.Locale
import kotlin.math.abs

internal enum class ShotOutcome {
    HIT,
    WALL_HIT,
    MISS,
    NO_SOLUTION,
    TRUE_NEGATIVE,
    FALSE_POSITIVE,
}

internal data class ScenarioResult(
    val scenario: RayFindingScenario,
    val standardOutcome: ShotOutcome,
    val standardMissDist: Double?,
    val verifiedOutcome: ShotOutcome,
    val verifiedMissDist: Double?,
)

internal fun logEvaluationReport(results: List<ScenarioResult>) {
    val sb = StringBuilder()
    sb.appendLine()
    sb.appendLine("====================================================================================")
    sb.appendLine(" AUTO-BOW RAY-FINDING EVALUATION REPORT (Perfect PositionExtrapolation, 0.0 Spread) ")
    sb.appendLine("====================================================================================")
    sb.appendLine(
        String.format(
            Locale.ROOT,
            "%-24s | %-18s | %-18s | %s",
            "Category",
            "Standard Calc",
            "VerifyHitResult",
            "Std Breakdown (H/W/M/N)",
        )
    )
    sb.appendLine("------------------------------------------------------------------------------------")

    appendCategoryRows(sb, results)
    appendOverallRows(sb, results)
    appendFailures(sb, results)

    val report = sb.toString()
    logger.info(report)
    println(report)
}


private fun appendCategoryRows(sb: StringBuilder, results: List<ScenarioResult>) {
    for (cat in ScenarioCategory.entries) {
        val catResults = results.filter { it.scenario.category == cat }
        if (catResults.isEmpty()) continue

        if (cat.solvable) {
            val stdHits = catResults.count { it.standardOutcome == ShotOutcome.HIT }
            val stdWall = catResults.count { it.standardOutcome == ShotOutcome.WALL_HIT }
            val stdMiss = catResults.count { it.standardOutcome == ShotOutcome.MISS }
            val stdNone = catResults.count { it.standardOutcome == ShotOutcome.NO_SOLUTION }
            val verHits = catResults.count { it.verifiedOutcome == ShotOutcome.HIT }
            sb.appendLine(
                String.format(
                    Locale.ROOT,
                    "%-24s | %2d/%-2d (%5.1f%%)    | %2d/%-2d (%5.1f%%)    | H:%-2d W:%-2d M:%-2d N:%-2d",
                    cat.label,
                    stdHits,
                    catResults.size,
                    pct(stdHits, catResults.size),
                    verHits,
                    catResults.size,
                    pct(verHits, catResults.size),
                    stdHits,
                    stdWall,
                    stdMiss,
                    stdNone,
                )
            )
        } else {
            val verTn = catResults.count { it.verifiedOutcome == ShotOutcome.TRUE_NEGATIVE }
            val verFp = catResults.count { it.verifiedOutcome == ShotOutcome.FALSE_POSITIVE }
            sb.appendLine(
                String.format(
                    Locale.ROOT,
                    "%-24s | %-18s | %2d/%-2d (%5.1f%%)    | TN:%-2d FP:%-2d (Rejection)",
                    cat.label,
                    "N/A (ThroughWalls)",
                    verTn,
                    catResults.size,
                    pct(verTn, catResults.size),
                    verTn,
                    verFp,
                )
            )
        }
    }
}

private fun appendOverallRows(sb: StringBuilder, results: List<ScenarioResult>) {
    val solvableResults = results.filter { it.scenario.category.solvable }
    val blockedResults = results.filter { !it.scenario.category.solvable }

    val totalStdHits = solvableResults.count { it.standardOutcome == ShotOutcome.HIT }
    val totalVerHits = solvableResults.count { it.verifiedOutcome == ShotOutcome.HIT }
    val totalBlockedTn = blockedResults.count { it.verifiedOutcome == ShotOutcome.TRUE_NEGATIVE }
    val totalVerCorrect = totalVerHits + totalBlockedTn

    sb.appendLine("------------------------------------------------------------------------------------")
    sb.appendLine(
        String.format(
            Locale.ROOT,
            "OVERALL SOLVABLE (%2d)    | %2d/%-2d (%5.1f%%)    | %2d/%-2d (%5.1f%%)",
            solvableResults.size,
            totalStdHits,
            solvableResults.size,
            pct(totalStdHits, solvableResults.size),
            totalVerHits,
            solvableResults.size,
            pct(totalVerHits, solvableResults.size),
        )
    )
    sb.appendLine(
        String.format(
            Locale.ROOT,
            "OVERALL COMBINED (%2d)    | %-18s | %2d/%-2d (%5.1f%%)",
            results.size,
            "-",
            totalVerCorrect,
            results.size,
            pct(totalVerCorrect, results.size),
        )
    )
    sb.appendLine("====================================================================================")
}

private fun appendFailures(sb: StringBuilder, results: List<ScenarioResult>) {
    val failures = results.filter { r ->
        if (r.scenario.category.solvable) {
            r.standardOutcome != ShotOutcome.HIT || r.verifiedOutcome != ShotOutcome.HIT
        } else {
            r.verifiedOutcome != ShotOutcome.TRUE_NEGATIVE
        }
    }
    if (failures.isNotEmpty()) {
        sb.appendLine("Detailed Failures (${failures.size}):")
        for (f in failures) {
            val stdDistStr = f.standardMissDist?.takeIf { it.isFinite() && abs(it) > 0.0 }
                ?.let { String.format(Locale.ROOT, " (minDist=%.2fb)", it) } ?: ""
            val verDistStr = f.verifiedMissDist?.takeIf { it.isFinite() && abs(it) > 0.0 }
                ?.let { String.format(Locale.ROOT, " (minDist=%.2fb)", it) } ?: ""
            sb.appendLine(
                String.format(
                    Locale.ROOT,
                    "  [%-20s] %-32s | Std=%-11s%-18s | Ver=%-14s%s",
                    f.scenario.category.name,
                    f.scenario.name,
                    f.standardOutcome.name,
                    stdDistStr,
                    f.verifiedOutcome.name,
                    verDistStr,
                )
            )
        }
        sb.appendLine("====================================================================================")
    }
}

private fun pct(part: Int, total: Int): Double = if (total == 0) 0.0 else (part * 100.0) / total
