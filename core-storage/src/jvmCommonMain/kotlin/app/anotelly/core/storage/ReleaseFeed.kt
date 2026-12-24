package app.anotelly.core.storage

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest

/** A file of a published release: where it is and what its bytes must add up to. */
class ReleaseFile(val version: String, val url: String, val sha256: String)

/** The newest release of the download repository (docs/features/updates.md). Blocking: call off the screen thread. */
class ReleaseFeed(private val repo: String = "mayan-124/anotelly-download") {
    /** The newest release's [asset], or null when it has none or says nothing about its bytes. */
    fun latest(asset: String): ReleaseFile? {
        val json = open("https://api.github.com/repos/$repo/releases/latest").use { it.readBytes().decodeToString() }
        val (version, urls) = read(json) ?: return null
        val url = urls[asset] ?: return null
        val sums = urls["SHA256SUMS.txt"] ?: return null
        val sha = sumOf(open(sums).use { it.readBytes().decodeToString() }, asset) ?: return null
        return ReleaseFile(version, url, sha)
    }

    /** The version and the files (name to address) of a release as GitHub describes it; addresses elsewhere are dropped. */
    fun read(json: String): Pair<String, Map<String, String>>? {
        val version = Regex("\"tag_name\"\\s*:\\s*\"v?([0-9][0-9.]*)\"").find(json)?.groupValues?.get(1) ?: return null
        val own = "https://github.com/$repo/releases/download/"
        val urls = Regex("\"browser_download_url\"\\s*:\\s*\"([^\"]+)\"").findAll(json).map { it.groupValues[1] }.filter { it.startsWith(own) }
        return version to urls.associateBy { it.substringAfterLast('/') }
    }

    /** The sum of [name] in a `SHA256SUMS.txt`. */
    fun sumOf(text: String, name: String): String? =
        text.lineSequence().map { it.trim().split(Regex("\\s+")) }.firstOrNull { it.size == 2 && it[1] == name && it[0].length == 64 }?.get(0)?.lowercase()

    /** Saves [file] as [to]; [to] is only there when every byte is right. */
    fun download(file: ReleaseFile, to: File, percent: (Int) -> Unit) {
        to.parentFile?.mkdirs(); to.delete()
        val part = File(to.path + ".part")
        val digest = MessageDigest.getInstance("SHA-256")
        val c = connect(file.url)
        try {
            val size = c.contentLengthLong
            var done = 0L; var said = -1
            c.inputStream.use { from ->
                part.outputStream().use { out ->
                    val b = ByteArray(1 shl 16)
                    while (true) {
                        val n = from.read(b); if (n < 0) break
                        out.write(b, 0, n); digest.update(b, 0, n); done += n
                        val p = if (size > 0) (done * 100 / size).toInt() else 0
                        if (p != said) { said = p; percent(p) }
                    }
                }
            }
        } finally { c.disconnect() }
        if (digest.digest().joinToString("") { "%02x".format(it) } != file.sha256) { part.delete(); throw IOException("The file did not arrive whole.") }
        if (!part.renameTo(to)) throw IOException("The file could not be saved.")
    }

    private fun open(url: String) = connect(url).inputStream

    private fun connect(url: String): HttpURLConnection {
        require(url.startsWith("https://")) { "only https" }
        val c = URI(url).toURL().openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 60_000; c.setRequestProperty("User-Agent", "Anotelly")
        if (c.responseCode !in 200..299) { c.disconnect(); throw IOException("no answer (${c.responseCode})") }
        return c
    }
}
