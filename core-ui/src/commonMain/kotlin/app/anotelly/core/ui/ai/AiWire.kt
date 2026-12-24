package app.anotelly.core.ui.ai

import app.anotelly.core.storage.LineHttp
import kotlinx.serialization.json.*
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** The services Anotelly can speak to, each in its own language. */
enum class AiService(
    val id: String, val label: String, val address: String,
    /** Used until the user picks one from the service's own list; empty: they pick first. */
    val model: String, val needsKey: Boolean, val keyPage: String, val help: String,
) {
    Claude("claude", "Claude", "https://api.anthropic.com", "claude-opus-5-6", true, "https://platform.claude.com/settings/keys", "Made by Anthropic. Create a key in the Claude Console. It is paid by use, apart from a Claude subscription."),
    OpenAi("openai", "ChatGPT (OpenAI)", "https://api.openai.com/v1", "", true, "https://platform.openai.com/api-keys", "Create a key on OpenAI's platform page. It is paid by use, apart from a ChatGPT subscription."),
    Gemini("gemini", "Gemini (Google)", "https://generativelanguage.googleapis.com/v1beta", "", true, "https://aistudio.google.com/apikey", "Create a key in Google AI Studio."),
    Other("other", "Another service", "https://openrouter.ai/api/v1", "", true, "", "Any service that speaks OpenAI's format: OpenRouter, Groq, DeepSeek, Mistral and others. Enter its address and your key."),
    Ollama("ollama", "On my computer (Ollama)", "http://localhost:11434/v1", "", false, "https://ollama.com/download", "Free and works without internet. Install Ollama, get a model with it, then choose it here. Your notes never leave the computer."),
    ;
    companion object { fun of(id: String?) = entries.firstOrNull { it.id == id } }
}

/** How a service is used. The key is kept elsewhere ([AiState]). */
data class AiAccount(val service: AiService, val model: String = service.model, val address: String = service.address) {
    /** Https everywhere; plain http only to the user's own computer or home network. */
    fun safe(): Boolean {
        val a = address.trim()
        if (a.startsWith("https://", true)) return a.length > 10
        if (!a.startsWith("http://", true)) return false
        val host = a.drop(7).substringBefore('/').substringBeforeLast(':').lowercase()
        return host == "localhost" || host == "127.0.0.1" || host == "[::1]" || host.startsWith("192.168.") && host.all { it.isDigit() || it == '.' } || host.startsWith("10.") && host.all { it.isDigit() || it == '.' }
    }
}

class AiPicture(val png: ByteArray)
class AiTurn(val mine: Boolean, val text: String, val picture: AiPicture? = null)

/** What went wrong, in words for the user. */
class AiTrouble(message: String) : Exception(message)

/** Why an answer ended. */
enum class AiEnd { Done, TooLong, Declined }

/** The requests and answers of each service. Pure, so every one is tested without a network. */
@OptIn(ExperimentalEncodingApi::class)
object AiWire {
    class Request(val url: String, val headers: Map<String, String>, val body: String?)
    sealed interface Piece { class Words(val text: String) : Piece; class End(val why: AiEnd) : Piece; class Trouble(val text: String) : Piece }

    private const val CLAUDE_VERSION = "2026-10-21"
    private const val ROOM = 16_000
    private val json = Json { ignoreUnknownKeys = true }

    private fun headers(a: AiAccount, key: String): Map<String, String> = mapOf("Content-Type" to "application/json") + when (a.service) {
        AiService.Claude -> mapOf("x-api-key" to key, "anthropic-version" to CLAUDE_VERSION)
        AiService.Gemini -> mapOf("x-goog-api-key" to key)
        else -> if (key.isEmpty()) emptyMap() else mapOf("Authorization" to "Bearer $key")
    }
    private fun base(a: AiAccount) = a.address.trim().trimEnd('/')
    /** A model's name goes into Gemini's address: only what such names are made of. */
    private fun name(m: String) = m.trim().removePrefix("models/").filter { it.isLetterOrDigit() || it in "-._:" }

