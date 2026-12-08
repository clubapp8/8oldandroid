package app.vpn8

/** The server names of the MASQUE ClientHello (Aether --masque-sni / --masque-sni-list). */
object Sni {
    /** Splits the user's text into clean, valid, unique names (lower case, no scheme or path). */
    fun names(text: String): List<String> = text
        .split(',', '\n', ' ', ';', '\t', '\r')
        .map { it.trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore('/').trimEnd('.') }
        .filter { it.isNotEmpty() }
        .filter { valid(it) }
        .distinct()

    /** Entries of the text that are not usable names (an IP address, a typo, ...), for the warning under the box. */
    fun invalid(text: String): List<String> = text
        .split(',', '\n', ' ', ';', '\t', '\r')
        .map { it.trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore('/').trimEnd('.') }
        .filter { it.isNotEmpty() && !valid(it) }
        .distinct()

    /** A domain name: labels of a-z, 0-9 and '-', at least two of them, and a last label with a letter (so no IPv4). */
    fun valid(n: String): Boolean {
        if (n.length > 253 || '.' !in n) return false
        val labels = n.split('.')
        if (labels.any { l ->
                l.isEmpty() || l.length > 63 || l.startsWith('-') || l.endsWith('-') ||
                    !l.all { c -> c in 'a'..'z' || c in '0'..'9' || c == '-' }
            }
        ) return false
        return labels.last().any { it in 'a'..'z' }
    }
}
