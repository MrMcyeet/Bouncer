package io.github.mrmcyeet.bouncer.core

import java.security.SecureRandom

object Codes {
    // No 0/O/1/I/L so codes are easy to read out loud.
    private const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
    private val random = SecureRandom()

    fun newCode(length: Int = 10): String = buildString { repeat(length) { append(ALPHABET[random.nextInt(ALPHABET.length)]) } }

    fun normalize(input: String): String = input.uppercase().filter { it in ALPHABET }

    fun pretty(code: String): String = code.chunked(5).joinToString("-")
}
