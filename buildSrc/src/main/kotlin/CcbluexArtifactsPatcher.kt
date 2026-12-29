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

import groovy.json.JsonSlurper
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.artifacts.ExternalModuleDependency
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes.AASTORE
import org.objectweb.asm.Opcodes.ACC_PRIVATE
import org.objectweb.asm.Opcodes.ACC_STATIC
import org.objectweb.asm.Opcodes.ACC_SYNTHETIC
import org.objectweb.asm.Opcodes.ACONST_NULL
import org.objectweb.asm.Opcodes.ALOAD
import org.objectweb.asm.Opcodes.ANEWARRAY
import org.objectweb.asm.Opcodes.ARETURN
import org.objectweb.asm.Opcodes.ASTORE
import org.objectweb.asm.Opcodes.CHECKCAST
import org.objectweb.asm.Opcodes.DUP
import org.objectweb.asm.Opcodes.GETSTATIC
import org.objectweb.asm.Opcodes.GOTO
import org.objectweb.asm.Opcodes.ICONST_0
import org.objectweb.asm.Opcodes.ICONST_1
import org.objectweb.asm.Opcodes.IFNE
import org.objectweb.asm.Opcodes.IFNULL
import org.objectweb.asm.Opcodes.IF_ACMPNE
import org.objectweb.asm.Opcodes.IFEQ
import org.objectweb.asm.Opcodes.ILOAD
import org.objectweb.asm.Opcodes.INVOKEINTERFACE
import org.objectweb.asm.Opcodes.INVOKESPECIAL
import org.objectweb.asm.Opcodes.INVOKESTATIC
import org.objectweb.asm.Opcodes.INVOKEVIRTUAL
import org.objectweb.asm.Opcodes.IRETURN
import org.objectweb.asm.Opcodes.NEW
import org.objectweb.asm.Opcodes.POP2
import org.objectweb.asm.Opcodes.PUTFIELD
import org.objectweb.asm.Opcodes.RETURN
import org.objectweb.asm.tree.AbstractInsnNode
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.FieldInsnNode
import org.objectweb.asm.tree.FrameNode
import org.objectweb.asm.tree.InsnList
import org.objectweb.asm.tree.InsnNode
import org.objectweb.asm.tree.JumpInsnNode
import org.objectweb.asm.tree.LabelNode
import org.objectweb.asm.tree.LdcInsnNode
import org.objectweb.asm.tree.LineNumberNode
import org.objectweb.asm.tree.MethodInsnNode
import org.objectweb.asm.tree.MethodNode
import org.objectweb.asm.tree.TypeInsnNode
import org.objectweb.asm.tree.VarInsnNode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDateTime
import java.util.jar.JarFile
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

private const val CCBLUEX_GROUP = "net.ccbluex"
private val ZIP_TIME: LocalDateTime = LocalDateTime.of(1980, 1, 1, 0, 0)

private data class CcbluexArtifact(val module: String, val version: String)

private data class OriginalArtifact(val jar: File, val pom: File)

private val CEF = CcbluexArtifact("liquidbounce-cef", "1.2.4+26.3")
private val AGENT_ADAPTER = CcbluexArtifact("minecraft-agent-adapter", "1.1.0+26.3")
private val AGENT_FABRIC = CcbluexArtifact("minecraft-agent-fabric", "1.1.0+26.3")
private val GAMETEST_HARNESS = CcbluexArtifact("gametest-harness", "2.0.0+26.3")

private const val CEF_CLASS_PREFIX = "net/ccbluex/liquidbounce/cef/"
private const val JCEF_JAR = "META-INF/jars/jcef-2af1f7618b6923f14ccb0e54e93c63edd49635cb.jar"
private const val CEF_APP_HANDLER_ADAPTER = "org/cef/handler/CefAppHandlerAdapter"
private const val CEF_COMMAND_LINE = "org/cef/callback/CefCommandLine"
private const val CEF_DIRECT_TEXTURE = "${CEF_CLASS_PREFIX}frame/CefDirectTexture"
private const val CEF_GPU_TEXTURE = "${CEF_CLASS_PREFIX}frame/CefGpuTexture"
private const val ACCELERATED_PAINT_FRAME = "Lnet/ccbluex/liquidbounce/cef/frame/AcceleratedPaintFrame;"
private const val ACCELERATED_PAINT_INFO = "Lorg/cef/handler/CefAcceleratedPaintInfo;"
private const val IMPORT_FRAME_DESC = "(${ACCELERATED_PAINT_INFO}II)$ACCELERATED_PAINT_FRAME"

