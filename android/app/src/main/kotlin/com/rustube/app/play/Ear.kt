package com.rustube.app.play

import java.nio.ByteBuffer

/** Le moteur d'écoute, le même que sur le PC (dossier `moteur`, en Rust) : l'onde d'un morceau et ses parties. */
class Ear(channels: Int, rate: Int) : AutoCloseable {
    private var address = open(channels, rate)

    /** `bytes` octets de son en 16 bits, dans un tampon direct. */
    fun hear(pcm: ByteBuffer, at: Int, bytes: Int) = hear(address, pcm, at, bytes / 2)

    /** L'onde de ce qui est déjà entendu, à sa place dans un morceau de `secs` secondes. */
    fun soFar(secs: Float): String = sofar(address, secs)

    /** À la fin : l'onde, puis les parties. */
    fun done(): Pair<String, String> = done(address).split('\t').let { it[0] to it.getOrElse(1) { "" } }

    override fun close() {
        close(address)
        address = 0
    }

    private companion object {
        init { System.loadLibrary("rustube_moteur") }

        @JvmStatic external fun open(channels: Int, rate: Int): Long
        @JvmStatic external fun hear(ear: Long, pcm: ByteBuffer, at: Int, n: Int)
        @JvmStatic external fun sofar(ear: Long, secs: Float): String
        @JvmStatic external fun done(ear: Long): String
        @JvmStatic external fun close(ear: Long)
    }
}
