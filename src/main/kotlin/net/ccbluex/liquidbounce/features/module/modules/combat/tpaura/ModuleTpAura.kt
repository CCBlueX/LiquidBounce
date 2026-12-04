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
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.EventManager
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.KeybindIsPressedEvent
import net.ccbluex.liquidbounce.event.events.KeyboardKeyEvent
import net.ccbluex.liquidbounce.event.events.MouseButtonEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.RotationUpdateEvent
import net.ccbluex.liquidbounce.event.events.TpAuraStatusEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.global.GlobalSettingsTeleport
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.RotationsValueGroup
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.utils.raytraceBox
import net.ccbluex.liquidbounce.utils.block.SwingMode
import net.ccbluex.liquidbounce.utils.clicking.Clicker
import net.ccbluex.liquidbounce.utils.client.isEqual1_21_4
import net.ccbluex.liquidbounce.utils.client.isNewerThanOrEquals1_21_5
import net.ccbluex.liquidbounce.utils.client.isOlderThan1_20_5
import net.ccbluex.liquidbounce.utils.client.isOlderThanOrEqual1_15_2
import net.ccbluex.liquidbounce.utils.client.usesViaFabricPlus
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
import net.minecraft.client.KeyMapping
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket
import net.minecraft.network.protocol.game.ClientboundHurtAnimationPacket
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.resources.Identifier
import net.minecraft.sounds.SoundSource
import net.minecraft.util.Mth
import net.minecraft.util.Util
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.phys.Vec3
import java.util.concurrent.ConcurrentLinkedQueue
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

    private val manual = tree(AttackManually(this))
    private val prediction = tree(TpAuraPrediction(this))

    private val afterAttack by enumChoice("AfterAttack", AfterAttack.RETURN)
    private val hold by int("Hold", 1, 1..10, "swings")

    private val throughWall = tree(object : ToggleableValueGroup(this@ModuleTpAura, "ThroughWall", false) {
        val range by float("Range", 2f, 0f..6f, "blocks")
    })

    private val swingMode by enumChoice("Swing", SwingMode.DO_NOT_HIDE)
    private val landingSide by enumChoice("LandingSide", TpAuraLandingSide.ANY)
    private val landingDistance by float("LandingDistance", 3f, 1f..8f, "blocks")

    private val clicker = tree(Clicker(this, mc.options.keyAttack))
    private val attackWithoutLooking by boolean("AttackWithoutLooking", true)
    private val fallbackReturn by boolean("FallbackReturn", false)
    private val spoofOnGround by boolean("SpoofOnGround", false)

    private val rotations = tree(RotationsValueGroup(this, combatSpecific = true))
    private val steps = tree(StepsValueGroup { spoofOnGround })
    private val soundHints = tree(SoundHints(this))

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

    private enum class ManualTrigger(override val tag: String) : Tagged {
        LEFT_CLICK("LeftClick"),
        RIGHT_CLICK("RightClick"),
        JUMP("Jump"),
        SNEAK("Sneak"),
    }

    private enum class Phase { IDLE, ROUTING, READY, APPROACH, ATTACK, RETURN }

    private enum class ReturnLeg { NONE, TO_RETREAT, TO_HOME }

    private enum class ReachEra { LEGACY_LOS, FLAT, ATTRIBUTE_ONE, ATTRIBUTE_THREE }

    private class Engagement(val target: LivingEntity, var holdLeft: Int) {
        var route: Route? = null
        var retries = 0
        var repins = 0
        var idleTicks = 0
        var goals: List<BlockPos> = emptyList()
    }

    private class AttackManually(parent: EventListener) : ToggleableValueGroup(parent, "AttackManually", false) {
        val trigger by enumChoice("Trigger", ManualTrigger.LEFT_CLICK)
        val preventExtraAction by boolean("PreventExtraAction", true)
        val showRoute by boolean("ShowRoute", true)
        val refreshInterval by int("RefreshInterval", 8, 1..20, "ticks")

        var isTriggered = false
        var refreshAt = 0
        private var suppressBinding: KeyMapping? = null
        private var suppressUntil = -1

        fun resetTrigger() {
            isTriggered = false
            refreshAt = 0
        }

        fun extendSuppression(tick: Int) {
            suppressUntil = tick + 3
        }

        override fun onDisabled() {
            isTriggered = false
            suppressBinding = null
        }

        private fun binding(): KeyMapping = when (trigger) {
            ManualTrigger.LEFT_CLICK -> mc.options.keyAttack
            ManualTrigger.RIGHT_CLICK -> mc.options.keyUse
            ManualTrigger.JUMP -> mc.options.keyJump
            ManualTrigger.SNEAK -> mc.options.keyShift
        }

        private fun onTrigger() {
            if (isTriggered || phase == Phase.ATTACK || phase == Phase.APPROACH || phase == Phase.RETURN) return
            if (tickCount < restUntil || engagement == null) return

            isTriggered = true
            refreshAt = 0
            if (preventExtraAction) {
                suppressBinding = binding()
                suppressUntil = tickCount + 60
            }
        }

        @Suppress("unused")
        private val mouseHandler = handler<MouseButtonEvent> { event ->
            if (event.isPressed && mc.gui.screen() == null && event.key == binding().key) {
                onTrigger()
            }
        }

        @Suppress("unused")
        private val keyHandler = handler<KeyboardKeyEvent> { event ->
            if (event.isPressed && !event.isRepeat && mc.gui.screen() == null && event.key == binding().key) {
                onTrigger()
            }
        }

        @Suppress("unused")
        private val suppressHandler = handler<KeybindIsPressedEvent> { event ->
            val key = suppressBinding ?: return@handler
            if (tickCount > suppressUntil) {
                suppressBinding = null
                return@handler
            }
            if (event.keyBinding === key) {
                event.isPressed = false
                key.clickCount = 0
            }
        }
    }

    private class SoundHint(
        parent: EventListener,
        name: String,
        enabled: Boolean,
        defaultSound: String,
        val priority: Int,
        private val volume: () -> Float,
    ) : ToggleableValueGroup(parent, name, enabled) {

        val sound = text("Sound", defaultSound).onChanged { playSound(it, volume() / 100f) }

        companion object {
            fun playSound(identifier: String, volume: Float) {
                val id = Identifier.tryParse(identifier) ?: return
                val sound = BuiltInRegistries.SOUND_EVENT.get(id).orElse(null) ?: return
                val level = mc.level ?: return
                val self = mc.player ?: return
                level.playSound(self, self.x, self.y, self.z, sound, SoundSource.MASTER, volume, 1f)
            }
        }
    }

    private class SoundHints(parent: EventListener) : ToggleableValueGroup(parent, "SoundHints", true) {
        val volume by float("Volume", 60f, 0f..100f, "%")

        val pathFinding = tree(hint("PathFinding", false, "block.enchantment_table.use", 10))
        val teleport = tree(hint("Teleport", false, "entity.enderman.teleport", 20))
        val hitFail = tree(hint("HitFail", true, "entity.villager.trade", 30))
        val routeFail = tree(hint("RouteFail", true, "block.note_block.bass", 35))
        val hitSuccess = tree(hint("HitSuccess", false, "entity.arrow.hit_player", 40))
        val serverSetback = tree(hint("ServerSetback", true, "entity.villager.no", 50))

        private var lastTick = -1
        private var lastPriority = 0

        fun play(hint: SoundHint, tick: Int) {
            if (!enabled || !hint.enabled) return
            if (lastTick != tick) {
                lastTick = tick
                lastPriority = 0
            }
            if (hint.priority < lastPriority) return
            lastPriority = hint.priority
            SoundHint.playSound(hint.sound.get(), volume / 100f)
        }

        private fun hint(name: String, enabled: Boolean, sound: String, priority: Int) =
            SoundHint(this, name, enabled, sound, priority) { volume }
    }

    private var phase = Phase.IDLE
    private var engagement: Engagement? = null
    private var aimTarget: LivingEntity? = null
    private var tickCount = 0
    private var restUntil = 0
    private var reachEra = ReachEra.ATTRIBUTE_THREE

    private val unreachable = Int2IntOpenHashMap()
    private val lastOutbound = ArrayList<AgentVec3>()

    private var searchStartedTick = 0
    private var flightAvg = 1.0

    private var returnLeg = ReturnLeg.NONE
    private var returnGoal: AgentVec3? = null
    private var isReturnSearching = false
    private var returnStartedAt = 0L

    private val hurts = ConcurrentLinkedQueue<Int>()
    @Volatile
    private var watchId = 0
    @Volatile
    private var isSetbackPending = false

    private var awaitingHit: LivingEntity? = null
    private var hitWaitUntil = 0
    private var hits = 0
    private var misses = 0
    private val hitHistory = ArrayDeque<Boolean>()
    private var historySnapshot: List<Boolean> = emptyList()
    private var lastStatus: TpAuraStatusEvent? = null

    private val maxRouteLength: Double
        get() = range * 2.0

    private val maxReach: Double
        get() = when (reachEra) {
            ReachEra.LEGACY_LOS, ReachEra.FLAT -> 6.0
            ReachEra.ATTRIBUTE_ONE -> player.getAttributeValue(Attributes.ENTITY_INTERACTION_RANGE) + 1.0
            ReachEra.ATTRIBUTE_THREE -> player.getAttributeValue(Attributes.ENTITY_INTERACTION_RANGE) + 3.0
        }

    private val reach: Double
        get() = (maxReach - REACH_MARGIN).coerceAtLeast(0.5)

    private val standRadius: Double
        get() = min(landingDistance.toDouble(), maxReach - REACH_MARGIN).coerceAtLeast(0.9)

    private val fallbackRadius: Double
        get() = maxReach - REACH_MARGIN

    private val liveEngagement: Engagement?
        get() = engagement?.takeIf { targetSelector.validate(it.target, checkHurtTime = false) }

    override fun onEnabled() {
        reachEra = detectReachEra()
    }

    override fun onDisabled() {
        TeleportManager.teleports.undo(TeleportManager.owner(this))
        reset()
        restUntil = 0
        unreachable.clear()
        hits = 0
        misses = 0
        hitHistory.clear()
        historySnapshot = emptyList()
        publishStatus(clear = true)
    }

    @Suppress("unused")
    private val worldChangeHandler = handler<WorldChangeEvent> {
        reset()
        unreachable.clear()
    }

    @Suppress("unused")
    private val hurtHandler = handler<PacketEvent>(priority = EventPriorityConvention.READ_FINAL_STATE) { event ->
        if (event.origin != TransferOrigin.INCOMING) return@handler
        val watched = watchId
        if (watched == 0 || hurts.size >= 8) return@handler

        val packet = event.packet
        val hurtId = when (packet) {
            is ClientboundDamageEventPacket -> if (isHitFromUs(packet)) packet.entityId else null
            is ClientboundEntityEventPacket -> if (packet.eventId.toInt() == 2) packet.getEntity(world)?.id else null
            is ClientboundHurtAnimationPacket -> packet.id()
            else -> null
        }
        if (hurtId == watched) {
            hurts.add(hurtId)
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
            leave()
            publishStatus()
            return@handler
        }

        updateProbePreview()
        aimTarget?.takeIf { !it.isRemoved }?.let { prediction.sample(it, tickCount) }
        drainHurts()
        if (isSetbackPending) {
            isSetbackPending = false
            soundHints.play(soundHints.serverSetback, tickCount)
        }
        if (tickCount > hitWaitUntil) {
            settlePendingHit()
        }

        when (phase) {
            Phase.IDLE -> engage()
            Phase.ROUTING -> route()
            Phase.READY -> launch()
            Phase.APPROACH -> approach()
            Phase.ATTACK -> attack()
            Phase.RETURN -> tickReturn()
        }
        publishStatus()
    }

    @Suppress("unused")
    private val rotationUpdateHandler = handler<RotationUpdateEvent> {
        if (attackWithoutLooking) return@handler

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

        RotationManager.setRotationTarget(
            rotations.toRotationTarget(rotation, engagement.target),
            priority = Priority.IMPORTANT_FOR_USAGE_2,
            provider = this@ModuleTpAura,
        )
    }

    private fun engage() {
        if (tickCount < restUntil || !trip.isAvailable || (1..5).none(clicker::canAttackAt)) return

        val origin = trip.position
        val target = targetSelector.targets().firstOrNull { unreachable.getOrDefault(it.id, 0) <= tickCount }
        engagement = target?.let { Engagement(it, hold) }
        if (target == null) {
            view.clear()
            return
        }

        view.target = target
        aimTarget = target
        manual.resetTrigger()

        if (!manual.enabled && isInReach(origin.toMinecraft(), target)) {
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
        trip.options = Options(base.stepLength, Pacing.Batches(Route.MAX_PACKETS_PER_TICK), base.shouldClaimGroundOnDescent)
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
        var route = engagement.route ?: return leave()

        if (manual.enabled && !manual.isTriggered) {
            if (!manual.showRoute) view.clear()
            if (tickCount >= manual.refreshAt) {
                manual.refreshAt = tickCount + manual.refreshInterval
                requestRoute(player.position().toAgent(), engagement.goals)
            }
            return
        }

        val maxDriftSq = 4.0
        if (route.start.distanceToSqr(player.position().toAgent()) > maxDriftSq) {
            requestRoute(player.position().toAgent(), engagement.goals)
            if (phase == Phase.ROUTING) return
            route = engagement.route ?: return
            if (route.start.distanceToSqr(player.position().toAgent()) > maxDriftSq) return
        }

        if (!trip.isAvailable) {
            if (++engagement.idleTicks > ATTACK_PATIENCE) leave()
            return
        }

        if (!clicker.canAttackAt(steps.ticks(route))) {
            if (route.start.distanceToSqr(player.position().toAgent()) > maxDriftSq) {
                requestRoute(player.position().toAgent(), engagement.goals)
            } else if (++engagement.idleTicks > ATTACK_PATIENCE) {
                leave()
            }
            return
        }

        val finish = if (afterAttack == AfterAttack.RETURN) Teleport.Finish.HOLD else Teleport.Finish.LAND
        if (!dispatchRoute(route, finish)) return leave()
        phase = Phase.APPROACH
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

        if (prediction.enabled && prediction.spray.enabled && prediction.isTargetMoving() &&
            isAttackReady() && engagement.repins <= 2 && sprayAt(engagement, target)
        ) {
            engagement.repins++
            return
        }

        if (!isInReach(feet, target)) {
            if (engagement.retries++ < 2) replan() else leave()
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

    private fun performSwing(feet: Vec3, target: LivingEntity): Boolean {
        if (attackWithoutLooking) {
            if (!isAttackReady()) return false
            attackEntity(target, swingMode, keepSprint = true)
            clicker.itemCooldown?.newCooldown()
            return true
        }
        if (!clicker.isClickTick || !isFacing(player.getEyePositionAt(feet), target) ||
            player.cannotAttackWithItem(player.mainHandItem, 0)
        ) {
            return false
        }
        clicker.click {
            attackEntity(target, swingMode, keepSprint = true)
            true
        }
        return true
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
        settlePendingHit()
        setAwaiting(target)
        hitWaitUntil = tickCount + 10
        manual.extendSuppression(tickCount)
        if (afterAttack == AfterAttack.RETURN && --engagement.holdLeft <= 0) {
            leave()
        }
    }

    private fun replan() {
        val target = engagement?.target ?: return leave()
        val origin = trip.position
        val goals = findGoals(target, origin)
        if (goals.isEmpty()) return leave()

        view.engaged = false
        requestRoute(origin, goals)
    }

    private fun leave() {
        if (phase == Phase.RETURN) return

        if (tickCount > hitWaitUntil) {
            settlePendingHit()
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
        if (!cameBack && returning && fallbackReturn) {
            startFallbackReturn(serverEnd, home)
        }
        if (phase != Phase.RETURN) {
            if (cameBack) enterLibraryReturn() else phase = Phase.IDLE
        }

        engagement = null
        aimTarget = null
        watchId = awaitingHit?.id ?: 0
        manual.isTriggered = false
    }

    private fun startFallbackReturn(from: AgentVec3, home: AgentVec3) {
        if (from.distanceTo(home) < 1.0) return

        val terrain = Terrain.live(world)
        returnGoal = home
        returnLeg = ReturnLeg.TO_HOME

        terrain.planReturn(from, home, lastOutbound, steps.options().stepLength)?.let { route ->
            if (dispatchRoute(route, Teleport.Finish.RESYNC)) {
                returnStartedAt = Util.getMillis()
                returnGoal = route.destination
                isReturnSearching = false
                phase = Phase.RETURN
                return
            }
        }

        val retreat = terrain.retreatPos(from, home)
        if (retreat == null) {
            requestReturnSearch(from, home, ReturnLeg.TO_HOME)
        } else {
            requestReturnSearch(from, retreat, ReturnLeg.TO_RETREAT)
        }
    }

    private fun requestReturnSearch(from: AgentVec3, goal: AgentVec3, leg: ReturnLeg) {
        requestSearch(from, listOf(BlockPos.containing(goal)))
        returnLeg = leg
        isReturnSearching = true
        returnStartedAt = Util.getMillis()
        phase = Phase.RETURN
    }

    private fun enterLibraryReturn() {
        returnLeg = ReturnLeg.NONE
        returnGoal = null
        isReturnSearching = false
        returnStartedAt = Util.getMillis()
        phase = Phase.RETURN
    }

    private fun tickReturn() {
        when {
            isReturnSearching -> pollReturn()
            trip.run?.state != Teleport.State.ACTIVE -> finishReturnLeg()
            Util.getMillis() - returnStartedAt > 8_000L -> landedFallback()
        }
    }

    private fun pollReturn() {
        when (val result = trip.poll()) {
            Outcome.Searching -> {
                if (Util.getMillis() - returnStartedAt > 5_000L) landedFallback()
            }
            Outcome.AlreadyThere -> finishReturnLeg()
            is Outcome.Found -> {
                val route = Terrain.live(world).repairRoute(result.value, steps.options().stepLength)
                val finish = if (returnLeg == ReturnLeg.TO_HOME) Teleport.Finish.RESYNC else Teleport.Finish.HOLD
                if (!dispatchRoute(route, finish)) {
                    landedFallback()
                    return
                }
                returnGoal = route.destination
                isReturnSearching = false
                returnStartedAt = Util.getMillis()
            }
            is Outcome.Failed -> landedFallback()
        }
    }

    private fun finishReturnLeg() {
        val from = returnGoal
        if (returnLeg == ReturnLeg.TO_RETREAT && from != null) {
            val home = player.position().toAgent()
            val route = Terrain.live(world).planReturn(from, home, lastOutbound, steps.options().stepLength)
            if (route != null && dispatchRoute(route, Teleport.Finish.RESYNC)) {
                returnStartedAt = Util.getMillis()
                returnLeg = ReturnLeg.TO_HOME
                returnGoal = route.destination
                isReturnSearching = false
                return
            }
            requestReturnSearch(from, home, ReturnLeg.TO_HOME)
            return
        }

        returnLeg = ReturnLeg.NONE
        isReturnSearching = false
        view.done()
        phase = Phase.IDLE
    }

    private fun landedFallback() {
        val at = returnGoal
        returnLeg = ReturnLeg.NONE
        isReturnSearching = false
        if (at != null) {
            GlobalSettingsTeleport.teleport(at.x, at.y, at.z)
        } else {
            trip.comeBack()
        }
        phase = if (trip.isAway) Phase.RETURN else Phase.IDLE
    }

    private fun fail(target: LivingEntity) {
        soundHints.play(soundHints.routeFail, tickCount)
        unreachable.put(target.id, tickCount + 40)
        view.invalid()
        view.target = null
        engagement = null
        aimTarget = null
        watchId = 0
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
        returnLeg = ReturnLeg.NONE
        isReturnSearching = false
        phase = Phase.IDLE
        engagement = null
        aimTarget = null
        watchId = 0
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
        val box = prediction.predictedBox(target, prediction.leadTicks(flightAvg)).toAgent()
        val wallRange = if (throughWall.enabled) throughWall.range.toDouble() else null
        return terrain.findAttackPositions(
            target = target,
            box = box,
            from = origin,
            reachRange = standRadius..fallbackRadius,
            throughWallRange = wallRange,
            landingSide = landingSide,
            requireSupport = true,
        ).ifEmpty {
            if (!airTargets) {
                emptyList()
            } else {
                terrain.findAttackPositions(
                    target = target,
                    box = box,
                    from = origin,
                    reachRange = standRadius..fallbackRadius,
                    throughWallRange = wallRange,
                    landingSide = landingSide,
                    requireSupport = false,
                )
            }
        }
    }

    private fun detectReachEra(): ReachEra = when {
        !usesViaFabricPlus -> ReachEra.ATTRIBUTE_THREE
        !isOlderThan1_20_5 ->
            if (isEqual1_21_4 || isNewerThanOrEquals1_21_5) ReachEra.ATTRIBUTE_THREE else ReachEra.ATTRIBUTE_ONE
        isOlderThanOrEqual1_15_2 -> ReachEra.LEGACY_LOS
        else -> ReachEra.FLAT
    }

    private fun reachTo(feet: Vec3, target: LivingEntity): Double {
        val blind = if (reachEra == ReachEra.LEGACY_LOS) min(3.0, maxReach) else maxReach
        return when {
            hasLineOfSight(player.getEyePositionAt(feet), target.eyePosition) -> maxReach - REACH_MARGIN
            throughWall.enabled -> min(throughWall.range.toDouble(), blind) - REACH_MARGIN
            else -> 0.0
        }
    }

    private fun isInReach(feet: Vec3, target: LivingEntity): Boolean {
        val limit = reachTo(feet, target)
        if (limit <= 0.0) return false
        val eyes = player.getEyePositionAt(feet)
        val distanceSq = when (reachEra) {
            ReachEra.LEGACY_LOS, ReachEra.FLAT -> eyes.distanceToSqr(target.position())
            ReachEra.ATTRIBUTE_ONE, ReachEra.ATTRIBUTE_THREE -> target.boundingBox.distanceToSqr(eyes)
        }
        return distanceSq <= Mth.square(limit)
    }

    private fun isFacing(eyes: Vec3, target: LivingEntity): Boolean {
        val box = target.boundingBox.inflate(target.pickRadius.toDouble())
        if (box.contains(eyes)) return true

        val end = eyes.fma(reach + REACH_MARGIN, RotationManager.serverRotation.directionVector)
        val hit = box.clip(eyes, end).orElse(null) ?: return false
        return hasLineOfSight(eyes, hit)
    }

    private fun isAttackReady(): Boolean =
        clicker.canAttackNow && !player.cannotAttackWithItem(player.mainHandItem, 0)

    private fun isHitFromUs(packet: ClientboundDamageEventPacket): Boolean {
        val selfId = mc.player?.id ?: return false
        return packet.sourceCauseId() == selfId || packet.sourceDirectId() == selfId ||
            (packet.sourceCauseId() <= 0 && packet.sourceDirectId() <= 0)
    }

    private fun setAwaiting(target: LivingEntity?) {
        awaitingHit = target
        watchId = target?.id ?: engagement?.target?.id ?: 0
    }

    private fun drainHurts() {
        while (true) {
            val hurtId = hurts.poll() ?: return
            val waiting = awaitingHit
            if (waiting == null || hurtId != waiting.id) continue

            setAwaiting(null)
            recordHitResult(true)
            soundHints.play(soundHints.hitSuccess, tickCount)
        }
    }

    private fun settlePendingHit() {
        awaitingHit ?: return
        setAwaiting(null)
        recordHitResult(false)
        soundHints.play(soundHints.hitFail, tickCount)
    }

    private fun recordHitResult(hit: Boolean) {
        if (hit) hits++ else misses++
        hitHistory.addLast(hit)
        while (hitHistory.size > 12) {
            hitHistory.removeFirst()
        }
        historySnapshot = hitHistory.toList()
    }

    private fun publishStatus(clear: Boolean = false) {
        if (clear) {
            lastStatus = null
            EventManager.callEvent(TpAuraStatusEvent(phase = null))
            return
        }

        val target = engagement?.target
        val dist = target?.let {
            round(sqrt(it.boundingBox.distanceToSqr(player.getEyePositionAt(trip.position.toMinecraft()))) * 10.0) / 10.0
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
            hits = hits,
            total = hits + misses,
            history = historySnapshot,
        )
        if (status != lastStatus) {
            lastStatus = status
            EventManager.callEvent(status)
        }
    }

    private const val REACH_MARGIN = 0.1
    private const val ATTACK_PATIENCE = 40

}
