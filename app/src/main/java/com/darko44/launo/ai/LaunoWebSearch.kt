package com.darko44.launo.ai

import org.jsoup.Jsoup
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Recherche Web isolée de l'Activity.
 * Limite les réponses téléchargées et le texte retourné afin de préserver
 * la mémoire du téléphone et de ne pas bloquer le fil d'interface.
 */
object LaunoWebSearch {
    private const val USER_AGENT = "Mozilla/5.0 (Android 13; LAUNO)"
    private const val MAX_RESULTS = 5
    private const val MAX_PAGE_CHARS = 2400

    fun search(query: String): String {
        val cleanQuery = query.trim().take(300)
        require(cleanQuery.isNotBlank()) { "La recherche est vide." }

        val encoded = URLEncoder.encode(cleanQuery, StandardCharsets.UTF_8.name())
        val searchUrl = "https://html.duckduckgo.com/html/?q=$encoded"
        val document = Jsoup.connect(searchUrl)
            .userAgent(USER_AGENT)
            .timeout(12_000)
            .maxBodySize(1_500_000)
            .followRedirects(true)
            .get()

        val results = document.select("a.result__a")
            .mapNotNull { link ->
                val url = link.absUrl("href").trim()
                val title = link.text().trim()
                if ((url.startsWith("https://") || url.startsWith("http://")) && title.isNotBlank()) {
                    SearchResult(title, url)
                } else null
            }
            .distinctBy { it.url }
            .take(MAX_RESULTS)

        if (results.isEmpty()) {
            return "Aucun résultat exploitable n'a été retourné. Vérifie la connexion ou réessaie avec d'autres mots-clés."
        }

        return buildString {
            append("Résultats Web pour : ").append(cleanQuery).append("\n\n")
            results.forEachIndexed { index, result ->
                append(index + 1).append(". ").append(result.title).append('\n')
                append(result.url).append("\n\n")
            }
            val first = results.first()
            try {
                val page = Jsoup.connect(first.url)
                    .userAgent(USER_AGENT)
                    .timeout(8_000)
                    .maxBodySize(1_500_000)
                    .followRedirects(true)
                    .get()
                page.select("script,style,nav,footer,header,noscript,svg,form").remove()
                val excerpt = page.body()?.text().orEmpty().trim().take(MAX_PAGE_CHARS)
                if (excerpt.isNotBlank()) {
                    append("Extrait de la première page :\n").append(excerpt)
                } else {
                    append("La première page ne contient pas de texte exploitable.")
                }
            } catch (_: Exception) {
                append("La page principale n'a pas pu être extraite ; les liens ci-dessus restent disponibles.")
            }
        }
    }

    private data class SearchResult(val title: String, val url: String)
}
