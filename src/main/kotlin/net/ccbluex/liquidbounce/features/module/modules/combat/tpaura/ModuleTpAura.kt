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
package net.ccbluex.liquidbounce.features.module.modules.combat.tpaura

import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap
import net.ccbluex.agent.math.BlockPos
import net.ccbluex.agent.math.Vec3 as AgentVec3
import net.ccbluex.agent.navigation.teleport.Options
import net.ccbluex.agent.navigation.teleport.Pacing
import net.ccbluex.agent.navigation.teleport.Teleport
import net.ccbluex.agent.pathfinder.route.Outcome
import net.ccbluex.agent.pathfinder.teleport.Route
import net.ccbluex.agent.pathfinder.terrain.Terrain
import net.ccbluex.agent.v26_3.live
import net.ccbluex.agent.v26_3.toAgent
import net.ccbluex.agent.v26_3.toMinecraft
import net.ccbluex.agent.world.Mechanics
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.EventManager
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.RotationUpdateEvent
import net.ccbluex.liquidbounce.event.events.TpAuraStatusEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.RotationsValueGroup
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.utils.raytraceBox
import net.ccbluex.liquidbounce.utils.block.SwingMode
import net.ccbluex.liquidbounce.utils.clicking.Clicker
import net.ccbluex.liquidbounce.utils.combat.TargetPriority
import net.ccbluex.liquidbounce.utils.combat.TargetSelector
import net.ccbluex.liquidbounce.utils.combat.attackEntity
import net.ccbluex.liquidbounce.utils.entity.getEyePositionAt
import net.ccbluex.liquidbounce.utils.entity.ping
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.ccbluex.liquidbounce.utils.math.fma
import net.ccbluex.liquidbounce.utils.navigation.teleport.StepsValueGroup
import net.ccbluex.liquidbounce.utils.navigation.teleport.TeleportManager
import net.ccbluex.liquidbounce.utils.network.sendPacketSilently
import net.ccbluex.liquidbounce.utils.raytracing.hasLineOfSight
import net.ccbluex.liquidbounce.utils.render.route.RouteEvents
import net.ccbluex.liquidbounce.utils.render.route.RouteRenderer
import net.ccbluex.liquidbounce.utils.render.route.RouteView
import net.minecraft.SharedConstants
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.phys.Vec3
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sqrt

/**
 * TpAura
 *
 * Teleports next to enemies, attacks them, then returns or stays.
 */
@Suppress("TooManyFunctions")
object ModuleTpAura : ClientModule("TpAura", ModuleCategories.COMBAT, disableOnQuit = true) {

    private val rangeValue = float("Range", 30f, 6f..100f, "blocks")
    private val range by rangeValue

    private val targetSelector = tree(TargetSelector(TargetPriority.DISTANCE, rangeValue))
    private val airTargets by targetSelector.boolean("AirTargets", false)

    private val manual = tree(TpAuraAttackManually(this, { tickCount }) {
        phase != Phase.ATTACK && phase != Phase.APPROACH && phase != Phase.RETURN &&
            tickCount >= restUntil && engagement != null
    })
    private val prediction = tree(TpAuraPrediction(this))

    private val afterAttack by enumChoice("AfterAttack", AfterAttack.RETURN)
    private val swings by int("Swings", 1, 1..10, "swings")

    private val throughWall = tree(object : ToggleableValueGroup(this@ModuleTpAura, "ThroughWall", false) {
        val range by float("Range", 2f, 0f..6f, "blocks")
    })

    private val swingMode by enumChoice("Swing", SwingMode.DO_NOT_HIDE)
    private val landingSide by enumChoice("LandingSide", TpAuraLandingSide.ANY)
    private val landingDistance by float("LandingDistance", 3f, 1f..8f, "blocks")

    private val clicker = tree(Clicker(this, mc.options.keyAttack))
    private val attackWithoutLooking by boolean("AttackWithoutLooking", false)
    private val fallbackReturn by boolean("FallbackReturn", false)
    private val spoofOnGround by boolean("SpoofOnGround", false)

    private val rotations = tree(RotationsValueGroup(this, combatSpecific = true))
    private val steps = tree(StepsValueGroup { spoofOnGround })
    private val soundHints = tree(TpAuraSoundHints(this))

