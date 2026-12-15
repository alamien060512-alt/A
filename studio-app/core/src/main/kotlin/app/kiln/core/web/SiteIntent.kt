package app.kiln.core.web

/** Recognises "build me a website" and, once a site exists in the chat, "change the colours". */
object SiteIntent {
    private val build = Regex("""\b(make|build|create|design|generate|write|need|want|give)\b[^.?!]{0,50}\b(website|web ?site|web ?page|landing page|portfolio( site| page)?|homepage|home page)\b""", RegexOption.IGNORE_CASE)
    private val edit = Regex("""\b(change|add|remove|delete|make|update|edit|replace|rename|use|switch|turn|swap|set|put|insert|include|fix|improve)\b""", RegexOption.IGNORE_CASE)
    private val siteWords = Regex("""\b(site|website|page|section|colou?rs?|theme|title|heading|headline|tagline|button|menu|price|prices|footer|header|hero|dark|light|font|contact|faq|gallery|testimonials?|pricing|about|services?|navbar|logo|text|wording|emoji|layout)\b""", RegexOption.IGNORE_CASE)
    private val code = Regex("""\b(python|java|kotlin|javascript|react|django|flask|node|php|sql|api|scraper|bot|script|function|class|code)\b""", RegexOption.IGNORE_CASE)

    fun wantsNewSite(text: String) = build.containsMatchIn(text) && !code.containsMatchIn(text)

    /** [hasSite]: an earlier reply in this chat built one. */
    fun wantsSiteEdit(text: String, hasSite: Boolean) = hasSite && !wantsNewSite(text) && edit.containsMatchIn(text) && siteWords.containsMatchIn(text) && text.length < 400
}

/** What a model is asked to write: only the content of the site, as one JSON object. Kiln does the design. */
object SiteInstruction {
    private const val Shape = """{"title":"Business name","tagline":"one short line","theme":"aurora|sunset|forest|ocean|midnight|rose|mono|gold","emoji":"one emoji",
 "sections":[
  {"type":"hero","title":"big headline","text":"one sentence","button":"button words"},
  {"type":"features","title":"...","items":[{"icon":"emoji","title":"...","text":"..."}]},
  {"type":"about","title":"...","text":"two or three sentences","items":[{"title":"10+","text":"years"}]},
  {"type":"menu","title":"...","items":[{"icon":"emoji","title":"item","text":"short","price":"$5","tag":"Popular"}]},
  {"type":"gallery","title":"...","items":[{"icon":"emoji","title":"caption"}]},
  {"type":"testimonials","title":"...","items":[{"title":"Name","text":"what they said","tag":"role"}]},
  {"type":"faq","title":"...","items":[{"title":"question","text":"answer"}]},
  {"type":"cta","title":"...","text":"...","button":"..."},
  {"type":"contact","title":"...","text":"...","email":"","phone":"","address":""}
 ]}"""

    fun create(request: String) = """You are a web designer. Write the content for a website. Reply with ONE JSON object and nothing else: no explanation, no code fences.
Shape (section types: hero, features, about, menu or pricing or products, gallery, testimonials, faq, cta, contact):
$Shape
Rules: 5 to 7 sections, starting with hero and ending with contact. Choose a theme and emoji that fit. Write real, specific, friendly text about the subject (no placeholders, no lorem ipsum). Keep every text under 25 words and use 3 to 6 items per list. Write in the language of the request.
Request: $request"""

    fun edit(request: String, currentJson: String) = """You are a web designer. Here is the current website as JSON:
${currentJson.take(7000)}
The user wants this change: $request
Reply with ONE JSON object and nothing else: the complete updated website in the same shape (themes: aurora, sunset, forest, ocean, midnight, rose, mono, gold; section types: hero, features, about, menu, pricing, products, gallery, testimonials, faq, cta, contact). Keep everything the user did not ask to change."""
}
