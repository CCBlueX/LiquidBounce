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

package net.ccbluex.liquidbounce.utils.entity

import net.ccbluex.fastutil.objectRBTreeSetOf
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.features.misc.FriendManager
import net.ccbluex.liquidbounce.utils.collection.Filter
import net.ccbluex.liquidbounce.utils.collection.asComparator
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import java.util.TreeSet

class EntitySelectorValueGroup : ValueGroup("Entities") {

    private val entityTypeFilter by enumChoice("EntityTypeFilter", Filter.BLACKLIST)
    private val entityTypes by entityTypes(
        "EntityTypes",
        objectRBTreeSetOf(BuiltInRegistries.ENTITY_TYPE.asComparator()),
    )
    private val playerMode by enumChoice("PlayerMode", PlayerMode.ALLOW_ALL)
    private val usernames by textList("Usernames", TreeSet(String.CASE_INSENSITIVE_ORDER))

    fun matches(entity: Entity) =
        entityTypeFilter(entity.type, entityTypes) && (entity !is Player || matchesPlayer(entity))

    private fun matchesPlayer(player: Player) = when (playerMode) {
        PlayerMode.ALLOW_ALL -> true
        PlayerMode.WHITELIST -> player.gameProfile.name in usernames
        PlayerMode.BLACKLIST -> player.gameProfile.name !in usernames
        PlayerMode.FRIENDS_ONLY -> FriendManager.isFriend(player)
        PlayerMode.NON_FRIENDS_ONLY -> !FriendManager.isFriend(player)
    }

    private enum class PlayerMode(override val tag: String) : Tagged {
        ALLOW_ALL("AllowAll"),
        WHITELIST("Whitelist"),
        BLACKLIST("Blacklist"),
        FRIENDS_ONLY("FriendsOnly"),
        NON_FRIENDS_ONLY("NonFriendsOnly"),
    }
}