    private val view = RouteView().apply {
        ghost = { partialTicks ->
            TeleportManager.teleports.serverPosition(TeleportManager.owner(this@ModuleTpAura), partialTicks)
                ?.toMinecraft()
        }
    }
    private val trip = TeleportManager.trip(this, steps, RouteEvents(view))

    init {
        tree(RouteRenderer(this, view))
    }

    private enum class AfterAttack(override val tag: String) : Tagged {
        RETURN("Return"),
        STAY("Stay"),
    }

    private enum class Phase { IDLE, ROUTING, READY, APPROACH, ATTACK, RETURN }

    private class Engagement(val target: LivingEntity, var holdLeft: Int) {
        var route: Route? = null
        var retries = 0
        var repins = 0
        var idleTicks = 0
        var goals: List<BlockPos> = emptyList()
        var triggerRefreshUsed = false
    }

    private var phase = Phase.IDLE
    private var engagement: Engagement? = null
    private var aimTarget: LivingEntity? = null
    private var tickCount = 0
    private var restUntil = 0
    private var reachEra = TpAuraReachEra.ATTRIBUTE_THREE

    private val unreachable = Int2IntOpenHashMap()
    private val lastOutbound = ArrayList<AgentVec3>()

    private var searchStartedTick = 0
    private var flightAvg = 1.0

    private val returnLegs = TpAuraReturn(
        trip,
        view,
        lastOutbound,
        { steps.options().stepLength },
        ::dispatchRoute,
        ::requestSearch,
    )

    private val hits = TpAuraHits(soundHints)
    @Volatile
    private var isSetbackPending = false
    private var lastStatus: TpAuraStatusEvent? = null

    private val maxRouteLength: Double
        get() = range * 2.0

    private val maxReach: Double
        get() = reachEra.maxReach

    private val throughWallRange: Double?
        get() = if (throughWall.enabled) throughWall.range.toDouble() else null

    private val engagedId: Int
        get() = engagement?.target?.id ?: 0

    private val reach: Double
        get() = (maxReach - REACH_MARGIN).coerceAtLeast(0.5)

    private val standRadius: Double
        get() = min(landingDistance.toDouble(), maxReach - REACH_MARGIN).coerceAtLeast(0.9)

    private val fallbackRadius: Double
        get() = maxReach - REACH_MARGIN

    private val liveEngagement: Engagement?
        get() = engagement?.takeIf { targetSelector.validate(it.target, checkHurtTime = false) }

    override fun onEnabled() {
        reachEra = TpAuraReachEra.detect()
    }

    override fun onDisabled() {
        TeleportManager.teleports.undo(TeleportManager.owner(this))
        reset()
        unreachable.clear()
        hits.clear()
        publishStatus(clear = true)
    }

    @Suppress("unused")
    private val worldChangeHandler = handler<WorldChangeEvent> {
        reset()
        unreachable.clear()
        hits.clear()
    }

    @Suppress("unused")
    private val hurtHandler = handler<PacketEvent>(priority = EventPriorityConvention.READ_FINAL_STATE) { event ->
        if (event.origin != TransferOrigin.INCOMING) return@handler
        val watched = hits.watchId
        if (watched == 0 || hits.hurts.size >= 8) return@handler

        val hurtId = when (val packet = event.packet) {
            is ClientboundDamageEventPacket -> if (TpAuraHits.isHitFromUs(packet)) packet.entityId else null
            is ClientboundEntityEventPacket ->
                if (TpAuraHits.isLegacyHurt(packet)) packet.getEntity(world)?.id else null
            else -> null
        }
        if (hurtId == watched) {
            hits.hurts.add(hurtId)
        }
    }

    @Suppress("unused")
    private val setbackHandler = handler<PacketEvent>(priority = EventPriorityConvention.FIRST_PRIORITY) { event ->
        if (event.origin == TransferOrigin.INCOMING &&
            event.packet is ClientboundPlayerPositionPacket &&
            trip.run != null
        ) {
            isSetbackPending = true
        }
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        tickCount++
        prediction.spray.tick(tickCount)

        if (player.isDeadOrDying || player.isSpectator || player.isPassenger) {
            if (phase == Phase.RETURN) {
                TeleportManager.teleports.undo(TeleportManager.owner(this@ModuleTpAura))
                reset()
            } else {
                leave()
            }
            publishStatus()
            return@handler
        }

        aimTarget?.takeIf { !it.isRemoved }?.let { prediction.sample(it, tickCount) }
        updateProbePreview()
        hits.drain(tickCount, engagedId)
        if (isSetbackPending) {
            isSetbackPending = false
            soundHints.play(soundHints.serverSetback, tickCount)
        }
        if (tickCount > hits.waitUntil) {
            hits.settle(tickCount, engagedId)
        }

        when (phase) {
            Phase.IDLE -> engage()
            Phase.ROUTING -> route()
            Phase.READY -> launch()
            Phase.APPROACH -> approach()
            Phase.ATTACK -> attack()
            Phase.RETURN -> if (!returnLegs.tick()) phase = Phase.IDLE
        }
        publishStatus()
    }

