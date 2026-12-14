package app.relay.data

const val AUTHOR_OVERRIDE_MAX_LENGTH = 64

/**
 * A local display label only. Collapse whitespace, discard controls and bidi formatting,
 * and retain intentional spelling and emoji (including script/emoji joiners).
 * A blank label clears the override.
 */
fun normalizeAuthorOverride(value: String?): String? {
    if (value == null) return null
    val out = StringBuilder()
    var pendingSpace = false
    var count = 0
    val iterator = value.codePoints().iterator()
    while (iterator.hasNext()) {
        val codePoint = iterator.nextInt()
        val type = Character.getType(codePoint)
        if (Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)) {
            pendingSpace = out.isNotEmpty()
            continue
        }
        if (Character.isISOControl(codePoint) || type == Character.SURROGATE.toInt() ||
            (type == Character.FORMAT.toInt() && codePoint != 0x200C && codePoint != 0x200D)) continue
        if (pendingSpace) {
            out.append(' ')
            count++
            pendingSpace = false
        }
        if (++count > AUTHOR_OVERRIDE_MAX_LENGTH) {
            throw IllegalArgumentException("Ім’я автора має містити не більше $AUTHOR_OVERRIDE_MAX_LENGTH символів.")
        }
        out.appendCodePoint(codePoint)
    }
    return out.toString().takeIf(String::isNotBlank)
}