private const val SIMULATED_PLAYER = "net/ccbluex/agent/simulation/SimulatedPlayer"
private const val STATE_VIEW_KT = "net/ccbluex/agent/v26_3/StateViewKt"
private const val FLUID = "net/minecraft/world/level/material/Fluid"
private const val FLUID_STATE = "net/minecraft/world/level/material/FluidState"

private const val TEST_WORLD = "net/ccbluex/gametest/harness/TestWorld"
private const val REGISTRY_OPS = "net/minecraft/resources/RegistryOps"
private const val DYNAMIC_OPS = "Lcom/mojang/serialization/DynamicOps;"
private const val OLD_REGISTRY_OPS_DESC =
    "(${DYNAMIC_OPS}Lnet/minecraft/core/HolderLookup\$Provider;)Lnet/minecraft/resources/RegistryOps;"
private const val NEW_REGISTRY_OPS_DESC =
    "(${DYNAMIC_OPS}Lnet/minecraft/core/HolderGetter\$Provider;)Lnet/minecraft/resources/RegistryOps;"

fun Project.preparePatchedCcbluexArtifacts(outputDir: File) {
    val specs = listOf(
        CEF to ::patchCef,
        AGENT_ADAPTER to ::patchAgentAdapter,
        AGENT_FABRIC to ::patchAgentFabric,
        GAMETEST_HARNESS to ::patchGametestHarness,
    )
    val originals = specs.associate { (artifact, _) -> artifact to resolveOriginalArtifact(artifact) }

    for ((artifact, patch) in specs) {
        val original = originals.getValue(artifact)
        val groupPath = CCBLUEX_GROUP.replace('.', '/')
        val directory = outputDir.resolve("$groupPath/${artifact.module}/${artifact.version}")
        directory.mkdirs()

        val jarName = "${artifact.module}-${artifact.version}.jar"
        val pomName = "${artifact.module}-${artifact.version}.pom"
        patch(original.jar, File(directory, jarName))
        original.pom.copyTo(File(directory, pomName), overwrite = true)
    }
}

private fun Project.resolveOriginalArtifact(artifact: CcbluexArtifact): OriginalArtifact {
    fun resolve(extension: String): File {
        val notation = "$CCBLUEX_GROUP:${artifact.module}:${artifact.version}@$extension"
        val dependency = dependencies.create(notation) as ExternalModuleDependency
        dependency.isTransitive = false
        val configuration = configurations.detachedConfiguration(dependency)
        configuration.isTransitive = false
        return configuration.singleFile
    }

    return OriginalArtifact(resolve("jar"), resolve("pom"))
}

private fun patchCef(source: File, target: File) {
    val classPatches = mapOf(
        "${CEF_CLASS_PREFIX}browser/CefOffscreenBrowser" to ::patchCefOffscreenBrowser,
        "${CEF_CLASS_PREFIX}frame/CefTextureRenderer" to ::patchCefTextureRenderer,
        "${CEF_CLASS_PREFIX}backend/AcceleratedPaint" to ::patchAcceleratedPaint,
        "${CEF_CLASS_PREFIX}frame/CefAccelerationSupport" to ::patchCefAccelerationSupport,
        "${CEF_CLASS_PREFIX}backend/CefBrowserBackend" to ::patchCefBrowserBackend,
        "${CEF_CLASS_PREFIX}frame/WindowsAcceleratedPaintBackend" to ::patchWindowsAcceleratedPaintBackend,
        "${CEF_CLASS_PREFIX}frame/LinuxAcceleratedPaintBackend" to ::patchLinuxAcceleratedPaintBackend,
        "${CEF_CLASS_PREFIX}frame/MacAcceleratedPaintBackend" to ::patchMacAcceleratedPaintBackend,
    )
    val deleted = setOf(
        "$CEF_GPU_TEXTURE.class",
        "$CEF_DIRECT_TEXTURE.class",
        "$CEF_DIRECT_TEXTURE\$DirectGlTexture.class",
    )
    rewriteJar(
        source = source,
        target = target,
        classPatches = classPatches,
        deletedClassEntries = deleted,
        resourcePatches = mapOf(
            "fabric.mod.json" to ::patchFabricModJson,
            JCEF_JAR to ::patchJcefJar,
        ),
        forbiddenClassNames = setOf(CEF_GPU_TEXTURE, CEF_DIRECT_TEXTURE),
    )
}

