// What the QR code on the Mac says: where it is, the fingerprint of its certificate and a one-time key. Read by
// PairActivity and used by Client.pair. The Mac writes it in PairLink (NotchLinkMessages.swift).
package ar.talarico.notchlink

data class PairLink(val addresses: List<String>, val fingerprint: String, val key: String) {
    companion object {
        private const val PREFIX = "notchlink:pair?"
        private val address = Regex("""\d{1,3}(\.\d{1,3}){3}""")
        private val hash = Regex("[0-9A-F]{64}")
        private val secret = Regex("[0-9A-F]{32}")

        /** The link in a scanned text, or null if it isn't a NotchLink code. */
        fun parse(text: String): PairLink? {
            if (!text.startsWith(PREFIX)) return null
            val fields = text.removePrefix(PREFIX).split('&').map { it.substringBefore('=') to it.substringAfter('=', "") }
            fun all(name: String) = fields.filter { it.first == name }.map { it.second }
            val addresses = all("ip").filter { address.matches(it) }
            val fingerprint = all("fp").singleOrNull()?.takeIf { hash.matches(it) } ?: return null
            val key = all("key").singleOrNull()?.takeIf { secret.matches(it) } ?: return null
            return if (addresses.isEmpty()) null else PairLink(addresses, fingerprint, key)
        }
    }
}
