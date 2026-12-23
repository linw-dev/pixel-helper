package cn.lin.wificalling

import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** A portable, password-encrypted archive. Device rollback records and authorization never leave the phone. */
internal object PrivateArchive {
    const val LIMIT = 2 * 1024 * 1024
    private const val FORMAT = "pixel-helper-private/1"

    data class Contents(val drafts: List<PresetArchive.Draft>, val scenes: List<SceneRule>)

    private fun cipher(mode: Int, pass: CharArray, salt: ByteArray, iv: ByteArray): Cipher {
        val spec = PBEKeySpec(pass, salt, 600_000, 256)
        val encoded = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally { spec.clearPassword() }
        try {
            return Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(encoded, "AES"), GCMParameterSpec(128, iv))
                updateAAD(FORMAT.toByteArray())
            }
        } finally { encoded.fill(0) }
    }

    fun seal(presets: List<DraftPresets.Record>, scenes: List<SceneRule>, password: CharArray): String {
        try {
            require(presets.isNotEmpty() || scenes.isNotEmpty()) { "没有可备份的预设或场景。" }
            val random = SecureRandom()
            val salt = ByteArray(16).also(random::nextBytes)
            val iv = ByteArray(12).also(random::nextBytes)
            val payload = JSONObject().put("scenes", JSONArray(scenes.map { it.json() }))
            if (presets.isNotEmpty()) payload.put("presets", JSONObject(PresetArchive.encode(presets)))
            val plain = payload.toString().toByteArray()
            val bytes = try { cipher(Cipher.ENCRYPT_MODE, password, salt, iv).doFinal(plain) }
                finally { plain.fill(0) }
            val encoder = Base64.getEncoder()
            val text = JSONObject().put("format", FORMAT).put("salt", encoder.encodeToString(salt))
                .put("iv", encoder.encodeToString(iv)).put("data", encoder.encodeToString(bytes)).toString()
            require(text.toByteArray().size <= LIMIT) { "备份超过 2 MB，请减少备份内容。" }
            return text
        } finally { password.fill('\u0000') }
    }

    fun open(archive: String, password: CharArray): Contents {
        try {
            val source = JSONObject(archive)
            require(source.getString("format") == FORMAT)
            val decoder = Base64.getDecoder()
            val salt = decoder.decode(source.getString("salt"))
            val iv = decoder.decode(source.getString("iv"))
            require(salt.size == 16 && iv.size == 12)
            val packed = decoder.decode(source.getString("data"))
            val plain = cipher(Cipher.DECRYPT_MODE, password, salt, iv).doFinal(packed)
            val data = try { JSONObject(String(plain, Charsets.UTF_8)) } finally { plain.fill(0) }
            val drafts = data.optJSONObject("presets")?.let { PresetArchive.read(it.toString().byteInputStream()) }.orEmpty()
            val rules = data.getJSONArray("scenes").objects().map(SceneRule::parse)
            for (rule in rules) {
                require(rule.name.length in 1..40 && rule.name.isNotBlank() && rule.trigger in SceneRule.triggers)
                require(rule.start in 0..1439 && rule.end in 0..1439 && rule.targets.isNotEmpty())
                require(listOf(rule.name, rule.ssid, rule.mode, rule.group, rule.member)
                    .all { it.length <= 150 && it.none(Char::isISOControl) })
            }
            return Contents(drafts, rules.distinctBy { it.name })
        } catch (_: Exception) {
            error("口令不正确，或文件损坏、格式不受支持。没有导入任何项目。")
        } catch (_: StackOverflowError) {
            error("文件格式异常，未导入。")
        } finally { password.fill('\u0000') }
    }
}