    fun ask(a: AiAccount, key: String, system: String, turns: List<AiTurn>): Request = when (a.service) {
        AiService.Claude -> Request(base(a) + "/v1/messages", headers(a, key), buildJsonObject {
            put("model", a.model); put("max_tokens", ROOM); put("stream", true); put("system", system)
            putJsonArray("messages") {
                for (t in turns) addJsonObject {
                    put("role", if (t.mine) "user" else "assistant")
                    putJsonArray("content") {
                        t.picture?.let { p -> addJsonObject { put("type", "image"); putJsonObject("source") { put("type", "base64"); put("media_type", "image/png"); put("data", Base64.encode(p.png)) } } }
                        addJsonObject { put("type", "text"); put("text", t.text) }
                    }
                }
            }
        }.toString())
        AiService.Gemini -> Request("${base(a)}/models/${name(a.model)}:streamGenerateContent?alt=sse", headers(a, key), buildJsonObject {
            putJsonObject("system_instruction") { putJsonArray("parts") { addJsonObject { put("text", system) } } }
            putJsonArray("contents") {
                for (t in turns) addJsonObject {
                    put("role", if (t.mine) "user" else "model")
                    putJsonArray("parts") {
                        t.picture?.let { p -> addJsonObject { putJsonObject("inline_data") { put("mime_type", "image/png"); put("data", Base64.encode(p.png)) } } }
                        addJsonObject { put("text", t.text) }
                    }
                }
            }
        }.toString())
        else -> Request(base(a) + "/chat/completions", headers(a, key), buildJsonObject {
            put("model", a.model); put("stream", true)
            putJsonArray("messages") {
                addJsonObject { put("role", "system"); put("content", system) }
                for (t in turns) addJsonObject {
                    put("role", if (t.mine) "user" else "assistant")
                    val p = t.picture
                    if (p == null) put("content", t.text) else putJsonArray("content") {
                        addJsonObject { put("type", "text"); put("text", t.text) }
                        addJsonObject { put("type", "image_url"); putJsonObject("image_url") { put("url", "data:image/png;base64," + Base64.encode(p.png)) } }
                    }
                }
            }
        }.toString())
    }

