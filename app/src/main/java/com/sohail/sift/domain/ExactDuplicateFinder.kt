package com.sohail.sift.domain

import com.sohail.sift.data.model.MediaItem
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest

/**
 * Cached exact-content proof for one media item.
 *
 * [probe] is a cheap SHA-256 sample of the first and last bytes of the file.
 * [sha256] is the full-file SHA-256 hex string. A copy is "verified identical" only when
 * size and full SHA-256 match.
 */
data class ExactDigest(
    val mediaId: Long,
    val sizeBytes: Long,
    val dateModifiedSec: Long,
    val sha256: String,
    val probe: String = ""
) {
    fun matches(item: MediaItem): Boolean =
        sizeBytes == item.sizeBytes && dateModifiedSec == item.dateModifiedSec && sha256.isNotEmpty()
}

/** A group of two or more media items that have the same full SHA-256 digest. */
data class ExactDuplicateGroup(
    val sha256: String,
    val sizeBytes: Long,
    val items: List<MediaItem>
) {
    val totalBytes: Long get() = items.sumOf { it.sizeBytes }
}

/** Injectable byte access so digest logic is testable with plain JVM files and streams. */
interface DigestSource {
    /** Cheap head/tail probe. Returns null if the item cannot be read. */
    fun probe(item: MediaItem): String?

    /** Full SHA-256 hex string. Returns null if the item cannot be read. */
    fun sha256(item: MediaItem): String?
}

/** Stream based [DigestSource]. Pure JVM, no Android dependencies. */
class StreamDigestSource(
    private val open: (MediaItem) -> InputStream?
) : DigestSource {

    override fun probe(item: MediaItem): String? = runCatching {
        open(item)?.use { input ->
            val digest = MessageDigest.getInstance("SHA-256")
            val sample = readProbeSample(input, item.sizeBytes)
            digest.update(sample)
            hex(digest.digest())
        }
    }.getOrNull()

    override fun sha256(item: MediaItem): String? = runCatching {
        open(item)?.use { input ->
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
            hex(digest.digest())
        }
    }.getOrNull()

    private fun readProbeSample(input: InputStream, sizeBytes: Long): ByteArray {
        val prefix = readUpTo(input, PROBE_BYTES)
        if (sizeBytes <= PROBE_BYTES * 2L) {
            // Small file: the prefix sample plus the rest stays well under the probe budget.
            val out = ByteArrayOutputStream()
            out.write(prefix)
            val remaining = readUpTo(input, PROBE_BYTES * 2 - prefix.size)
            out.write(remaining)
            return out.toByteArray()
        }
        skipFully(input, sizeBytes - PROBE_BYTES * 2L)
        val suffix = readUpTo(input, PROBE_BYTES)
        val out = ByteArrayOutputStream(prefix.size + suffix.size)
        out.write(prefix)
        out.write(suffix)
        return out.toByteArray()
    }

    private fun readUpTo(input: InputStream, maxBytes: Int): ByteArray {
        if (maxBytes <= 0) return ByteArray(0)
        val buffer = ByteArray(maxBytes)
        var total = 0
        while (total < maxBytes) {
            val read = input.read(buffer, total, maxBytes - total)
            if (read <= 0) break
            total += read
        }
        return if (total == buffer.size) buffer else buffer.copyOf(total)
    }

    private fun skipFully(input: InputStream, bytes: Long) {
        var remaining = bytes
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
                continue
            }
            // Some content streams return 0 for skip; fall back to reading.
            val buffer = ByteArray(minOf(BUFFER_SIZE.toLong(), remaining).toInt())
            val read = input.read(buffer)
            if (read <= 0) break
            remaining -= read
        }
    }

    companion object {
        const val PROBE_BYTES = 4096
        private const val BUFFER_SIZE = 64 * 1024

        private fun hex(bytes: ByteArray): String {
            val out = StringBuilder(bytes.size * 2)
            for (b in bytes) {
                val v = b.toInt() and 0xFF
                out.append(HEX[v ushr 4]).append(HEX[v and 0x0F])
            }
            return out.toString()
        }

        private const val HEX = "0123456789abcdef"
    }
}

/**
 * Finds byte-identical media copies with a cheap size filter first, then a head/tail probe,
 * and only then a full SHA-256 read. Large files above [MAX_DIGEST_BYTES] are skipped by policy.
 */
object ExactDuplicateFinder {

    /** Size cap for full-file hashing. Larger files are not hashed in this release. */
    const val MAX_DIGEST_BYTES: Long = 256L * 1024L * 1024L

