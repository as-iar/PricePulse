package com.aswin.pricepulse

import org.junit.Assert.assertEquals
import org.junit.Test

// Snippets copied from real product pages (Oct 2026). If a store changes its markup, update these.
class ScraperTest {
    @Test fun amazon() {
        val h = """<span id="productTitle" class="a-size-large">   Nike Mens Revolution 8   </span>
            <div id="corePriceDisplay_mobile_feature_div"><span class="a-price priceToPay apex-pricetopay-value"><span class="a-offscreen"> </span><span class="a-price-whole">3,436</span></span>
            <span class="basisPrice"><span class="apex-basisprice-label">M.R.P.:</span> <span class="a-price a-text-price"><span class="a-offscreen">₹4,295</span></span></span></div>
            <img data-old-hires="https://m.media-amazon.com/images/I/x.jpg">"""
        assertEquals(Snapshot("Nike Mens Revolution 8", 3436.0, 4295.0, "https://m.media-amazon.com/images/I/x.jpg"), Scraper.parse("AMAZON", h))
    }

    @Test fun amazonMobileTitle() { // some mobile page variants have no #productTitle
        val h = """<title>Buy Nike Men Revolution 8 Running Shoes 8 UK at Amazon.in</title>
            <input type="hidden" id="twister-plus-price-data-price" value="3436" />"""
        assertEquals("Nike Men Revolution 8 Running Shoes 8 UK", Scraper.parse("AMAZON", h)?.title)
    }

    @Test fun amazonMrpLabel() { // per-unit price (₹359.95/100 g) sits before the MRP and must not be mistaken for it
        val h = """<span id="productTitle">Biozyme</span><div id="corePriceDisplay_desktop_feature_div">
            <span class="priceToPay"><span class="a-price-whole">7,199</span></span>
            <span class="basisPrice"></span><span class="a-price apex-priceperunit-value"><span class="a-offscreen">₹359.95</span></span>
            <span class="a-size-small aok-offscreen apex-basisprice-offscreen-label">M.R.P.: ₹9,699.00</span></div>"""
        assertEquals(9699.0, Scraper.parse("AMAZON", h)?.mrp)
    }

    @Test fun flipkart() {
        val h = """<meta property="og:image" content="https://rukminim3.flixcart.com/a.png">
            <script type="application/ld+json">[{"name":"MUSCLEBLAZE Biozyme \u0026 Whey","offers":{"price":3779,"priceCurrency":"INR"}}]</script>
            "mrp":4999"""
        assertEquals(Snapshot("MUSCLEBLAZE Biozyme & Whey", 3779.0, 4999.0, "https://rukminim3.flixcart.com/a.png"), Scraper.parse("FLIPKART", h))
    }

    @Test fun myntra() {
        val h = """<meta property="og:image" content="https://assets.myntassets.com/b.jpg">
            "productDisplayName":"Nike Precision 7 Men's Basketball Shoes","price":{"mrp":5695,"discounted":2848"""
        assertEquals(Snapshot("Nike Precision 7 Men's Basketball Shoes", 2848.0, 5695.0, "https://assets.myntassets.com/b.jpg"), Scraper.parse("MYNTRA", h))
    }

    @Test fun canonical() {
        assertEquals("https://www.amazon.in/dp/B0DPHVGFP1", Scraper.canonical("https://www.amazon.in/Nike-Revolution/dp/B0DPHVGFP1/ref=sr_1?tag=x"))
        assertEquals("https://www.flipkart.com/x/p/itm1?pid=PSL1", Scraper.canonical("https://www.flipkart.com/x/p/itm1?lid=L&pid=PSL1&q=a"))
        assertEquals("AMAZON", Scraper.storeOf("https://amzn.in/d/abc"))
    }

    @Test fun amazonBareTitle() { // Oct 2026: some pages have no #productTitle and a <title> without the Amazon.in suffix
        val h = """<title>Oral-B Pro 3 Toothbrush</title><div id="corePriceDisplay_mobile_feature_div"><span class="priceToPay"><span class="a-price-whole">3,359</span></span></div>"""
        assertEquals(Snapshot("Oral-B Pro 3 Toothbrush", 3359.0, null, null), Scraper.parse("AMAZON", h))
    }

    @Test fun pickedPriceFollowsChanges() {
        val page = { p: String -> """<style>x{}</style><div>Sponsored ₹299</div><div>Deal price: <b>₹$p</b> Inclusive of all taxes</div>""" }
        val c = Scraper.candidates(page("1,499")).single { it.price == 1499.0 }
        assertEquals(1299.0, Scraper.priceAt(page("1,299"), c.anchor))
    }

    @Test fun amazonPaiseIgnoredInBothVariants() {
        val whole = """<title>Whey</title><div id="corePriceDisplay_x"><span class="priceToPay"><span class="a-price-whole">359</span></span></div>"""
        val data = """<title>Whey</title><input id="twister-plus-price-data-price" value="359.95" />"""
        assertEquals(359.0, Scraper.parse("AMAZON", whole)?.price)
        assertEquals(359.0, Scraper.parse("AMAZON", data)?.price)
    }

    @Test fun ambiguousPickedPriceIsNotGuessed() {
        val label = "Nike Revolution Running Shoes for Men, Size: UK "
        val one = "<div>$label 8 ₹4,295</div>"
        val anchor = Scraper.candidates(one).single().anchor
        assertEquals(4295.0, Scraper.priceAt(one, anchor))
        assertEquals(null, Scraper.priceAt("$one<div>$label 9 ₹4,895</div>", anchor)) // two sizes, same label
        assertEquals(null, Scraper.priceAt("<div>Sold out</div>", anchor))
    }
}
