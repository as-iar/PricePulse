package com.aswin.pricepulse

import java.net.HttpURLConnection
import java.net.URL

data class Snapshot(val title: String, val price: Double, val mrp: Double?, val image: String?)

object Scraper {
    private const val UA =
        "Mozilla/5.0 (Linux; Android 14; SM-S928B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/129.0.0.0 Mobile Safari/537.36"

    fun firstUrl(text: String): String? = Regex("""https?://\S+""").find(text)?.value

    fun storeOf(url: String): String? {
        val host = runCatching { URL(url).host.lowercase() }.getOrNull() ?: return null
        return when {
            "amazon." in host || "amzn." in host -> "AMAZON"
            "flipkart." in host || "fkrt." in host -> "FLIPKART"
            "myntra." in host || "myntr." in host -> "MYNTRA"
            else -> null
        }
    }

    /** Returns the final (post-redirect) URL and the page HTML. */
    fun fetch(url: String): Pair<String, String> {
        var current = url
        repeat(6) { // follow redirects manually so cross-host short links (amzn.in -> amazon.in) work
            val c = URL(current).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 20_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", UA)
            c.setRequestProperty("Accept", "text/html,application/xhtml+xml")
            c.setRequestProperty("Accept-Language", "en-IN,en;q=0.9")
            try {
                val code = c.responseCode
                if (code in 300..399) {
                    current = URL(URL(current), c.getHeaderField("Location")).toString()
                    return@repeat
                }
                if (code != 200) error("HTTP $code")
                return current to c.inputStream.bufferedReader().use { it.readText() }
            } finally {
                c.disconnect()
            }
        }
        error("Too many redirects")
    }

    /** Strips tracking junk so the same product added twice is recognised. */
    fun canonical(url: String): String {
        Regex("""/(?:dp|gp/product|gp/aw/d)/([A-Z0-9]{10})""").find(url)?.let {
            return "https://www.amazon.in/dp/${it.groupValues[1]}"
        }
        if ("flipkart.com" in url) {
            val pid = Regex("""[?&]pid=([A-Z0-9]+)""").find(url)?.groupValues?.get(1)
            val base = url.substringBefore('?')
            return if (pid != null) "$base?pid=$pid" else base
        }
        return url.substringBefore('?')
    }

    fun parse(store: String, html: String): Snapshot? = when (store) {
        "AMAZON" -> amazon(html)
        "FLIPKART" -> flipkart(html)
        "MYNTRA" -> myntra(html)
        else -> null
    }

    private fun Regex.g(s: String) = find(s)?.groupValues?.get(1)
    private fun num(s: String?) = s?.replace(",", "")?.trimEnd('.')?.toDoubleOrNull()
    private fun ogImage(h: String) = Regex("""property="og:image" content="([^"]+)""").g(h)
        ?: Regex("""og:image" content="([^"]+)""").g(h)

    private fun amazon(h: String): Snapshot? {
        val title = Regex("""id="productTitle"[^>]*>\s*([^<]+?)\s*<""").g(h)
            ?: Regex("""<title>(?:Buy )?([^<]+?)(?:(?: at|\s*[:\-|]) Amazon\.in[^<]*)?</title>""").g(h)
            ?: return null
        val core = h.indexOf("corePriceDisplay").let { if (it < 0) "" else h.substring(it, minOf(h.length, it + 20_000)) }
        val price = num(Regex("""priceToPay[\s\S]*?a-price-whole">([\d,]+)""").g(core))
            ?: num(Regex("""twister-plus-price-data-price" value="([\d.]+)""").g(h))
            ?: return null
        val mrp = num(Regex("""basisprice-offscreen-label">[^<]*?₹([\d,.]+)""").g(core))
            ?: num(Regex("""(?:M\.R\.P\.?|List Price):?\s*</span>[\s\S]{0,400}?a-offscreen">₹([\d,.]+)""").g(core))
        val img = Regex("""data-old-hires="(https[^"]+)""").g(h)
            ?: Regex(""""hiRes":"(https[^"]+)""").g(h)
            ?: Regex("""id="main-image"[^>]*data-a-hires="(https[^"]+)""").g(h) ?: ogImage(h)
        // whole rupees everywhere: only some page variants carry paise, and mixing them looks like a price change
        val rupees = kotlin.math.floor(price)
        return Snapshot(clean(title), rupees, mrp?.let { kotlin.math.floor(it) }?.takeIf { it > rupees }, img)
    }

