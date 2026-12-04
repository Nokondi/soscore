package org.soscore.playback

/** How a Standard MIDI File writes its numbers and meta events, for [MidiFiles]. */
internal object MidiBytes {
    /** A meta event of [type] holding [data]: a name, tempo, time signature or the end of a track. */
    fun meta(type: Int, data: ByteArray): ByteArray =
        byteArrayOf(META.toByte(), type.toByte()) + variable(data.size) + data

    /** [value] in [bytes] bytes, most significant first. */
    fun fixed(value: Int, bytes: Int) = ByteArray(bytes) { i -> (value shr (BITS * (bytes - 1 - i))).toByte() }

    /** A MIDI variable-length quantity: seven bits a byte, the high bit set on all but the last. */
    fun variable(value: Int): ByteArray {
        var v = value
        val groups = mutableListOf(v and SEVEN_BITS)
        v = v ushr SEVEN
        while (v > 0) {
            groups.add(0, (v and SEVEN_BITS) or HIGH_BIT)
            v = v ushr SEVEN
        }
        return ByteArray(groups.size) { groups[it].toByte() }
    }

    private const val META = 0xFF
    private const val BITS = 8
    private const val SEVEN = 7
    private const val SEVEN_BITS = 0x7F
    private const val HIGH_BIT = 0x80
}
