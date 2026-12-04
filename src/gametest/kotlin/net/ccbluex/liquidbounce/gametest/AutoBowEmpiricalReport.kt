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

internal data class DualTargetCaseResult(
    val name: String,
    val expectedFrontId: Int,
    val selectedId: Int?,
    val frontDistance: Double,
    val backDistance: Double,
) {
    val pickedFront: Boolean get() = selectedId == expectedFrontId
    val pickedBack: Boolean get() = selectedId != null && selectedId != expectedFrontId
}

internal data class OrthogonalShotResult(
    val name: String,
    val distanceZ: Double,
    val speedX: Double,
    val hit: Boolean,
    val signedLateralError: Double,
    val clientPosLagX: Double,
    val rotationLagDeg: Double,
    val chargeTicks: Int,
)

internal fun logEmpiricalReport(
    obs1: List<DualTargetCaseResult>,
    obs2: List<OrthogonalShotResult>,
) {
    val sb = StringBuilder()
    sb.appendLine()
    sb.appendLine("==========================================================================================")
    sb.appendLine(" AUTOBOW EMPIRICAL REPLICATION REPORT ")
    sb.appendLine("==========================================================================================")
    appendObservation1(sb, obs1)
    appendObservation2(sb, obs2)
    sb.appendLine("==========================================================================================")
    val text = sb.toString()
    logger.info(text)
    println(text)
}

private fun appendObservation1(sb: StringBuilder, obs1: List<DualTargetCaseResult>) {
    sb.appendLine("OBSERVATION 1: Two Standing Targets in Line (Front vs Back)")
    sb.appendLine("------------------------------------------------------------------------------------------")
    val frontCount = obs1.count { it.pickedFront }
    val backCount = obs1.count { it.pickedBack }
    for (r in obs1) {
        val verdict = when {
            r.pickedFront -> "FRONT (OK)"
            r.pickedBack -> "BACK  (BUG!)"
            else -> "NONE"
        }
        sb.appendLine(
            String.format(
                Locale.ROOT,
                "  %-36s | Front=%.0fm Back=%.0fm | Selected=%s",
                r.name,
                r.frontDistance,
                r.backDistance,
                verdict,
            )
        )
    }
    sb.appendLine(
        String.format(
            Locale.ROOT,
            "  Summary Obs 1: Front=%d/%d (%.1f%%), Back(Bug)=%d/%d",
            frontCount,
            obs1.size,
            frontCount * 100.0 / obs1.size,
            backCount,
            obs1.size,
        )
    )
}

private fun appendObservation2(sb: StringBuilder, obs2: List<OrthogonalShotResult>) {
    sb.appendLine("------------------------------------------------------------------------------------------")
    sb.appendLine("OBSERVATION 2: Orthogonally Moving Target (Real ModuleAutoBow + AutoShoot + Server Arrow)")
    sb.appendLine("------------------------------------------------------------------------------------------")
    val orthoOnly = obs2.filter { it.speedX != 0.0 }
    val orthoHits = orthoOnly.count { it.hit }
    for (r in obs2) {
        val status = if (r.hit) "HIT " else "MISS"
        sb.appendLine(
            String.format(
                Locale.ROOT,
                "  %-36s | %s | latErr=%+6.2fb | clientLag=%+5.2fb | rotLag=%5.2f° | charge=%dt",
                r.name,
                status,
                r.signedLateralError,
                r.clientPosLagX,
                r.rotationLagDeg,
                r.chargeTicks,
            )
        )
    }
    sb.appendLine(
        String.format(
            Locale.ROOT,
            "  Summary Obs 2 (Orthogonal only): %d/%d (%.1f%%)",
            orthoHits,
            orthoOnly.size,
            if (orthoOnly.isEmpty()) 0.0 else orthoHits * 100.0 / orthoOnly.size,
        )
    )
}