    private fun flipkart(h: String): Snapshot? {
        val ld = Regex("""application/ld\+json[^>]*>([\s\S]*?)</script>""").findAll(h)
            .map { it.groupValues[1] }.firstOrNull { "\"offers\"" in it } ?: return null
        val title = Regex(""""name":"((?:[^"\\]|\\.)+)"""").g(ld) ?: return null
        val price = num(Regex(""""offers":\{[^}]*?"price":"?([\d.]+)""").g(ld)) ?: return null
        val mrp = num(Regex(""""mrp":(\d+)""").g(h))
        val img = ogImage(h) ?: Regex(""""image":\["([^"]+)""").g(ld)
        return Snapshot(clean(title), price, mrp?.takeIf { it > price }, img)
    }

    private fun myntra(h: String): Snapshot? {
        val title = Regex(""""productDisplayName":"((?:[^"\\]|\\.)+)"""").g(h) ?: return null
        val m = Regex(""""price":\{"mrp":(\d+),"discounted":(\d+)""").find(h)
        val price = m?.groupValues?.get(2)?.toDouble()
            ?: num(Regex(""""discountedPrice":(\d+)""").g(h)) ?: return null
        val mrp = m?.groupValues?.get(1)?.toDouble() ?: num(Regex(""""mrp":(\d+)""").g(h))
        return Snapshot(clean(title), price, mrp?.takeIf { it > price }, ogImage(h))
    }

    /** Fallback title/image for pages the store parser can't read. */
    fun basics(h: String): Pair<String, String?> {
        val t = Regex("""property="og:title" content="([^"]+)""").g(h) ?: Regex("""<title>([^<]+)</title>""").g(h) ?: "Product"
        return clean(t) to ogImage(h)
    }

    /** A ₹ amount shown on the page. [anchor] is the text before it with numbers masked, so it still matches after the price changes. */
    data class Candidate(val price: Double, val context: String, val anchor: String)

    // visible-text only, so prices that exist only in page JSON (client-rendered pages) won't be offered.
    // Anchors shared by different prices (e.g. a size list) are dropped: they can't be re-found reliably.
    private fun allCandidates(h: String): List<Candidate> {
        val text = h.replace(Regex("""<(script|style)\b[\s\S]*?</\1>""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""<[^>]+>"""), " ").replace("&nbsp;", " ").replace("&#8377;", "₹")
            .replace(Regex("""\s+"""), " ")
        return Regex("""₹\s*([\d,]+(?:\.\d{1,2})?)""").findAll(text).mapNotNull { m ->
            val p = num(m.groupValues[1])?.takeIf { it >= 1 } ?: return@mapNotNull null
            val before = text.substring(maxOf(0, m.range.first - 40), m.range.first)
            val after = text.substring(m.range.last + 1, minOf(text.length, m.range.last + 30))
            Candidate(p, clean("…$before ${m.value} $after…"), before.replace(Regex("""[\d,.₹]+"""), "#").takeLast(30))
        }.groupBy { it.anchor }.values.filter { g -> g.distinctBy { it.price }.size == 1 }.map { it.first() }
    }

    /** Distinct prices on the page, in page order, for the user to pick from. */
    fun candidates(h: String) = allCandidates(h).distinctBy { it.price }.take(40)

    /** Re-finds the price the user picked earlier; null if it is missing or ambiguous. */
    fun priceAt(h: String, anchor: String) = allCandidates(h).firstOrNull { it.anchor == anchor }?.price

    private fun clean(s: String) = s
        .replace(Regex("""\\u([0-9a-fA-F]{4})""")) { it.groupValues[1].toInt(16).toChar().toString() }
        .replace("\\\"", "\"").replace("\\/", "/")
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&#x27;", "'")
        .replace(Regex("""\s+"""), " ").trim()
}
