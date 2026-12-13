package io.github.srxnvseid.goodbyedpi.update

/**
 * Minimal semantic version: `v0.1.0`, `0.2.1`, `v1.0.0-rc1`, `v0.2.0-beta.2`.
 * A stable release is newer than any pre-release of the same core version.
 */
data class SemVer(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: String? = null
) : Comparable<SemVer> {

    val isPreRelease: Boolean
        get() = !preRelease.isNullOrEmpty()

    override fun compareTo(other: SemVer): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)
        val a = preRelease?.takeIf { it.isNotEmpty() }
        val b = other.preRelease?.takeIf { it.isNotEmpty() }
        if (a == null && b == null) return 0
        if (a == null) return 1
        if (b == null) return -1
        return comparePre(a, b)
    }

    /**
     * Android versionCode for this version. Must grow with every release:
     * major * 1_000_000 + minor * 10_000 + patch * 100 + channel, where a stable
     * build uses 99 and pre-releases use 0..89 (alpha < beta < rc).
     * Keep in sync with app/build.gradle.kts.
     */
    fun versionCode(): Int {
        val channel = if (!isPreRelease) 99 else preReleaseRank(preRelease!!)
        return major * 1_000_000 + minor * 10_000 + patch * 100 + channel
    }

    override fun toString(): String = buildString {
        append(major).append('.').append(minor).append('.').append(patch)
        if (isPreRelease) append('-').append(preRelease)
    }

    companion object {
        private val REGEX = Regex(
            "^[vV]?(\\d{1,4})(?:\\.(\\d{1,4}))?(?:\\.(\\d{1,4}))?" +
                "(?:-([0-9A-Za-z][0-9A-Za-z.-]*))?(?:\\+[0-9A-Za-z.-]+)?$"
        )

        fun parse(tag: String?): SemVer? {
            if (tag == null) return null
            val m = REGEX.matchEntire(tag.trim()) ?: return null
            return SemVer(
                m.groupValues[1].toInt(),
                m.groupValues[2].ifEmpty { "0" }.toInt(),
                m.groupValues[3].ifEmpty { "0" }.toInt(),
                m.groupValues[4].ifEmpty { null }
            )
        }

        internal fun preReleaseRank(pre: String): Int {
            val lower = pre.lowercase()
            val base = when {
                lower.startsWith("alpha") || lower.startsWith("a") -> 0
                lower.startsWith("beta") || lower.startsWith("b") -> 30
                lower.startsWith("rc") || lower.startsWith("pre") -> 60
                else -> 0
            }
            val num = Regex("(\\d+)").findAll(lower).lastOrNull()?.value?.toIntOrNull() ?: 0
            return base + num.coerceIn(0, 29)
        }

        private fun comparePre(a: String, b: String): Int {
            val pa = a.split('.')
            val pb = b.split('.')
            for (i in 0 until minOf(pa.size, pb.size)) {
                val c = compareIdentifier(pa[i], pb[i])
                if (c != 0) return c
            }
            return pa.size.compareTo(pb.size)
        }

        private fun compareIdentifier(a: String, b: String): Int {
            val na = a.toLongOrNull()
            val nb = b.toLongOrNull()
            if (na != null && nb != null) return na.compareTo(nb)
            if (na != null) return -1
            if (nb != null) return 1
            // Natural order so that rc2 < rc10.
            val ma = Regex("^(\\D*)(\\d*)(.*)$").matchEntire(a)!!
            val mb = Regex("^(\\D*)(\\d*)(.*)$").matchEntire(b)!!
            val prefix = ma.groupValues[1].compareTo(mb.groupValues[1])
            if (prefix != 0) return prefix
            val da = ma.groupValues[2].toLongOrNull() ?: -1L
            val db = mb.groupValues[2].toLongOrNull() ?: -1L
            if (da != db) return da.compareTo(db)
            return ma.groupValues[3].compareTo(mb.groupValues[3])
        }
    }
}

/**
 * > 0 when [candidateTag] is newer than [currentVersionName], 0 when equal,
 * < 0 when older. Unparsable candidates count as older (never offered as an
 * update); an unparsable current version makes any valid candidate newer.
 */
fun compareVersions(candidateTag: String, currentVersionName: String): Int {
    val candidate = SemVer.parse(candidateTag) ?: return -1
    val current = SemVer.parse(currentVersionName) ?: return 1
    return candidate.compareTo(current)
}
