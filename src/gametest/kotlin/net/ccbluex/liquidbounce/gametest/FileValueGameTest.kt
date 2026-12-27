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

import net.ccbluex.gametest.harness.ClientGameTest
import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.config.types.Config
import net.ccbluex.liquidbounce.config.types.FileDialogMode
import net.ccbluex.liquidbounce.config.types.FileValue
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import java.io.File

class FileValueGameTest : ClientGameTest(::test)

private fun test(context: ClientGameTestContext) {
    context.onClient {
        val root = ConfigSystem.rootFolder
        val file = root.resolve("file-value-test.txt")
        val config = Config("GameTestFileValue")
        val value = config.value(FileValue("File", file, FileDialogMode.OPEN_FILE, setOf("txt")))

        file.writeText("")
        try {
            check(value.get() == file) { "value is '${value.get()}' instead of '$file'" }
            check(value.get().isFile) { "'${value.get()}' does not find '$file'" }
            check(value.absoluteFile == file) { "absoluteFile is '${value.absoluteFile}' instead of '$file'" }
            check(value.asStateFlow().value == file) {
                "state flow is '${value.asStateFlow().value}' instead of '$file'"
            }

            val tree = ConfigSystem.serializeValueGroup(config)
            val stored = tree["value"].asJsonArray[0].asJsonObject["value"].asString
            check(stored == "file-value-test.txt") {
                "config stores '$stored' instead of the path relative to rootFolder"
            }

            value.set(File("configs/file-value-test.txt"))
            val nested = root.resolve("configs/file-value-test.txt")
            check(value.get() == nested) { "a relative path resolved to '${value.get()}' instead of '$nested'" }

            ConfigSystem.deserializeValueGroup(config, tree)
            check(value.get() == file) { "reloading stored '${value.get()}' instead of '$file'" }

            val outside = File(root.parentFile, "file-value-test-outside.txt")
            value.set(outside)
            check(value.get() == outside) { "a file outside rootFolder was changed to '${value.get()}'" }
        } finally {
            file.delete()
        }
    }
}