    @Suppress("unused")
    private val rotationUpdateHandler = handler<RotationUpdateEvent> {
        if (attackWithoutLooking) return@handler
        if (manual.enabled && !manual.isTriggered) return@handler

        val engagement = engagement ?: return@handler
        val feet = when (phase) {
            Phase.READY, Phase.APPROACH -> engagement.route?.destination?.toMinecraft()
            Phase.ATTACK -> trip.position.toMinecraft()
            else -> null
        } ?: return@handler

        val eyes = player.getEyePositionAt(feet)
        val box = engagement.target.boundingBox
        val rotation = raytraceBox(
            eyes = eyes,
            box = box,
            range = reach,
            wallsRange = if (throughWall.enabled) throughWall.range.toDouble() else 0.0,
        )?.rotation ?: Rotation.lookingAt(box.center, eyes)

        rotations.rotateTo(rotation, Priority.IMPORTANT_FOR_USAGE_2, engagement.target)
    }

    private fun engage() {
        if (tickCount < restUntil || !trip.isAvailable || (1..5).none(clicker::canAttackAt)) return
        if (unreachable.size > 32) unreachable.int2IntEntrySet().removeIf { it.intValue <= tickCount }

        val origin = trip.position
        val target = targetSelector.targets().firstOrNull { unreachable.getOrDefault(it.id, 0) <= tickCount }
        engagement = target?.let { Engagement(it, swings) }
        if (target == null) {
            view.clear()
            return
        }

        view.target = target
        aimTarget = target
        prediction.sample(target, tickCount)
        manual.resetTrigger()

        if (!manual.enabled &&
            reachEra.isInReach(origin.toMinecraft(), target, throughWallRange, landingDistance.toDouble())
        ) {
            startAttack()
            return
        }

        val goals = findGoals(target, origin)
        if (goals.isEmpty()) {
            fail(target)
        } else {
            requestRoute(origin, goals)
        }
    }

    private fun requestRoute(origin: AgentVec3, goals: List<BlockPos>) {
        trip.options = steps.options()
        searchStartedTick = tickCount
        val engagement = engagement ?: return
        engagement.goals = goals

        if (steps.isInstant) {
            val terrain = Terrain.live(world)
            val destination = goals.asSequence()
                .map { terrain.feetOrCenter(it) }
                .firstOrNull { it.distanceTo(origin) <= maxRouteLength }
            if (destination == null) {
                fail(engagement.target)
                return
            }
            val route = Route(
                listOf(origin, destination),
                listOf(Route.Step(destination, terrain.isSupported(destination), 0)),
                terrain.level.mechanics,
            )
            engagement.route = route
            view.active(route.path.map { it.toMinecraft() })
            view.attackPosition = destination.toMinecraft()
            phase = Phase.READY
            launch()
            return
        }

        val planned = Terrain.live(world).planDirect(origin, goals, steps.options().stepLength, maxRouteLength)
        if (planned != null) {
            engagement.route = planned
            view.active(planned.path.map { it.toMinecraft() })
            view.attackPosition = planned.destination.toMinecraft()
            phase = Phase.READY
            launch()
            return
        }

        requestSearch(origin, goals)
        soundHints.play(soundHints.pathFinding, tickCount)
        phase = Phase.ROUTING
    }

    private fun requestSearch(origin: AgentVec3, goals: List<BlockPos>) {
        val base = steps.options()
        trip.options = Options(
            base.stepLength,
            Pacing.Batches(Route.MAX_PACKETS_PER_TICK),
            base.shouldClaimGroundOnDescent,
        )
        trip.request(origin, goals, maxLength = maxRouteLength)
        searchStartedTick = tickCount
    }

