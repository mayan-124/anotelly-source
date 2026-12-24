package app.anotelly.core.storage

import app.anotelly.core.model.format.StrokeCodec
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.UUID

/** Private development files. No dependency on the notebook database or backup. */
class LocalSamples(private val root: File, override val platform: String) : RecognitionSamples {
    private val pattern = Regex("[0-9a-f-]{36}\\.sample")

    @Synchronized
    override fun load(): Map<String, RecognitionSample> {
        if (!root.exists()) return emptyMap()
        return checkNotNull(root.listFiles()).filter { pattern.matches(it.name) }
            .sortedByDescending { it.lastModified() }.associate { file ->
                file.name to DataInputStream(file.inputStream().buffered()).use { input ->
                    require(input.readUTF() == "lab1-$platform")
                    val session = input.readUTF()
                    val held = input.readBoolean()
                    val language = input.readUTF()
                    val label = input.readUTF()
                    val negative = input.readBoolean()
                    val bytes = ByteArray(input.readInt().also { require(it in 1..MAX_BYTES) })
                    input.readFully(bytes)
                    val decoded = StrokeCodec.decode(bytes)
                    require(input.read() == -1 && !decoded.damaged && decoded.strokes.isNotEmpty())
                    RecognitionSample(session, held, language, label, negative, decoded.strokes)
                }
            }
    }

    @Synchronized
    override fun cohort(language: String): Pair<String, List<RecognitionSample>> {
        val records = load().toSortedMap().filterValues { it.language == language }
        val samples = records.values.toList()
        require(samples.any { it.heldOut && !it.negative } && samples.any { !it.heldOut && !it.negative })
        fun disjoint(key: (RecognitionSample) -> String) =
            samples.groupBy(key).values.all { group -> group.all { it.heldOut == group.first().heldOut } }
        require(disjoint { it.session } && disjoint { it.label.trim().lowercase().replace(Regex("\\s+"), " ") })
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        for ((id, sample) in records) {
            digest.update(id.toByteArray())
            val bytes = java.io.ByteArrayOutputStream()
            DataOutputStream(bytes).use {
                it.writeUTF(sample.session)
                it.writeBoolean(sample.heldOut)
                it.writeUTF(sample.language)
                it.writeUTF(sample.label)
                it.writeBoolean(sample.negative)
                it.write(StrokeCodec.encode(sample.strokes))
            }
            digest.update(java.security.MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()))
        }
        return digest.digest().joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') } to samples
    }

    @Synchronized
    override fun save(sample: RecognitionSample) {
        require(sample.label.isNotBlank() && sample.strokes.isNotEmpty())
        fun key(label: String) = label.trim().lowercase().replace(Regex("\\s+"), " ")
        require(load().values.none {
            it.heldOut != sample.heldOut && (it.session == sample.session || key(it.label) == key(sample.label))
        })
        val bytes = StrokeCodec.encode(sample.strokes)
        require(bytes.size in 1..MAX_BYTES)
        check(root.isDirectory || root.mkdirs())
        val temp = File.createTempFile("lab", ".tmp", root)
        try {
            DataOutputStream(temp.outputStream().buffered()).use { out ->
                out.writeUTF("lab1-$platform")
                out.writeUTF(sample.session)
                out.writeBoolean(sample.heldOut)
                out.writeUTF(sample.language)
                out.writeUTF(sample.label.trim())
                out.writeBoolean(sample.negative)
                out.writeInt(bytes.size)
                out.write(bytes)
            }
            check(temp.renameTo(File(root, "${UUID.randomUUID()}.sample")))
        } finally {
            temp.delete()
        }
    }

    @Synchronized
    override fun delete(id: String) {
        require(pattern.matches(id))
        check(File(root, id).delete())
    }

    private companion object { const val MAX_BYTES = 4 * 1024 * 1024 }
}