private fun patchJcefJar(bytes: ByteArray): ByteArray {
    val entries = mutableListOf<Triple<String, Boolean, ByteArray>>()
    ZipInputStream(ByteArrayInputStream(bytes)).use { input ->
        while (true) {
            val entry = input.nextEntry ?: break
            val content = if (entry.isDirectory) ByteArray(0) else input.readAllBytes()
            entries += Triple(entry.name, entry.isDirectory, content)
        }
    }
    val targetEntry = "$CEF_APP_HANDLER_ADAPTER.class"
    val matches = entries.count { !it.second && it.first == targetEntry }
    if (matches != 1) {
        throw GradleException("Expected one $targetEntry in $JCEF_JAR, found $matches")
    }

    val patched = ByteArrayOutputStream()
    ZipOutputStream(patched).use { output ->
        for ((name, directory, content) in entries) {
            val zipEntry = ZipEntry(name)
            zipEntry.timeLocal = ZIP_TIME
            output.putNextEntry(zipEntry)
            if (!directory) {
                if (name == targetEntry) {
                    val node = ClassNode()
                    ClassReader(content).accept(node, 0)
                    patchCefAppHandlerAdapter(node)
                    output.write(writeClassWithFrames(node))
                } else {
                    output.write(content)
                }
            }
            output.closeEntry()
        }
    }
    return patched.toByteArray()
}

private fun patchCefAppHandlerAdapter(node: ClassNode) {
    if (node.name != CEF_APP_HANDLER_ADAPTER) {
        throw GradleException("Unexpected class ${node.name} while patching $CEF_APP_HANDLER_ADAPTER")
    }
    val methodName = "sanitizeCommandLine"
    val methodDesc = "(Ljava/lang/String;L$CEF_COMMAND_LINE;)V"
    if (node.methods.any { it.name == methodName && it.desc == methodDesc }) {
        throw GradleException("$methodName already present in ${node.name}")
    }

    val onBefore = method(
        node,
        "onBeforeCommandLineProcessing",
        "(Ljava/lang/String;L$CEF_COMMAND_LINE;)V",
    )
    val injection = InsnList()
    injection.add(VarInsnNode(ALOAD, 1))
    injection.add(VarInsnNode(ALOAD, 2))
    injection.add(MethodInsnNode(INVOKESTATIC, CEF_APP_HANDLER_ADAPTER, methodName, methodDesc, false))
    onBefore.instructions.insert(injection)
    node.methods.add(buildCefCommandLineSanitizer(methodName, methodDesc))
}

