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
package net.ccbluex.liquidbounce.utils.io

import it.unimi.dsi.fastutil.io.FastByteArrayOutputStream
import net.ccbluex.liquidbounce.features.addon.AddonApi
import org.apache.commons.io.function.IOConsumer
import java.io.IOException
import java.io.OutputStream
import java.lang.foreign.Arena
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.security.NoSuchAlgorithmException
import java.util.Base64
import kotlin.io.path.fileSize
import kotlin.io.path.inputStream
import kotlin.math.min

/**
 * Moves this path to [target], replacing [target] if it already exists.
 *
 * The move is performed atomically when the platform and file stores allow it
 * (`StandardCopyOption.ATOMIC_MOVE`). If an atomic replace is not supported
 * (for example when source and target are on different file stores) or the
 * implementation refuses to replace an existing target under `ATOMIC_MOVE`,
 * the operation falls back to a non-atomic `REPLACE_EXISTING` move.
 *
 * The fallback is not crash-safe: a failure or interruption in the middle may
 * leave [target] deleted, truncated, or otherwise inconsistent. Callers that
 * require an all-or-nothing replace must keep source and target on the same
 * file store and treat [AtomicMoveNotSupportedException] as fatal instead of
 * using this helper.
 *
 * Replacing a non-empty directory is not supported and still fails with
 * [java.nio.file.DirectoryNotEmptyException] or another [IOException].
 *
 * @return [target]
 * @throws IOException if the move fails
 * @throws java.nio.file.DirectoryNotEmptyException if [target] is a non-empty directory
 * @throws SecurityException if the security manager denies the operation
 */
@AddonApi
@Throws(IOException::class)
fun Path.atomicMoveTo(target: Path): Path {
    return try {
        Files.move(
            this,
            target,
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING,
        )
    } catch (first: AtomicMoveNotSupportedException) {
        replaceExisting(target, first)
    } catch (first: FileAlreadyExistsException) {
        replaceExisting(target, first)
    }
}

@Throws(IOException::class)
private fun Path.replaceExisting(target: Path, cause: IOException): Path =
    try {
        Files.move(this, target, StandardCopyOption.REPLACE_EXISTING)
    } catch (e: IOException) {
        e.addSuppressed(cause)
        throw e
    }

/**
 * Writes this file through [writer], which receives a temporary sibling path, and moves the result
 * over this file only once the write succeeded, so a failed write leaves this file untouched.
 *
 * The temporary file only survives a failed cleanup, which is reported as a suppressed exception.
 *
 * @throws IOException if writing, the move, or the cleanup of the temporary file fails
 */
@AddonApi
@Throws(IOException::class)
fun Path.atomicWrite(writer: IOConsumer<Path>) {
    val tempPath = Files.createTempFile(toAbsolutePath().parent, "$fileName.", ".tmp")
    try {
        writer.accept(tempPath)
        tempPath.atomicMoveTo(this)
    } catch (failure: Throwable) {
        // A failed cleanup must not hide why the write failed.
        try {
            Files.deleteIfExists(tempPath)
        } catch (cleanup: IOException) {
            failure.addSuppressed(cleanup)
        }
        throw failure
    }
}

private const val MMAP_THRESHOLD = 128 * 1024

/**
 * Computes the message digest of this file using the specified **[algorithm]**.
 *
 * The file is processed incrementally to avoid loading large files entirely
 * into memory.
 *
 * @param algorithm the name of the digest algorithm (e.g. `SHA-256`, `SHA-512`, or `MD5`)
 * @param chunkSize the maximum number of bytes processed per chunk.
 * Must be greater than 0. Defaults to 1 GiB.
 * @return the resulting message digest as a byte array
 * @throws IllegalArgumentException if [chunkSize] is not greater than 0
 * @throws IOException if an I/O error occurs while reading the file
 * @throws NoSuchAlgorithmException if the specified algorithm is not available
 */
@AddonApi
@Throws(IOException::class, NoSuchAlgorithmException::class)
@JvmOverloads
fun Path.digest(algorithm: String, chunkSize: Long = 1L shl 30): ByteArray {
    require(chunkSize > 0) { "chunk size must be > 0, actual: $chunkSize" }
    val digest = MessageDigest.getInstance(algorithm)

    FileChannel.open(this, setOf(StandardOpenOption.READ)).use { channel ->
        val size = channel.size()
        if (size <= MMAP_THRESHOLD) {
            // MessageDigest#update(ByteBuffer) has fast path for heap buffer
            val buffer = ByteBuffer.allocate(size.toInt())
            while (buffer.hasRemaining()) {
                if (channel.read(buffer) == -1) {
                    break
                }
            }
            buffer.flip()
            digest.update(buffer)
        } else {
            var offset = 0L
            while (offset < size) {
                val length = min(chunkSize, size - offset)

                Arena.ofConfined().use { arena ->
                    val segment = channel.map(
                        FileChannel.MapMode.READ_ONLY,
                        offset,
                        length,
                        arena
                    )
                    digest.update(segment.asByteBuffer())
                }
                offset += length
            }
        }
    }

    return digest.digest()
}

private fun Path.readAsBase64(output: OutputStream) {
    this.inputStream().use { input ->
        Base64.getEncoder().wrap(output).use { base64 ->
            input.transferTo(base64)
        }
    }
}

fun Path.readAsBase64(): String {
    val output = FastByteArrayOutputStream(Math.toIntExact(((this.fileSize() + 2) / 3) * 4))
    this.readAsBase64(output)
    return output.toString(Charsets.US_ASCII)
}
