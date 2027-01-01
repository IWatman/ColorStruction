package com.colorstruction.update

/**
 * An Android release version `major.minor.patch`, ordered like its published versionCode.
 * The legacy encoding reserves two digits each for minor and patch.
 */
data class Version(val major: Int, val minor: Int, val patch: Int) : Comparable<Version> {

    override fun compareTo(other: Version): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        return patch.compareTo(other.patch)
    }

    override fun toString(): String = "$major.$minor.$patch"

    companion object {
        // Keep in sync with app/build.gradle.kts; only this parser also accepts the tag prefix.
        private val FORMAT = Regex("v?(0|[1-9][0-9]*)\\.(0|[1-9][0-9]?)\\.(0|[1-9][0-9]?)")

        /**
         * Parses a GitHub tag (`"v0.1.0"`) or the installed version name (`"0.1.0"`).
         * Rejects versions that the release build cannot assign a valid monotonic versionCode.
         */
        fun parse(raw: String): Version? {
            val (majorText, minorText, patchText) = FORMAT.matchEntire(raw)?.destructured ?: return null
            val major = majorText.toIntOrNull() ?: return null
            val minor = minorText.toInt()
            val patch = patchText.toInt()
            val code = major * 10_000L + minor * 100L + patch
            return if (code in 1L..2_100_000_000L) Version(major, minor, patch) else null
        }
    }
}

/**
 * True when [remoteTag] (`"v1.2.0"`) is newer than [currentVersionName] (`"1.1.9"`).
 * Unparsable input is treated as "not newer" so a broken tag can never trigger an update.
 */
fun isNewer(remoteTag: String, currentVersionName: String): Boolean {
    val remote = Version.parse(remoteTag) ?: return false
    val current = Version.parse(currentVersionName) ?: return false
    return remote > current
}