private fun buildCefCommandLineSanitizer(name: String, desc: String): MethodNode {
    val method = MethodNode(ACC_PRIVATE or ACC_STATIC, name, desc, null, null)
    val code = method.instructions
    val returnLabel = LabelNode()
    val switchLoop = LabelNode()
    val appendSwitchLabel = LabelNode()
    val withValueLabel = LabelNode()
    val argumentsLabel = LabelNode()
    val argumentLoop = LabelNode()

    fun add(insn: AbstractInsnNode) = code.add(insn)
    fun load(local: Int) = add(VarInsnNode(ALOAD, local))
    fun store(local: Int) = add(VarInsnNode(ASTORE, local))
    fun jump(opcode: Int, label: LabelNode) = add(JumpInsnNode(opcode, label))
    fun call(owner: String, methodName: String, methodDesc: String, itf: Boolean = false) =
        add(MethodInsnNode(if (itf) INVOKEINTERFACE else INVOKEVIRTUAL, owner, methodName, methodDesc, itf))

    // Only the browser process receives the Java command line; CEF forwards the
    // filtered command line to the subprocesses it spawns.
    load(0)
    jump(IFNULL, returnLabel)
    load(0)
    call("java/lang/String", "isEmpty", "()Z")
    jump(IFEQ, returnLabel)
    load(1)
    jump(IFNULL, returnLabel)

    // Snapshot commands first: CefCommandLine has no removeSwitch API, so the
    // line is reset and rebuilt without Chromium's early-exit switches.
    load(1)
    call(CEF_COMMAND_LINE, "getSwitches", "()Ljava/util/Map;", true)
    store(2)
    load(1)
    call(CEF_COMMAND_LINE, "getArguments", "()Ljava/util/Vector;", true)
    store(3)
    load(1)
    call(CEF_COMMAND_LINE, "reset", "()V", true)

    load(2)
    jump(IFNULL, argumentsLabel)
    load(2)
    call("java/util/Map", "entrySet", "()Ljava/util/Set;", true)
    call("java/util/Set", "iterator", "()Ljava/util/Iterator;", true)
    store(4)

    add(switchLoop)
    load(4)
    call("java/util/Iterator", "hasNext", "()Z", true)
    jump(IFEQ, argumentsLabel)
    load(4)
    call("java/util/Iterator", "next", "()Ljava/lang/Object;", true)
    add(TypeInsnNode(CHECKCAST, "java/util/Map\$Entry"))
    store(5)
    load(5)
    call("java/util/Map\$Entry", "getKey", "()Ljava/lang/Object;", true)
    add(TypeInsnNode(CHECKCAST, "java/lang/String"))
    store(6)
    load(6)
    jump(IFNULL, switchLoop)
    load(6)
    add(LdcInsnNode("version"))
    call("java/lang/String", "equalsIgnoreCase", "(Ljava/lang/String;)Z")
    jump(IFNE, switchLoop)
    load(6)
    add(LdcInsnNode("product-version"))
    call("java/lang/String", "equalsIgnoreCase", "(Ljava/lang/String;)Z")
    jump(IFNE, switchLoop)
    load(5)
    call("java/util/Map\$Entry", "getValue", "()Ljava/lang/Object;", true)
    add(TypeInsnNode(CHECKCAST, "java/lang/String"))
    store(7)
    load(7)
    jump(IFNULL, appendSwitchLabel)
    load(7)
    call("java/lang/String", "isEmpty", "()Z")
    jump(IFEQ, withValueLabel)

    add(appendSwitchLabel)
    load(1)
    load(6)
    call(CEF_COMMAND_LINE, "appendSwitch", "(Ljava/lang/String;)V", true)
    jump(GOTO, switchLoop)

    add(withValueLabel)
    load(1)
    load(6)
    load(7)
    call(CEF_COMMAND_LINE, "appendSwitchWithValue", "(Ljava/lang/String;Ljava/lang/String;)V", true)
    jump(GOTO, switchLoop)

    add(argumentsLabel)
    load(3)
    jump(IFNULL, returnLabel)
    load(3)
    call("java/util/Vector", "iterator", "()Ljava/util/Iterator;")
    store(4)

    add(argumentLoop)
    load(4)
    call("java/util/Iterator", "hasNext", "()Z", true)
    jump(IFEQ, returnLabel)
    load(4)
    call("java/util/Iterator", "next", "()Ljava/lang/Object;", true)
    add(TypeInsnNode(CHECKCAST, "java/lang/String"))
    store(8)
    load(1)
    load(8)
    call(CEF_COMMAND_LINE, "appendArgument", "(Ljava/lang/String;)V", true)
    jump(GOTO, argumentLoop)

    add(returnLabel)
    add(InsnNode(RETURN))
    return method
}

private fun writeClassWithFrames(node: ClassNode): ByteArray {
    val writer = object : ClassWriter(ClassWriter.COMPUTE_FRAMES or ClassWriter.COMPUTE_MAXS) {
        override fun getCommonSuperClass(type1: String, type2: String): String {
            if (type1.startsWith("org/cef/") || type2.startsWith("org/cef/")) {
                return "java/lang/Object"
            }
            return super.getCommonSuperClass(type1, type2)
        }
    }
    node.accept(writer)
    return writer.toByteArray()
}

private fun patchAgentAdapter(source: File, target: File) {
    rewriteJar(
        source = source,
        target = target,
        classPatches = mapOf(
            STATE_VIEW_KT to ::patchStateViewKt,
            SIMULATED_PLAYER to ::patchSimulatedPlayer,
        ),
    )
}

private fun patchAgentFabric(source: File, target: File) {
    rewriteJar(
        source = source,
        target = target,
        resourcePatches = mapOf("fabric.mod.json" to ::patchFabricModJson),
    )
}

private fun patchGametestHarness(source: File, target: File) {
    rewriteJar(
        source = source,
        target = target,
        classPatches = mapOf(TEST_WORLD to ::patchTestWorld),
        resourcePatches = mapOf("fabric.mod.json" to ::patchFabricModJson),
    )
}

