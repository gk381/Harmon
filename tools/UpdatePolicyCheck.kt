import com.nimaa.hidara.data.update.HarmonUpdatePolicy as P
fun main() {
    val repo = "Example/Harmon"
    val version = "0.15.5"
    val good = "https://github.com/$repo/releases/download/v$version/Harmon-$version.apk"
    val cases = listOf(
        P.feed(repo) == "https://github.com/$repo/releases/latest/download/android.json",
        P.validAsset(repo, good, version),
        P.feed("") == null,
        P.feed("FlinnZee/hidara-android") == null,
        P.feed("flinnzee/HIDARA-ANDROID") == null,
        P.feed("Example/..") == null,
        P.feed("Example/Harmon/other") == null,
        !P.validAsset(repo, good.replace("https:", "http:"), version),
        !P.validAsset(repo, good.replace("Example", "SomeoneElse"), version),
        !P.validAsset(repo, good + "?x=1", version),
        !P.validAsset(repo, good, "0.15.6"),
        !P.validAsset(repo, good.replace("github.com", "github.com.evil.invalid"), version),
        !P.validVersion("0.15.5-staging"),
        !P.validAsset(repo, good.replace("download/v$version", "latest/download"), version)
    )
    cases.forEachIndexed { index, passed -> check(passed) { "Case ${index+1} failed" } }
    println("Update routing: ${cases.size}/${cases.size} passed")
}
