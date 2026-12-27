package com.calicoledger.app.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class SemanticVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val rcNumber: Int? = null,
) : Comparable<SemanticVersion> {

    override fun compareTo(other: SemanticVersion): Int {
        compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch }).let { base ->
            if (base != 0) return base
        }
        return when {
            this.rcNumber == null && other.rcNumber == null -> 0
            this.rcNumber == null -> 1 // stable > rc
            other.rcNumber == null -> -1 // rc < stable
            else -> this.rcNumber.compareTo(other.rcNumber)
        }
    }

    override fun toString(): String = if (rcNumber != null) {
        "$major.$minor.$patch-rc$rcNumber"
    } else {
        "$major.$minor.$patch"
    }

    companion object {
        private val SEMVER_REGEX = Regex(
            pattern = "^v?(\\d+)\\.(\\d+)\\.(\\d+)(?:-rc(\\d+))?$",
            option = RegexOption.IGNORE_CASE,
        )

        fun parse(raw: String): SemanticVersion? {
            val match = SEMVER_REGEX.matchEntire(raw.trim()) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].toIntOrNull() ?: return null
            val patch = match.groupValues[3].toIntOrNull() ?: return null
            val rc = match.groupValues[4].takeIf { it.isNotEmpty() }?.toIntOrNull()
            if (match.groupValues[4].isNotEmpty() && rc == null) return null
            return SemanticVersion(major = major, minor = minor, patch = patch, rcNumber = rc)
        }
    }
}

@Serializable
data class GitHubReleaseAsset(
    val name: String,
    @SerialName("browser_download_url") val browserDownloadUrl: String,
    val size: Long = 0L,
)

@Serializable
data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String,
    val name: String = "",
    val body: String = "",
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    @SerialName("html_url") val htmlUrl: String = "",
    val assets: List<GitHubReleaseAsset> = emptyList(),
)

data class UpdateCandidate(
    val tagName: String,
    val version: SemanticVersion,
    val isPrerelease: Boolean,
    val title: String,
    val releaseNotes: String,
    val releasePageUrl: String,
    val apkAssetName: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val checksumsDownloadUrl: String?,
)

fun selectLatestUpdate(
    currentVersionName: String,
    releases: List<GitHubReleaseDto>,
    includePrerelease: Boolean,
): UpdateCandidate? {
    val currentVersion = SemanticVersion.parse(currentVersionName) ?: return null

    var best: UpdateCandidate? = null
    for (release in releases) {
        if (release.draft) continue
        val parsed = SemanticVersion.parse(release.tagName) ?: continue
        val isPrerelease = release.prerelease || parsed.rcNumber != null
        if (isPrerelease && !includePrerelease) continue
        if (parsed <= currentVersion) continue

        val apkAsset = release.assets.firstOrNull {
            it.name.endsWith(".apk", ignoreCase = true) &&
                it.name.contains("personalFull", ignoreCase = true)
        } ?: release.assets.firstOrNull {
            it.name.endsWith(".apk", ignoreCase = true)
        } ?: continue

        val checksumsAsset = release.assets.firstOrNull {
            it.name.equals("SHA256SUMS.txt", ignoreCase = true)
        }

        if (best == null || parsed > best.version) {
            best = UpdateCandidate(
                tagName = release.tagName,
                version = parsed,
                isPrerelease = isPrerelease,
                title = release.name.ifBlank { release.tagName },
                releaseNotes = release.body.trim(),
                releasePageUrl = release.htmlUrl,
                apkAssetName = apkAsset.name,
                apkDownloadUrl = apkAsset.browserDownloadUrl,
                apkSizeBytes = apkAsset.size,
                checksumsDownloadUrl = checksumsAsset?.browserDownloadUrl,
            )
        }
    }
    return best
}

fun parseSha256FromChecksums(checksumsText: String, targetFileName: String): String? {
    val lineRegex = Regex("^([0-9a-fA-F]{64})\\s+[\\s*]?(.+)$")
    for (rawLine in checksumsText.lineSequence()) {
        val match = lineRegex.matchEntire(rawLine.trim()) ?: continue
        val hash = match.groupValues[1].lowercase()
        val fileName = match.groupValues[2].trim().substringAfterLast('/')
        if (fileName.equals(targetFileName, ignoreCase = true)) {
            return hash
        }
    }
    return null
}

fun formatUpdateDownloadProgress(
    progressPercent: Int,
    downloadedBytes: Long,
    totalBytes: Long,
): String {
    val safePercent = progressPercent.coerceIn(0, 100)
    val doneMb = (downloadedBytes.coerceAtLeast(0L) / (1024.0 * 1024.0))
    val totalMb = (totalBytes.coerceAtLeast(0L) / (1024.0 * 1024.0)).coerceAtLeast(0.1)
    val doneText = String.format(java.util.Locale.US, "%.1f", doneMb)
    val totalText = String.format(java.util.Locale.US, "%.1f", totalMb)
    return "下载中 ${safePercent}%（$doneText / $totalText MB）"
}