    private fun route() {
        val engagement = liveEngagement ?: return leave()
        when (val result = trip.poll()) {
            Outcome.Searching -> {}
            Outcome.AlreadyThere -> startAttack()
            is Outcome.Found -> {
                val repaired = Terrain.live(world).repairRoute(result.value, steps.options().stepLength)
                engagement.route = repaired
                view.active(repaired.path.map { it.toMinecraft() })
                view.attackPosition = repaired.destination.toMinecraft()
                phase = Phase.READY
                launch()
            }
            is Outcome.Failed -> fail(engagement.target)
        }
    }

    private fun launch() {
        val engagement = liveEngagement ?: return leave()
        val planned = engagement.route ?: return leave()
        if (manual.enabled && !manual.isTriggered) return awaitTrigger(engagement)
        val route = driftChecked(engagement, planned) ?: return
        if (!isLaunchReady(engagement, route)) return
        if (manual.enabled && !ensureManualRouteFresh(engagement, route)) return

        val finish = if (afterAttack == AfterAttack.RETURN) Teleport.Finish.HOLD else Teleport.Finish.LAND
        if (!dispatchRoute(route, finish)) return leave()
        phase = Phase.APPROACH
    }

    private fun ensureManualRouteFresh(engagement: Engagement, route: Route): Boolean {
        val origin = trip.position
        val goals = findGoals(engagement.target, origin)
        if (goals.isEmpty()) {
            fail(engagement.target)
            return false
        }
        if (goals.any { BlockPos.containing(route.destination) == it }) return true
        if (engagement.triggerRefreshUsed) {
            leave()
            return false
        }
        engagement.triggerRefreshUsed = true
        requestRoute(origin, goals)
        return false
    }

    private fun awaitTrigger(engagement: Engagement) {
        if (!manual.showRoute) view.clear()
        if (tickCount >= manual.refreshAt) {
            manual.refreshAt = tickCount + manual.refreshInterval
            val origin = trip.position
            val goals = findGoals(engagement.target, origin)
            if (goals.isEmpty()) {
                fail(engagement.target)
                return
            }
            requestRoute(origin, goals)
        }
    }

    private fun driftChecked(engagement: Engagement, route: Route): Route? {
        if (route.start.distanceToSqr(trip.position) <= MAX_DRIFT_SQ) return route

        requestRoute(trip.position, engagement.goals)
        if (phase == Phase.ROUTING) return null
        val replanned = engagement.route ?: return null
        return replanned.takeIf { it.start.distanceToSqr(trip.position) <= MAX_DRIFT_SQ }
    }

    private fun isLaunchReady(engagement: Engagement, route: Route): Boolean {
        if (!trip.isAvailable) {
            if (++engagement.idleTicks > ATTACK_PATIENCE) leave()
            return false
        }

        if (!clicker.canAttackAt(steps.ticks(route))) {
            if (route.start.distanceToSqr(trip.position) > MAX_DRIFT_SQ) {
                requestRoute(trip.position, engagement.goals)
            } else if (++engagement.idleTicks > ATTACK_PATIENCE) {
                leave()
            }
            return false
        }
        return true
    }

    private fun dispatchRoute(route: Route, finish: Teleport.Finish): Boolean {
        if (route.steps.isEmpty()) return false
        val base = steps.options()
        val shipped: Route
        val options: Options
        when {
            steps.isInstant -> {
                val last = route.steps.last()
                shipped = Route(
                    route.points,
                    listOf(Route.Step(route.destination, last.onGround, last.segment)),
                    route.mechanics,
                )
                options = Options(base.stepLength, Pacing.Batches(1), base.shouldClaimGroundOnDescent)
            }
            steps.isBurst -> {
                shipped = Route(route.points, route.steps, Mechanics.V1_8)
                options = Options(base.stepLength, Pacing.Burst, base.shouldClaimGroundOnDescent)
            }
            else -> {
                shipped = route
                options = base
            }
        }

        trip.options = options
        trip.dispatch(shipped, finish) ?: return false
        lastOutbound.clear()
        lastOutbound += shipped.points
        soundHints.play(soundHints.teleport, tickCount)
        return true
    }

    private fun approach() {
        when (trip.run?.state ?: return leave()) {
            Teleport.State.ACTIVE -> {}
            Teleport.State.DONE -> {
                if (searchStartedTick > 0) {
                    flightAvg = flightAvg * 0.6 + (tickCount - searchStartedTick) * 0.4
                }
                startAttack()
            }
            Teleport.State.REJECTED -> rejected()
            Teleport.State.INVALID, Teleport.State.CANCELLED -> {
                view.invalid()
                trip.showReturn()
                enterLibraryReturn()
            }
        }
    }

