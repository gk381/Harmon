package com.nimaa.hidara.data.update

/** Release routing is independent of music providers and the upstream project. */
object HarmonUpdatePolicy {
    fun validRepository(repo: String): Boolean =
        Regex("[A-Za-z0-9-]+/[A-Za-z0-9_.-]+").matches(repo) &&
            repo.substringAfter('/') !in listOf(".", "..") &&
            !repo.equals("FlinnZee/hidara-android", ignoreCase = true)

    fun validVersion(version: String): Boolean = Regex("[0-9]+\\.[0-9]+\\.[0-9]+").matches(version)

    fun feed(repo: String): String? = if (validRepository(repo))
        "https://github.com/$repo/releases/latest/download/android.json" else null

    // Version-specific asset URLs avoid a race if another release appears during download.
    fun validAsset(repo: String, asset: String, version: String): Boolean =
        validRepository(repo) && validVersion(version) &&
            asset == "https://github.com/$repo/releases/download/v$version/Harmon-$version.apk"
}