private fun rewriteJar(
    source: File,
    target: File,
    classPatches: Map<String, (ClassNode) -> Unit> = emptyMap(),
    deletedClassEntries: Set<String> = emptySet(),
    resourcePatches: Map<String, (ByteArray) -> ByteArray> = emptyMap(),
    forbiddenClassNames: Set<String> = emptySet(),
) {
    val processedClasses = mutableSetOf<String>()
    val processedResources = mutableSetOf<String>()
    val deletedSeen = mutableSetOf<String>()
    val knownClasses = classPatches.keys

    target.parentFile.mkdirs()
    val temp = File(target.parentFile, "${target.name}.tmp")
    temp.delete()
    ZipOutputStream(temp.outputStream().buffered()).use { output ->
        JarFile(source).use { jar ->
            for (entry in jar.entries()) {
                val zipEntry = ZipEntry(entry.name)
                zipEntry.timeLocal = ZIP_TIME

                if (entry.isDirectory) {
                    output.putNextEntry(zipEntry)
                    output.closeEntry()
                    continue
                }

                val bytes = jar.getInputStream(entry).use { it.readAllBytes() }
                val transformed = when {
                    entry.name in deletedClassEntries -> {
                        deletedSeen += entry.name
                        null
                    }
                    entry.name.endsWith(".class") -> {
                        val internalName = entry.name.removeSuffix(".class")
                        if (internalName in knownClasses) {
                            processedClasses += internalName
                            val node = ClassNode()
                            ClassReader(bytes).accept(node, 0)
                            classPatches.getValue(internalName)(node)
                            writeClass(node)
                        } else {
                            bytes
                        }
                    }
                    entry.name in resourcePatches -> {
                        processedResources += entry.name
                        resourcePatches.getValue(entry.name)(bytes)
                    }
                    else -> bytes
                }

                if (transformed == null) {
                    if (entry.name !in deletedClassEntries) {
                        throw GradleException("Unexpected skipped entry ${entry.name} in ${source.name}")
                    }
                    continue
                }

                if (entry.name.endsWith(".class")) {
                    val text = String(transformed, Charsets.ISO_8859_1)
                    for (forbidden in forbiddenClassNames) {
                        if (text.contains(forbidden)) {
                            throw GradleException("${entry.name} still references deleted class $forbidden")
                        }
                    }
                }

                output.putNextEntry(zipEntry)
                output.write(transformed)
                output.closeEntry()
            }
        }
    }

    checkComplete("patched classes", processedClasses, knownClasses, source)
    checkComplete("deleted classes", deletedSeen, deletedClassEntries, source)
    checkComplete("patched resources", processedResources, resourcePatches.keys, source)
    if (!temp.renameTo(target)) {
        temp.copyTo(target, overwrite = true)
        temp.delete()
    }
}

private fun checkComplete(label: String, actual: Set<String>, expected: Set<String>, source: File) {
    if (actual != expected) {
        throw GradleException(
            "Mismatched $label in ${source.name}: expected ${expected.sorted()}, got ${actual.sorted()}",
        )
    }
}

private fun writeClass(node: ClassNode): ByteArray {
    val writer = ClassWriter(ClassWriter.COMPUTE_MAXS)
    node.accept(writer)
    return writer.toByteArray()
}

private fun method(node: ClassNode, name: String, desc: String): MethodNode =
    node.methods.firstOrNull { it.name == name && it.desc == desc }
        ?: throw GradleException("Method $name$desc not found in ${node.name}")

private fun replaceBody(method: MethodNode, vararg instructions: AbstractInsnNode) {
    method.instructions.clear()
    method.tryCatchBlocks?.clear()
    method.localVariables?.clear()
    instructions.forEach(method.instructions::add)
}

private fun patchCefOffscreenBrowser(node: ClassNode) {
    val method = method(node, "sendKeyPress", "(III)V")
    var patched = 0
    for (insn in method.instructions.toArray()) {
        if (insn !is MethodInsnNode || insn.opcode != INVOKESPECIAL) {
            continue
        }
        if (insn.owner != "net/minecraft/client/input/KeyEvent" ||
            insn.name != "<init>" ||
            insn.desc != "(III)V"
        ) {
            continue
        }
        val mods = insn.previous as? VarInsnNode
        val keycode = mods?.previous as? VarInsnNode
        val key = keycode?.previous as? VarInsnNode
        val dup = key?.previous
        val allocation = dup?.previous as? TypeInsnNode
        val validSequence = mods?.opcode == ILOAD && mods.`var` == 3 &&
            keycode?.opcode == ILOAD && keycode.`var` == 2 &&
            key?.opcode == ILOAD && key.`var` == 1 &&
            dup?.opcode == DUP &&
            allocation?.opcode == NEW && allocation.desc == "net/minecraft/client/input/KeyEvent"
        if (!validSequence) {
            throw GradleException("Unexpected KeyEvent constructor operand sequence in ${node.name}")
        }
        method.instructions.insertBefore(insn, InsnNode(ICONST_0))
        insn.desc = "(IIIZ)V"
        patched++
    }
    if (patched != 1) {
        throw GradleException("Expected one KeyEvent constructor call in ${node.name}, patched $patched")
    }
}