    private fun startAttack() {
        phase = Phase.ATTACK
    }

    private fun attack() {
        if (trip.run?.state == Teleport.State.REJECTED) return rejected()

        val engagement = liveEngagement ?: return leave()
        val target = engagement.target
        val feet = trip.position.toMinecraft()

        if (target.hurtTime > targetSelector.hurtTime) {
            if (++engagement.idleTicks > ATTACK_PATIENCE) leave()
            return
        }

        if (shouldSpray(engagement) && sprayAt(engagement, target)) {
            engagement.repins++
            return
        }

        if (!reachEra.isInReach(feet, target, throughWallRange)) {
            if (engagement.retries++ < 2) replan() else giveUp(target)
            return
        }

        view.engaged = true
        val swung = performSwing(feet, target)
        if (swung) {
            recordSwing(engagement, target)
        } else if (++engagement.idleTicks > ATTACK_PATIENCE) {
            leave()
        }
    }

    private fun shouldSpray(engagement: Engagement): Boolean =
        prediction.enabled && prediction.spray.enabled && prediction.isTargetMoving() &&
            isAttackReady() && engagement.repins <= 2

    private fun performSwing(feet: Vec3, target: LivingEntity): Boolean {
        if (attackWithoutLooking) {
            if (!isAttackReady()) return false
            val attacked = attackEntity(target, swingMode, keepSprint = true)
            if (attacked) {
                clicker.itemCooldown?.newCooldown()
            }
            return attacked
        }
        if (!clicker.isClickTick || !isFacing(player.getEyePositionAt(feet), target) ||
            player.cannotAttackWithItem(player.mainHandItem, 0)
        ) {
            return false
        }
        var attacked = false
        clicker.click {
            attacked = attackEntity(target, swingMode, keepSprint = true)
            attacked
        }
        return attacked
    }

    private fun sprayAt(engagement: Engagement, target: LivingEntity): Boolean {
        val terrain = Terrain.live(world)
        val positions = prediction.probePositions(terrain, target, trip.position)
        if (positions.isEmpty()) return false

        prediction.spray.showPreview(
            prediction.predictedBox(target, prediction.leadTicks(flightAvg)).toAgent(),
            positions,
            tickCount,
        )
        for (pos in positions) {
            sendPacketSilently(
                ServerboundMovePlayerPacket.Pos(
                    pos.x,
                    pos.y,
                    pos.z,
                    terrain.isSupported(pos),
                    player.horizontalCollision,
                ),
            )
            attackEntity(target, swingMode, keepSprint = true)
        }
        clicker.itemCooldown?.newCooldown()

        if (!trip.isAway) {
            TeleportManager.teleports.syncPosition()
        }
        recordSwing(engagement, target)
        return true
    }

    private fun recordSwing(engagement: Engagement, target: LivingEntity) {
        engagement.idleTicks = 0
        hits.setAwaiting(target, engagedId)
        hits.waitUntil = tickCount + 10 + (player.ping.toDouble() / SharedConstants.MILLIS_PER_TICK).toInt()
        manual.extendSuppression(tickCount)
        if (afterAttack == AfterAttack.RETURN && --engagement.holdLeft <= 0) {
            leave()
        }
    }

    private fun replan() {
        val target = engagement?.target ?: return leave()
        val origin = trip.position
        val goals = findGoals(target, origin)
        if (goals.isEmpty()) return giveUp(target)

        view.engaged = false
        requestRoute(origin, goals)
    }

    private fun giveUp(target: LivingEntity) {
        unreachable.put(target.id, tickCount + 40)
        leave()
    }

    private fun leave() {
        if (phase == Phase.RETURN) return

        if (tickCount > hits.waitUntil) {
            hits.settle(tickCount, engagedId)
        }
        view.engaged = false
        val serverEnd = trip.position
        val home = player.position().toAgent()
        val returning = afterAttack == AfterAttack.RETURN
        val canLibraryReturn = returning && (
            !fallbackReturn ||
                Terrain.live(world).canReturn(serverEnd, home, lastOutbound, steps.options().stepLength)
            )
        val cameBack = if (canLibraryReturn) trip.comeBack() else false
        val isFallback = !cameBack && returning && fallbackReturn && returnLegs.startFallback(serverEnd, home)
        when {
            isFallback -> phase = Phase.RETURN
            cameBack -> enterLibraryReturn()
            else -> phase = Phase.IDLE
        }

        engagement = null
        aimTarget = null
        prediction.clear()
        hits.watchId = hits.awaitingHit?.id ?: 0
        manual.isTriggered = false
    }

