package org.jellyfin.androidtv.wake

private const val MAC_BYTES = 6
private const val MAC_REPEATS = 16
private const val HEX = 16
private const val NO_MAC = "00:00:00:00:00:00"

/** The address of a network card as "A4:BB:6D:01:02:03", however [text] separates it; null when it is none. */
fun macAddress(text: String): String? {
	val digits = text.filterNot { it.isWhitespace() || it in ":-." }.uppercase()
	if (digits.length != MAC_BYTES * 2 || digits.any { it !in '0'..'9' && it !in 'A'..'F' }) return null
	return digits.chunked(2).joinToString(":")
}

/** The signal that wakes the computer with the card [mac]: six times FF, then its address sixteen times. */
fun wakePacket(mac: String): ByteArray {
	val address = mac.split(":").map { it.toInt(HEX).toByte() }
	return (List(MAC_BYTES) { 0xFF.toByte() } + List(MAC_REPEATS) { address }.flatten()).toByteArray()
}

/** The address of the card at [ip] in the [table] of the system (/proc/net/arp), null when it is not in there. */
fun macFromArp(table: String, ip: String): String? = table.lineSequence()
	.map { it.trim().split(Regex("\\s+")) }
	.firstOrNull { it.size > ARP_MAC && it[0] == ip }
	?.let { macAddress(it[ARP_MAC]) }
	?.takeIf { it != NO_MAC }

private const val ARP_MAC = 3