    /** Groups of items that share the same non-zero size and are within the digest size cap. */
    fun candidateSizeGroups(
        items: List<MediaItem>,
        maxDigestBytes: Long = MAX_DIGEST_BYTES
    ): List<List<MediaItem>> = items
        .asSequence()
        .filter { it.sizeBytes in 1L..maxDigestBytes }
        .groupBy { it.sizeBytes }
        .values
        .filter { it.size >= 2 }
        .toList()

    /** How many items in duplicate-size groups still need a full digest. */
    fun missingDigestCount(
        items: List<MediaItem>,
        cached: Map<Long, ExactDigest>,
        maxDigestBytes: Long = MAX_DIGEST_BYTES
    ): Int = candidateSizeGroups(items, maxDigestBytes).sumOf { group ->
        group.count { item -> cached[item.id]?.matches(item) != true }
    }

    /**
     * Finds exact duplicate groups among [items].
     *
     * - Items grouped by size (must match exactly).
     * - Probe hash (first/last 4 KB) groups size-collision candidates.
     * - Only probe matches get a full SHA-256. Cached digests are reused when the file
     *   size and modified time did not change.
     * - Newly computed digests are passed to [onDigests] in chunks for persistence.
     */
    suspend fun findGroups(
        items: List<MediaItem>,
        cached: Map<Long, ExactDigest>,
        source: DigestSource,
        maxDigestBytes: Long = MAX_DIGEST_BYTES,
        chunkSize: Int = 32,
        onDigests: suspend (List<ExactDigest>) -> Unit = {}
    ): List<ExactDuplicateGroup> {
        val groups = ArrayList<ExactDuplicateGroup>()
        val pending = ArrayList<ExactDigest>()

        suspend fun flush() {
            if (pending.isNotEmpty()) {
                onDigests(pending.toList())
                pending.clear()
            }
        }

        for (sizeGroup in candidateSizeGroups(items, maxDigestBytes)) {
            val probeById = HashMap<Long, String>(sizeGroup.size)
            for (item in sizeGroup) {
                val cachedValid = cached[item.id]?.takeIf { it.matches(item) }
                val cachedProbe = cachedValid?.probe?.takeIf { it.isNotEmpty() }
                val probe = cachedProbe ?: source.probe(item)
                if (!probe.isNullOrEmpty()) probeById[item.id] = probe
            }
            val byProbe = probeById.entries.groupBy({ it.value }, { it.key })
            for ((probe, ids) in byProbe) {
                if (ids.size < 2) continue
                val bySha = LinkedHashMap<String, MutableList<MediaItem>>()
                for (id in ids) {
                    val item = sizeGroup.first { it.id == id }
                    val cachedValid = cached[id]?.takeIf { it.matches(item) }
                    val cachedSha = cachedValid?.sha256?.takeIf { it.isNotEmpty() }
                    val sha = cachedSha ?: source.sha256(item)
                    if (sha.isNullOrEmpty()) continue
                    if (cachedSha == null || cachedValid?.probe.isNullOrEmpty()) {
                        pending.add(
                            ExactDigest(
                                mediaId = item.id,
                                sizeBytes = item.sizeBytes,
                                dateModifiedSec = item.dateModifiedSec,
                                sha256 = sha,
                                probe = probe
                            )
                        )
                        if (pending.size >= chunkSize) flush()
                    }
                    bySha.getOrPut(sha) { ArrayList() }.add(item)
                }
                for ((sha, members) in bySha) {
                    if (members.size >= 2) {
                        groups.add(
                            ExactDuplicateGroup(
                                sha256 = sha,
                                sizeBytes = members.first().sizeBytes,
                                items = members.sortedWith(compareBy({ it.dateTakenMs }, { it.id }))
                            )
                        )
                    }
                }
            }
        }
        flush()
        return groups.sortedByDescending { it.totalBytes }
    }

    /**
     * Groups active items using already cached digests only. No file I/O.
     * Items whose cached digest does not match current size/modified time are ignored.
     */
    fun groupsFromDigests(
        items: List<MediaItem>,
        digests: Map<Long, ExactDigest>
    ): List<ExactDuplicateGroup> {
        val bySha = HashMap<String, MutableList<MediaItem>>()
        val shaById = HashMap<Long, String>()
        for (item in items) {
            val digest = digests[item.id]?.takeIf { it.matches(item) } ?: continue
            bySha.getOrPut(digest.sha256) { ArrayList() }.add(item)
            shaById[item.id] = digest.sha256
        }
        return bySha.entries
            .filter { it.value.size >= 2 }
            .map { (sha, members) ->
                ExactDuplicateGroup(
                    sha256 = sha,
                    sizeBytes = members.first().sizeBytes,
                    items = members.sortedWith(compareBy({ it.dateTakenMs }, { it.id }))
                )
            }
            .sortedByDescending { it.totalBytes }
    }
}
