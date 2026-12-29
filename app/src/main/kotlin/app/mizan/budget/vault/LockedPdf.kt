package app.mizan.budget.vault

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * A PDF of pictures that only opens with its password. Android can write PDFs but not lock them, so the few objects are written
 * here: AES-256 as in PDF 2.0 (security handler revision 6), which every current reader opens.
 */
object LockedPdf {
    /** One page: a JPEG and its size in pixels. */
    class Page(val jpeg: ByteArray, val width: Int, val height: Int)

    private val random = SecureRandom()
    private fun bytes(n: Int) = ByteArray(n).also(random::nextBytes)

    fun write(pages: List<Page>, password: String): ByteArray {
        require(pages.isNotEmpty() && password.isNotEmpty())
        val key = bytes(32)
        val word = password.toByteArray().let { it.copyOf(minOf(it.size, 127)) }
        val owner = java.util.UUID.randomUUID().toString().toByteArray()
        val (u, ue) = lock(word, key, ByteArray(0))
        // Nobody knows the owner's password, so nobody can lift the restriction with it.
        val (o, oe) = lock(owner, key, u)
        val rights = -4
        val perms = ByteArray(16).also { p -> for (i in 0..3) p[i] = (rights shr (8 * i)).toByte(); for (i in 4..7) p[i] = -1; p[8] = 'T'.code.toByte(); "adb".toByteArray().copyInto(p, 9); bytes(4).copyInto(p, 12) }
        val sealedPerms = Cipher.getInstance("AES/ECB/NoPadding").run { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES")); doFinal(perms) }

        val out = ByteArrayOutputStream(); val at = ArrayList<Int>()
        fun text(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))
        fun begin() { at += out.size(); text("${at.size} 0 obj\n") }
        fun plain(s: String) { begin(); text("$s\nendobj\n") }
        fun stream(dict: String, body: ByteArray) { val x = encrypt(key, body); begin(); text("<<$dict /Length ${x.size}>>\nstream\n"); out.write(x); text("\nendstream\nendobj\n") }

        text("%PDF-2.0\n"); out.write(byteArrayOf(37, -30, -29, -49, -45, 10))
        val first = 3
        plain("<</Type /Catalog /Pages 2 0 R>>")
        plain("<</Type /Pages /Count ${pages.size} /Kids [${pages.indices.joinToString(" ") { "${first + it * 3} 0 R" }}]>>")
        pages.forEachIndexed { i, p ->
            val n = first + i * 3
            // A4, upright or lying, with the picture as large as it fits.
            val (w, h) = if (p.width > p.height) 842 to 595 else 595 to 842
            val scale = minOf((w - 40) / p.width.toDouble(), (h - 40) / p.height.toDouble())
            val pw = p.width * scale; val ph = p.height * scale
            fun d(x: Double) = String.format(java.util.Locale.ROOT, "%.2f", x)
            plain("<</Type /Page /Parent 2 0 R /MediaBox [0 0 $w $h] /Resources <</XObject <</P ${n + 2} 0 R>>>> /Contents ${n + 1} 0 R>>")
            stream("", "q ${d(pw)} 0 0 ${d(ph)} ${d((w - pw) / 2)} ${d((h - ph) / 2)} cm /P Do Q".toByteArray())
            stream(" /Type /XObject /Subtype /Image /Width ${p.width} /Height ${p.height} /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode", p.jpeg)
        }
        plain("<</Filter /Standard /V 5 /R 6 /Length 256 /P $rights /U ${hex(u)} /UE ${hex(ue)} /O ${hex(o)} /OE ${hex(oe)} /Perms ${hex(sealedPerms)} /EncryptMetadata true /CF <</StdCF <</AuthEvent /DocOpen /CFM /AESV3 /Length 32>>>> /StmF /StdCF /StrF /StdCF>>")
        val table = out.size()
        text("xref\n0 ${at.size + 1}\n0000000000 65535 f \n"); at.forEach { text(it.toString().padStart(10, '0') + " 00000 n \n") }
        val id = hex(bytes(16))
        text("trailer\n<</Size ${at.size + 1} /Root 1 0 R /Encrypt ${at.size} 0 R /ID [$id $id]>>\nstartxref\n$table\n%%EOF\n")
        return out.toByteArray()
    }

    private fun hex(b: ByteArray) = b.joinToString("", "<", ">") { "%02X".format(it) }
    private fun cbc(key: ByteArray, iv: ByteArray, padding: String) = Cipher.getInstance("AES/CBC/$padding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv)) }
    private fun encrypt(key: ByteArray, body: ByteArray): ByteArray { val iv = bytes(16); return iv + cbc(key, iv, "PKCS5Padding").doFinal(body) }

    /** The check value of a password, and the key of the file locked with it. */
    private fun lock(word: ByteArray, key: ByteArray, u: ByteArray): Pair<ByteArray, ByteArray> {
        val check = bytes(8); val salt = bytes(8)
        return hash(word, check, u) + check + salt to cbc(hash(word, salt, u), ByteArray(16), "NoPadding").doFinal(key)
    }

    /** Algorithm 2.B of ISO 32000-2: slow on purpose, and different in every round. */
    private fun hash(word: ByteArray, salt: ByteArray, u: ByteArray): ByteArray {
        var k = MessageDigest.getInstance("SHA-256").digest(word + salt + u)
        var round = 0
        while (true) {
            val one = word + k + u
            val many = ByteArray(one.size * 64); for (i in 0 until 64) one.copyInto(many, i * one.size)
            val e = cbc(k.copyOf(16), k.copyOfRange(16, 32), "NoPadding").doFinal(many)
            val turn = (0 until 16).sumOf { e[it].toInt() and 255 } % 3
            k = MessageDigest.getInstance(listOf("SHA-256", "SHA-384", "SHA-512")[turn]).digest(e)
            round++
            if (round >= 64 && (e.last().toInt() and 255) <= round - 32) return k.copyOf(32)
        }
    }
}
