package app.kiln.core

import app.kiln.core.web.JsonRepair
import app.kiln.core.web.LenientJson
import app.kiln.core.web.SiteBuilder
import app.kiln.core.web.SiteIntent
import app.kiln.core.web.SiteSpec
import app.kiln.core.web.Subject
import org.json.JSONObject
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SiteBuilderTest {
    private val bakery = """
        Here is your site:
        ```json
        {"title":"Golden Crumb","tagline":"Fresh bread, baked every morning","theme":"gold","emoji":"🥐",
         "sections":[
          {"type":"hero","title":"Golden Crumb Bakery","text":"Warm bread, flaky pastries and good coffee.","button":"Order now"},
          {"type":"features","title":"Why you'll love us","items":[{"icon":"🌾","title":"Local flour","text":"Milled nearby."},{"icon":"🔥","title":"Stone oven","text":"Baked at dawn."},{"icon":"💛","title":"Made with love","text":"Every loaf."}]},
          {"type":"menu","title":"Our menu","items":[{"icon":"🥖","title":"Baguette","text":"Crisp crust","price":"$3.50","tag":"Popular"},{"icon":"🥐","title":"Croissant","text":"Buttery","price":"$2.80"}]},
          {"type":"testimonials","title":"Kind words","items":[{"title":"Maya","text":"Best bread in town.","tag":"Regular"}]},
          {"type":"faq","title":"Questions","items":[{"title":"Do you deliver?","text":"Yes, within 5 km."}]},
          {"type":"contact","title":"Visit us","text":"Open daily 7-5","email":"hello@goldencrumb.example","phone":"+1 555 0100","address":"12 Baker Street"}
         ]}
        ```
    """.trimIndent()

    @Test fun readsWhatAModelWrote() {
        val s = SiteSpec.parse(bakery, "make me a website for my bakery")
        assertEquals("Golden Crumb", s.title); assertEquals("gold", s.theme); assertEquals(6, s.sections.size)
        assertEquals("$3.50", s.sections[2].items[0].price)
        assertEquals("hello@goldencrumb.example", s.sections.last().email)
    }

    @Test fun survivesBrokenTruncatedAndMissingJson() {
        // Cut off in the middle of a value, as when the model hits its length limit.
        val cut = bakery.substring(0, bakery.indexOf("\"Croissant\"") + 8)
        val s = SiteSpec.parse(cut, "bakery")
        assertEquals("Golden Crumb", s.title)
        assertTrue(s.sections.any { it.type == "menu" } && s.sections.any { it.type == "contact" })   // contact is always added
        // No JSON at all: a complete page is built from the request.
        val none = SiteSpec.parse("Sorry, I can't do that.", "build me a website for my dog walking business")
        assertEquals("My dog walking business", none.title)
        assertTrue(none.sections.size >= 3 && none.sections.first().type == "hero")
        assertTrue(none.theme in SiteSpec.themes)
        // Garbage values never crash it.
        SiteSpec.parse("""{"title":123,"sections":[1,null,{"type":"nonsense","items":["a",{"x":1}]}]}""", "x")
    }

    @Test fun readsTheJsonSmallModelsReallyWrite() {
        // Taken from a real run of Qwen2.5-0.5B: a comma is missing between two properties, the list of themes was copied, "emoji" copied as the icon.
        val real = """
            {
              "title": "Bakery Design",
              "theme": "Aurora, Sunset, Forest, Ocean, Midnight, Rose, Mono, Gold",
              "emoji": "☀️",
              "sections": [
                { "type": "hero", "title": "Welcome", "text": "Perfect blend.", "button": "Shop Now" },
                { "type": "features", "title": "Products", "items": [ { "icon": "emoji", "title": "Fresh Fruits", "text": "Seasonal." }, { "icon": "🥐", "title": "Pastry", "text": "Daily." }, ] },
                { "type": "cta", "title": "Contact Us", "text": "Get in touch"
                  "button": "Contact Us" },
                // a comment the model left behind
                { 'type': 'contact', 'title': 'Hello', email: "a@b.example" }
              ]
            }
        """.trimIndent()
        val s = SiteSpec.parse(real, "bakery")
        assertEquals("Bakery Design", s.title)
        assertTrue(s.theme in SiteSpec.themes)                       // the copied list is not a theme
        assertTrue(s.sections[1].items[0].icon.isNotBlank() && s.sections[1].items[0].icon != "emoji")   // the word "emoji" becomes a real icon
        assertEquals("🥐", s.sections[1].items[1].icon)
        assertEquals("Contact Us", s.sections[2].button)             // read despite the missing comma
        assertEquals("a@b.example", s.sections[3].email)             // single quotes and a bare key
        assertEquals(4, s.sections.size)
    }

    @Test fun fillsInWhatSmallModelsLeaveAsPlaceholders() {
        // Taken from a real run of Qwen2.5-Coder-1.5B on "make me a beautiful website for my bakery".
        val real = """{"title":"Bakery","tagline":"Where every bite is a story","theme":"forest|ocean|midnight|rose|mono|gold","emoji":"cake",
         "sections":[{"type":"hero","title":"Welcome to our bakery!","text":"Homemade bread.","button":"Order Now"},
          {"type":"features","title":"...","items":[{"icon":"cake","title":"Bread","text":"Fresh loaves."},{"icon":"star","title":"Quality","text":"Always."}]},
          {"type":"menu","title":"...","items":[{"icon":"cake","title":"Bread","text":"Fresh, whole wheat loaves with a crispy crust. ${'$'}3","tag":"Regular"}]},
          {"type":"contact","title":"..."}]}"""
        val s = SiteSpec.parse(real, "make me a beautiful website for my bakery")
        assertEquals("🎂", s.emoji)                                  // "cake" -> 🎂
        assertEquals("gold", s.theme)                                // the copied theme list is replaced by one that suits a bakery
        assertEquals("Why choose us", s.sections[1].title)           // "..." -> a real heading
        assertEquals("🍞", s.sections[2].items[0].icon)              // from the item's title "Bread"
        assertEquals("⭐", s.sections[1].items[1].icon)
        assertEquals("${'$'}3", s.sections[2].items[0].price)          // the price moved out of the text
        assertEquals("Fresh, whole wheat loaves with a crispy crust", s.sections[2].items[0].text)
        assertEquals("Get in touch", s.sections.last().title)
    }

    @Test fun menuLabelsStayShort() {
        val long = app.kiln.core.web.SiteSection("about", "Our bakery has been serving delicious bread since 2015.")
        assertEquals("About us", SiteBuilder.navLabel(long))
        assertEquals("Our menu", SiteBuilder.navLabel(app.kiln.core.web.SiteSection("menu", "Our menu")))
    }

    @Test fun repairsCutJson() {
        for (cut in listOf("""{"a":"hel""", """{"a":[1,2,""", """{"a":{"b":"c","d""", """{"a":[{"x":1},{"y":""")) {
            val fixed = JsonRepair.complete(cut)
            JSONObject(fixed)   // must parse
            assertTrue(LenientJson.parseObject(cut) != null)
        }
        assertEquals("""{"a":1}""", JsonRepair.complete("""{"a":1}"""))
    }

    @Test fun buildsThreeSelfContainedFiles() {
        val files = SiteBuilder.build(SiteSpec.parse(bakery, "bakery"), 2026)
        assertEquals(listOf("index.html", "style.css", "script.js"), files.map { it.path })
        val html = files[0].content
        assertTrue("<title>Golden Crumb</title>" in html && "Baguette" in html && "\$3.50" in html && "mailto:hello@goldencrumb.example" in html)
        assertTrue("href=\"style.css\"" in html && "src=\"script.js\"" in html)
        assertTrue(html.contains("id=\"burger\"") && html.contains("class=\"hero\""))
        // Works offline: no external files, fonts or scripts.
        assertFalse(Regex("(src|href)=\"https?:").containsMatchIn(html))
        assertFalse("@import" in files[1].content || "http" in files[1].content.replace("http://www.w3.org", ""))
        // Dark mode and mobile layout are part of the stylesheet.
        assertTrue("prefers-color-scheme:dark" in files[1].content && "max-width:760px" in files[1].content)
        File("build/site-demo").apply { mkdirs() }.let { d -> files.forEach { File(d, it.path).writeText(it.content) } }
    }

    @Test fun textFromTheModelCanNotInjectMarkup() {
        val evil = """{"title":"<script>alert(1)</script>","tagline":"\" onload=\"x","sections":[{"type":"features","title":"<img src=x onerror=alert(1)>","items":[{"title":"</h3><script>bad()</script>","text":"a&b"}]}]}"""
        val html = SiteBuilder.build(SiteSpec.parse(evil, "x"), 2026)[0].content
        assertFalse("<script>alert" in html || "<img src=x" in html || "<script>bad" in html)
        assertTrue("&lt;script&gt;alert(1)&lt;/script&gt;" in html && "a&amp;b" in html)
    }

    @Test fun editsAndNewSitesAreTelledApart() {
        assertTrue(SiteIntent.wantsNewSite("make me a beautiful website for my bakery"))
        assertTrue(SiteIntent.wantsNewSite("Can you build a landing page for my app"))
        assertFalse(SiteIntent.wantsNewSite("write python code for a website scraper"))
        assertFalse(SiteIntent.wantsNewSite("tell me a story"))
        assertTrue(SiteIntent.wantsSiteEdit("change the colors to blue", hasSite = true))
        assertTrue(SiteIntent.wantsSiteEdit("add a pricing section", hasSite = true))
        assertFalse(SiteIntent.wantsSiteEdit("add a pricing section", hasSite = false))
        assertFalse(SiteIntent.wantsSiteEdit("what is the capital of France", hasSite = true))
        assertEquals("my bakery", Subject.of("make me a beautiful website for my bakery"))
    }
}
