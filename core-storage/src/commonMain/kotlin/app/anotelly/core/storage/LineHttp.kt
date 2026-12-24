package app.anotelly.core.storage

/** One request whose answer is read line by line as it comes. The platforms' network; tests give a made-up one. */
interface LineHttp {
    class Failed(val status: Int, val body: String) : Exception("HTTP $status")
    /** [body] null: GET. [onLine] is called on a background thread. Throws [Failed] for any status but 2xx. */
    suspend fun lines(url: String, headers: Map<String, String>, body: String?, onLine: (String) -> Unit)
}

/** Seals small secrets (keys of services) so only this person on this device can open them. */
interface SecretBox { fun seal(data: ByteArray): ByteArray; fun open(data: ByteArray): ByteArray? }