    private fun enterLibraryReturn() {
        returnLegs.enterLibrary()
        phase = Phase.RETURN
    }

    private fun fail(target: LivingEntity) {
        soundHints.play(soundHints.routeFail, tickCount)
        unreachable.put(target.id, tickCount + 40)
        view.invalid()
        view.target = null
        engagement = null
        aimTarget = null
        prediction.clear()
        hits.watchId = 0
        restUntil = tickCount + 10
        phase = Phase.IDLE
    }

    private fun rejected() {
        reset()
        view.invalid()
        restUntil = tickCount + 20
    }

    private fun reset() {
        trip.reset()
        prediction.clear()
        returnLegs.reset()
        lastOutbound.clear()
        flightAvg = 1.0
        restUntil = 0
        manual.resetTrigger()
        phase = Phase.IDLE
        engagement = null
        aimTarget = null
        hits.clearPending()
        view.clear()
    }

    private fun updateProbePreview() {
        if (!prediction.enabled || !prediction.spray.enabled || !prediction.spray.previewProbes) return
        if (tickCount % 2 != 0 || phase == Phase.IDLE) return
        val target = aimTarget?.takeIf { !it.isRemoved } ?: return

        val terrain = Terrain.live(world)
        val box = prediction.predictedBox(target, prediction.leadTicks(flightAvg)).toAgent()
        prediction.spray.showPreview(box, prediction.probePositions(terrain, target, trip.position), tickCount)
    }

    private fun findGoals(target: LivingEntity, origin: AgentVec3): List<BlockPos> {
        val terrain = Terrain.live(world)
        val box = prediction.predictedBox(target, prediction.leadTicks(flightAvg))
        val accept: (AgentVec3) -> Boolean = { feet ->
            reachEra.canReachPredicted(feet.toMinecraft(), target, box, throughWallRange)
        }
        fun positions(support: Boolean) = terrain.findAttackPositions(
            target = target,
            box = box.toAgent(),
            from = origin,
            reachRange = standRadius..fallbackRadius,
            throughWallRange = throughWallRange,
            landingSide = landingSide,
            requireSupport = support,
            accept = accept,
        )
        return positions(true).ifEmpty { if (!airTargets) emptyList() else positions(false) }
    }

    private fun isFacing(eyes: Vec3, target: LivingEntity): Boolean {
        val box = target.boundingBox.inflate(target.pickRadius.toDouble())
        if (box.contains(eyes)) return true

        val end = eyes.fma(reach + REACH_MARGIN, RotationManager.serverRotation.directionVector)
        val hit = box.clip(eyes, end).orElse(null) ?: return false
        return hasLineOfSight(eyes, hit) || throughWall.enabled
    }

    private fun isAttackReady(): Boolean =
        clicker.canAttackNow && !player.cannotAttackWithItem(player.mainHandItem, 0)

    private fun publishStatus(clear: Boolean = false) {
        if (clear) {
            lastStatus = null
            EventManager.callEvent(TpAuraStatusEvent(phase = null))
            return
        }

        val target = engagement?.target
        val dist = target?.let {
            val eyes = player.getEyePositionAt(trip.position.toMinecraft())
            round(sqrt(it.boundingBox.distanceToSqr(eyes)) * 10.0) / 10.0
        } ?: 0.0
        val lead = if (prediction.enabled) {
            val pingTicks = player.ping.toDouble() / SharedConstants.MILLIS_PER_TICK
            round((prediction.leadTicks(flightAvg) + pingTicks) * 10.0) / 10.0
        } else {
            0.0
        }
        val status = TpAuraStatusEvent(
            phase = phase.name.lowercase(),
            target = target?.name?.string,
            distance = dist,
            lead = lead,
            hits = hits.hits,
            total = hits.hits + hits.misses,
            history = hits.history,
        )
        if (status != lastStatus) {
            lastStatus = status
            EventManager.callEvent(status)
        }
    }

    private const val ATTACK_PATIENCE = 40
    private const val MAX_DRIFT_SQ = 4.0

}