    /** One line of the stream; null when it says nothing. */
    fun read(service: AiService, line: String): Piece? {
        if (!line.startsWith("data:")) return null
        val data = line.drop(5).trim()
        if (data == "[DONE]") return Piece.End(AiEnd.Done)
        if (data.isEmpty()) return null
        val o = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull() ?: return null
        (o["error"] as? JsonObject)?.let { return Piece.Trouble(it.str("message") ?: "The service reported an error.") }
        return when (service) {
            AiService.Claude -> when (o.str("type")) {
                "content_block_delta" -> (o["delta"] as? JsonObject)?.takeIf { it.str("type") == "text_delta" }?.str("text")?.let(Piece::Words)
                "message_delta" -> when ((o["delta"] as? JsonObject)?.str("stop_reason")) { null -> null; "max_tokens", "model_context_window_exceeded" -> Piece.End(AiEnd.TooLong); "refusal" -> Piece.End(AiEnd.Declined); else -> Piece.End(AiEnd.Done) }
                else -> null
            }
            AiService.Gemini -> {
                if ((o["promptFeedback"] as? JsonObject)?.str("blockReason") != null) return Piece.End(AiEnd.Declined)
                val c = (o["candidates"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
                val words = ((c["content"] as? JsonObject)?.get("parts") as? JsonArray)?.mapNotNull { p -> (p as? JsonObject)?.takeIf { it["thought"]?.jsonPrimitive?.booleanOrNull != true }?.str("text") }?.joinToString("").orEmpty()
                if (words.isNotEmpty()) Piece.Words(words) else when (c.str("finishReason")) { null -> null; "MAX_TOKENS" -> Piece.End(AiEnd.TooLong); "STOP" -> Piece.End(AiEnd.Done); else -> Piece.End(AiEnd.Declined) }
            }
            else -> {
                val c = (o["choices"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
                val words = (c["delta"] as? JsonObject)?.str("content")
                if (!words.isNullOrEmpty()) Piece.Words(words) else when (c.str("finish_reason")) { null -> null; "length" -> Piece.End(AiEnd.TooLong); "content_filter" -> Piece.End(AiEnd.Declined); else -> Piece.End(AiEnd.Done) }
            }
        }
    }

    fun models(a: AiAccount, key: String) = Request(when (a.service) { AiService.Claude -> base(a) + "/v1/models?limit=100"; AiService.Gemini -> base(a) + "/models?pageSize=200"; else -> base(a) + "/models" }, headers(a, key), null)

    /** The models that can chat, as the service names them. */
    fun readModels(service: AiService, body: String): List<String> {
        val o = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return emptyList()
        if (service == AiService.Gemini) return (o["models"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.filter { m -> (m["supportedGenerationMethods"] as? JsonArray)?.any { it.jsonPrimitive.content == "generateContent" } != false }.mapNotNull { it.str("name")?.removePrefix("models/") }
        val all = (o["data"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.str("id") }
        return if (service != AiService.OpenAi) all else all.filter { id -> NOT_CHAT.none { it in id } }
    }
    private val NOT_CHAT = listOf("embedding", "whisper", "tts", "dall-e", "image", "audio", "realtime", "moderation", "transcribe", "babbage", "davinci", "sora", "instruct")

    /** What a failed request means for the user. The service's own words are shortened and never hold the key. */
    fun trouble(a: AiAccount, status: Int, body: String, key: String): String {
        val own = runCatching { val o = json.parseToJsonElement(body); val e = (if (o is JsonArray) o.firstOrNull() else o) as? JsonObject; (e?.get("error") as? JsonObject)?.str("message") ?: e?.str("error") ?: e?.str("message") }.getOrNull()
            ?.let { if (key.length > 6) it.replace(key, "…") else it }?.take(220)
        val s = a.service.label
        return when {
            status == 401 || status == 403 -> "$s did not accept the key. Check it in the AI settings."
            status == 402 || own != null && ("credit" in own.lowercase() || "quota" in own.lowercase() || "billing" in own.lowercase()) -> "$s says there is no credit left on this key. A chat subscription does not cover keys: see its billing page, or use its website in the web panel."
            status == 429 -> "$s is getting too many questions from this key. Wait a moment and try again."
            status == 404 -> "$s does not know the model \"${a.model}\". Choose another one in the AI settings."
            status == 413 -> "That is too much for one question. Choose fewer pages."
            status >= 500 -> "$s has a problem right now. Try again in a while."
            else -> own ?: "$s could not answer (error $status)."
        }
    }

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
}

/** Asks a service and hears the answer as it is written. */
class AiClient(private val net: LineHttp) {
    suspend fun ask(a: AiAccount, key: String, system: String, turns: List<AiTurn>, onWords: (String) -> Unit): AiEnd {
        val q = AiWire.ask(check(a, key), key, system, turns); var end: AiEnd? = null; var any = false; var bad: String? = null
        send(a, key, q) { line -> when (val p = AiWire.read(a.service, line)) { is AiWire.Piece.Words -> { any = true; onWords(p.text) }; is AiWire.Piece.End -> end = end ?: p.why; is AiWire.Piece.Trouble -> bad = p.text; null -> Unit } }
        bad?.let { throw AiTrouble(it.take(220)) }
        if (!any && end != AiEnd.Declined) throw AiTrouble("${a.service.label} sent no answer. Try again, or choose another model.")
        return end ?: AiEnd.TooLong
    }

    suspend fun models(a: AiAccount, key: String): List<String> { val out = StringBuilder(); send(a, key, AiWire.models(check(a, key, model = false), key)) { out.append(it).append('\n') }; return AiWire.readModels(a.service, out.toString()) }

    private fun check(a: AiAccount, key: String, model: Boolean = true): AiAccount {
        if (!a.safe()) throw AiTrouble("The address must start with https:// (http:// only for your own computer).")
        if (a.service.needsKey && key.isBlank()) throw AiTrouble("Enter your key for ${a.service.label} first.")
        if (model && a.model.isBlank()) throw AiTrouble("Choose a model in the AI settings first.")
        return a
    }

    private suspend fun send(a: AiAccount, key: String, q: AiWire.Request, onLine: (String) -> Unit) {
        try { net.lines(q.url, q.headers, q.body, onLine) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: LineHttp.Failed) { throw AiTrouble(AiWire.trouble(a, e.status, e.body, key)) }
        catch (e: AiTrouble) { throw e }
        catch (_: Exception) { throw AiTrouble(if (a.service == AiService.Ollama) "Ollama is not running on this computer. Start it and try again." else "${a.service.label} could not be reached. Check your internet connection.") }
    }
}