private fun patchCefTextureRenderer(node: ClassNode) {
    replaceBody(method(node, "initialize", "()V"), InsnNode(RETURN))
}

private fun patchAcceleratedPaint(node: ClassNode) {
    replaceBody(method(node, "isEnabled", "()Z"), InsnNode(ICONST_0), InsnNode(IRETURN))
}

private fun patchCefAccelerationSupport(node: ClassNode) {
    replaceBody(method(node, "isX11AcceleratedPaintPossible", "()Z"), InsnNode(ICONST_0), InsnNode(IRETURN))
}

private fun patchCefBrowserBackend(node: ClassNode) {
    val method = method(
        node,
        "makeDependenciesAvailable",
        "(Lnet/ccbluex/liquidbounce/integration/task/TaskManager;Lkotlin/jvm/functions/Function0;)V",
    )
    var patched = 0
    for (insn in method.instructions.toArray()) {
        if (insn !is MethodInsnNode || insn.opcode != INVOKEVIRTUAL) {
            continue
        }
        if (insn.owner != "net/ccbluex/liquidbounce/cef/runtime/CefRuntimeSettings" ||
            insn.name != "appendCefSwitches" ||
            insn.desc != "([Ljava/lang/String;)V"
        ) {
            continue
        }
        // Chromium 158 refuses --disable-web-security unless a non-default
        // --user-data-dir is also on the command line. The per-launch cache
        // directory is already resolved before the switches are appended.
        val runtime = "net/ccbluex/liquidbounce/cef/runtime/CefRuntime"
        val settings = "net/ccbluex/liquidbounce/cef/runtime/CefRuntimeSettings"
        val insert = listOf(
            FieldInsnNode(GETSTATIC, runtime, "INSTANCE", "L$runtime;"),
            MethodInsnNode(INVOKEVIRTUAL, runtime, "getSettings", "()L$settings;", false),
            InsnNode(ICONST_1),
            TypeInsnNode(ANEWARRAY, "java/lang/String"),
            InsnNode(DUP),
            InsnNode(ICONST_0),
            LdcInsnNode("--user-data-dir="),
            FieldInsnNode(GETSTATIC, runtime, "INSTANCE", "L$runtime;"),
            MethodInsnNode(INVOKEVIRTUAL, runtime, "getSettings", "()L$settings;", false),
            MethodInsnNode(INVOKEVIRTUAL, settings, "getCacheDirectory", "()Ljava/io/File;", false),
            MethodInsnNode(INVOKEVIRTUAL, "java/io/File", "getAbsolutePath", "()Ljava/lang/String;", false),
            MethodInsnNode(INVOKEVIRTUAL, "java/lang/String", "concat", "(Ljava/lang/String;)Ljava/lang/String;", false),
            InsnNode(AASTORE),
            MethodInsnNode(INVOKEVIRTUAL, settings, "appendCefSwitches", "([Ljava/lang/String;)V", false),
        )
        var anchor: AbstractInsnNode = insn
        for (newInsn in insert) {
            method.instructions.insert(anchor, newInsn)
            anchor = newInsn
        }
        patched++
    }
    if (patched != 1) {
        throw GradleException("Expected one appendCefSwitches call in ${node.name}, patched $patched")
    }
}

private fun patchWindowsAcceleratedPaintBackend(node: ClassNode) {
    replaceBody(method(node, "importFrame", IMPORT_FRAME_DESC), InsnNode(ACONST_NULL), InsnNode(ARETURN))
    replaceBody(method(node, "importSharedTexture", "(JII)$ACCELERATED_PAINT_FRAME"), InsnNode(ACONST_NULL), InsnNode(ARETURN))
    val removed = node.methods.removeIf { it.name == "lambda\$importSharedTexture\$0" }
    if (!removed) {
        throw GradleException("Expected lambda\$importSharedTexture\$0 in ${node.name}")
    }
}

