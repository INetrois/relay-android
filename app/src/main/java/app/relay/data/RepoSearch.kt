package app.relay.data

import java.util.Locale

private val githubShorthand = Regex("[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}")

/** Exact user input should not depend on GitHub's search index or relevance ranking. */
internal fun ReleaseClient.exactSearchRef(input: String): RepoRef? {
    val query = input.trim()
    parseRepoUrl(query)?.let { return it }
    if (githubShorthand.matches(query)) return parseRepoUrl("https://github.com/$query")
    val alias = query.lowercase(Locale.ROOT).replace(Regex("[ _-]+"), " ")
    return if (alias == "relay" || alias == "relay android")
        RepoRef(Source.GITHUB, "INetrois/relay-android") else null
}