private fun patchLinuxAcceleratedPaintBackend(node: ClassNode) {
    replaceBody(method(node, "importFrame", IMPORT_FRAME_DESC), InsnNode(ACONST_NULL), InsnNode(ARETURN))
}

private fun patchMacAcceleratedPaintBackend(node: ClassNode) {
    replaceBody(method(node, "importFrame", IMPORT_FRAME_DESC), InsnNode(ACONST_NULL), InsnNode(ARETURN))
    replaceBody(method(node, "importIOSurface", "(JII)$ACCELERATED_PAINT_FRAME"), InsnNode(ACONST_NULL), InsnNode(ARETURN))
}

private fun patchSimulatedPlayer(node: ClassNode) {
    val constructor = node.methods.single { it.name == "<init>" && it.access and ACC_SYNTHETIC == 0 }
    val write = constructor.instructions.filterIsInstance<FieldInsnNode>().single {
        it.opcode == PUTFIELD && it.owner == SIMULATED_PLAYER && it.name == "wasTouchingWater" && it.desc == "Z"
    }
    // 26.4.1 reads water state from the fluid tracker already updated by this constructor.
    // Consume the receiver and boolean exactly as the obsolete field write did.
    constructor.instructions.set(write, InsnNode(POP2))
}

private fun patchStateViewKt(node: ClassNode) {
    val method = method(node, "toAgent", "(L$FLUID_STATE;)Lnet/ccbluex/agent/world/block/FluidState;")
    var patched = 0
    for (insn in method.instructions.toArray()) {
        if (insn !is MethodInsnNode || insn.opcode != INVOKEVIRTUAL) {
            continue
        }
        if (insn.owner != FLUID || insn.name != "isSame" || insn.desc != "(L$FLUID;)Z") {
            continue
        }
        var next = insn.next
        while (next is LabelNode || next is LineNumberNode) {
            next = next.next
        }
        if (next is FrameNode) {
            throw GradleException("Unexpected stack frame after Fluid.isSame in ${node.name}")
        }
        val branch = next as? JumpInsnNode
        if (branch == null || branch.opcode != IFEQ) {
            throw GradleException("Unexpected instruction after Fluid.isSame in ${node.name}")
        }
        method.instructions.remove(insn)
        branch.opcode = IF_ACMPNE
        patched++
    }
    if (patched != 2) {
        throw GradleException("Expected two Fluid.isSame calls in ${node.name}, patched $patched")
    }
}

private fun patchTestWorld(node: ClassNode) {
    val method = method(
        node,
        "configure\$net_ccbluex_gametest_harness",
        "(Lnet/minecraft/client/gui/screens/worldselection/WorldCreationUiState;)V",
    )
    var patched = 0
    for (insn in method.instructions.toArray()) {
        if (insn !is MethodInsnNode) {
            continue
        }
        if (insn.owner == REGISTRY_OPS && insn.name == "create" && insn.desc == OLD_REGISTRY_OPS_DESC) {
            insn.desc = NEW_REGISTRY_OPS_DESC
            patched++
        }
    }
    if (patched != 1) {
        throw GradleException("Expected one RegistryOps.create call in ${node.name}, patched $patched")
    }
}

private fun patchFabricModJson(bytes: ByteArray): ByteArray {
    val original = bytes.toString(Charsets.UTF_8)
    val pattern = Regex("(\"minecraft\"\\s*:\\s*\")~?26\\.3(\")")
    val matchCount = pattern.findAll(original).count()
    if (matchCount != 1) {
        throw GradleException("Expected one minecraft dependency in fabric.mod.json, found $matchCount")
    }
    val patched = pattern.replace(original) { "${it.groupValues[1]}>=26.2 <26.5${it.groupValues[2]}" }
    val root = JsonSlurper().parseText(patched) as? Map<*, *>
        ?: throw GradleException("fabric.mod.json is not a JSON object")
    val depends = root["depends"] as? Map<*, *>
        ?: throw GradleException("fabric.mod.json has no depends object")
    if (depends["minecraft"] != ">=26.2 <26.5") {
        throw GradleException("fabric.mod.json minecraft dependency was not patched")
    }
    return patched.toByteArray(Charsets.UTF_8)
}
