package app.kiln.core.web

import app.kiln.core.text.CodeFile

/**
 * Turns a [SiteSpec] into a finished, responsive website: index.html, style.css, script.js.
 * The look comes from here, not from the model, so even a very small model gives a site that
 * looks designed: modern layout, eight colour themes with automatic dark mode, a mobile menu,
 * scroll animations and no external files or fonts (it works offline and in the in-app preview).
 */
object SiteBuilder {
    fun build(spec: SiteSpec, year: Int = java.time.Year.now().value): List<CodeFile> = listOf(
        CodeFile("index.html", html(spec, year)), CodeFile("style.css", CSS), CodeFile("script.js", JS),
    )

    fun esc(s: String): String = buildString { for (c in s) when (c) { '&' -> append("&amp;"); '<' -> append("&lt;"); '>' -> append("&gt;"); '"' -> append("&quot;"); '\'' -> append("&#39;"); else -> append(c) } }

    /** A short menu label: the section's own title if it is short, else the usual name for that kind of section. */
    fun navLabel(s: SiteSection): String {
        val t = s.title.trim()
        if (t.length <= 18) return t
        return SiteVisuals.title("", s.type).ifBlank { t.split(" ").take(2).joinToString(" ") }
    }

    private fun slug(s: String, i: Int) = s.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "section" }.take(24) + "-$i"

    private fun html(spec: SiteSpec, year: Int): String {
        val ids = spec.sections.mapIndexed { i, s -> slug(s.title.ifBlank { s.type }, i) }
        val navItems = spec.sections.mapIndexedNotNull { i, s ->
            if (s.type == "hero" || s.type == "cta" || s.title.isBlank()) null else "<a href=\"#${ids[i]}\">${esc(navLabel(s))}</a>"
        }.take(5)
        val contactId = spec.sections.indices.firstOrNull { spec.sections[it].type == "contact" }?.let { ids[it] }
        val aboutId = spec.sections.indices.firstOrNull { spec.sections[it].type != "hero" }?.let { ids[it] }
        val body = spec.sections.mapIndexed { i, s -> section(s, ids[i], contactId, aboutId, spec) }.joinToString("\n")
        return """<!doctype html>
<html lang="en" data-theme="${esc(spec.theme)}">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>${esc(spec.title)}</title>
<meta name="description" content="${esc(spec.tagline)}">
<link rel="stylesheet" href="style.css">
</head>
<body>
<header class="nav" id="top">
  <a class="brand" href="#top"><span class="logo">${esc(spec.emoji)}</span><span>${esc(spec.title)}</span></a>
  <nav id="menu" aria-label="Main">${navItems.joinToString("")}${if (contactId != null) "<a class=\"pill\" href=\"#$contactId\">Contact</a>" else ""}</nav>
  <button class="icon-btn" id="mode" aria-label="Switch light and dark">🌓</button>
  <button class="icon-btn burger" id="burger" aria-label="Menu" aria-expanded="false">☰</button>
</header>
<main>
$body
</main>
<footer class="footer">
  <div class="container foot">
    <div><strong>${esc(spec.emoji)} ${esc(spec.title)}</strong><br><span class="muted">${esc(spec.tagline)}</span></div>
    <div class="muted">&copy; $year ${esc(spec.title)} · Made with Kiln</div>
  </div>
</footer>
<script src="script.js"></script>
</body>
</html>
"""
    }

    private fun items(s: SiteSection, cls: String, card: (SiteItem, Int) -> String) =
        "<div class=\"$cls\">" + s.items.mapIndexed { i, it -> card(it, i) }.joinToString("") + "</div>"

    private fun head(s: SiteSection): String = buildString {
        if (s.title.isNotBlank()) append("<h2>${esc(s.title)}</h2>")
        if (s.text.isNotBlank()) append("<p class=\"lead\">${esc(s.text)}</p>")
    }

    private fun section(s: SiteSection, id: String, contactId: String?, firstId: String?, spec: SiteSpec): String = when (s.type) {
        "hero" -> """<section class="hero" id="$id">
  <div class="blob b1"></div><div class="blob b2"></div>
  <div class="container hero-inner reveal">
    <div class="hero-emoji" aria-hidden="true">${esc(spec.emoji)}</div>
    <h1>${esc(s.title.ifBlank { spec.title })}</h1>
    <p class="hero-sub">${esc(s.text.ifBlank { spec.tagline })}</p>
    <div class="hero-actions">
      <a class="btn primary" href="#${contactId ?: firstId ?: "top"}">${esc(s.button.ifBlank { "Get started" })}</a>
      ${if (firstId != null) "<a class=\"btn ghost\" href=\"#$firstId\">Learn more</a>" else ""}
    </div>
  </div>
</section>"""
        "features", "steps" -> """<section class="section" id="$id"><div class="container reveal">${head(s)}
${items(s, "grid", { it, i -> "<article class=\"card\"><div class=\"ico\">${esc(it.icon.ifBlank { if (s.type == "steps") "${i + 1}" else "✨" })}</div><h3>${esc(it.title)}</h3><p>${esc(it.text)}</p></article>" })}
</div></section>"""
        "menu", "pricing", "products" -> """<section class="section alt" id="$id"><div class="container reveal">${head(s)}
${items(s, "menu", { it, _ -> "<div class=\"menu-item\"><div class=\"menu-main\"><div class=\"menu-top\"><h3>${esc(it.icon)} ${esc(it.title)}</h3>${if (it.tag.isNotBlank()) "<span class=\"tag\">${esc(it.tag)}</span>" else ""}<span class=\"dots\"></span><span class=\"price\">${esc(it.price)}</span></div><p>${esc(it.text)}</p></div></div>" })}
</div></section>"""
        "testimonials" -> """<section class="section" id="$id"><div class="container reveal">${head(s)}
${items(s, "grid", { it, _ -> "<figure class=\"card quote\"><blockquote>&ldquo;${esc(it.text.ifBlank { it.title })}&rdquo;</blockquote><figcaption><strong>${esc(if (it.text.isBlank()) "" else it.title)}</strong> ${if (it.tag.isNotBlank()) "<span class=\"muted\">· ${esc(it.tag)}</span>" else ""}</figcaption></figure>" })}
</div></section>"""
        "gallery" -> """<section class="section alt" id="$id"><div class="container reveal">${head(s)}
${items(s, "gallery", { it, i -> "<div class=\"tile t${i % 6}\"><span class=\"tile-emoji\">${esc(it.icon.ifBlank { spec.emoji })}</span><span class=\"tile-cap\">${esc(it.title)}</span></div>" })}
</div></section>"""
        "faq" -> """<section class="section" id="$id"><div class="container narrow reveal">${head(s)}
${s.items.joinToString("") { "<details class=\"faq\"><summary>${esc(it.title)}</summary><p>${esc(it.text)}</p></details>" }}
</div></section>"""
        "contact" -> """<section class="section alt" id="$id"><div class="container reveal">${head(s)}
  <div class="contact">
    <div class="contact-info">
      ${if (s.email.isNotBlank()) "<p>✉️ <a href=\"mailto:${esc(s.email)}\">${esc(s.email)}</a></p>" else ""}
      ${if (s.phone.isNotBlank()) "<p>📞 <a href=\"tel:${esc(s.phone.filter { it.isDigit() || it == '+' })}\">${esc(s.phone)}</a></p>" else ""}
      ${if (s.address.isNotBlank()) "<p>📍 ${esc(s.address)}</p>" else ""}
    </div>
    <form class="form" id="contact-form" data-email="${esc(s.email)}">
      <label>Your name<input name="name" required autocomplete="name"></label>
      <label>Email<input name="email" type="email" required autocomplete="email"></label>
      <label>Message<textarea name="message" rows="4" required></textarea></label>
      <button class="btn primary" type="submit">Send message</button>
      <p class="form-note" id="form-note" role="status"></p>
    </form>
  </div>
</div></section>"""
        "cta" -> """<section class="cta" id="$id"><div class="container reveal"><h2>${esc(s.title)}</h2>${if (s.text.isNotBlank()) "<p>${esc(s.text)}</p>" else ""}
<a class="btn light" href="#${contactId ?: "top"}">${esc(s.button.ifBlank { "Get in touch" })}</a></div></section>"""
        // "about" and anything unknown: text with optional highlight numbers.
        else -> """<section class="section" id="$id"><div class="container narrow reveal">${head(s)}
${if (s.items.isNotEmpty()) items(s, "stats", { it, _ -> "<div class=\"stat\"><strong>${esc(it.title)}</strong><span>${esc(it.text)}</span></div>" }) else ""}
</div></section>"""
    }

    private val CSS = """
:root{--radius:18px;--maxw:1100px;--shadow:0 10px 30px rgba(20,20,40,.08);--shadow2:0 18px 44px rgba(20,20,40,.16);
--font:ui-sans-serif,system-ui,-apple-system,"Segoe UI",Roboto,"Helvetica Neue",Arial,sans-serif;
--bg:#ffffff;--bg2:#f6f7fb;--surface:#ffffff;--text:#14151a;--muted:#5b6070;--line:#e6e8ef;--p1:#6d5dfc;--p2:#22c3f5;--on:#ffffff}
[data-theme=aurora]{--p1:#6d5dfc;--p2:#22c3f5}
[data-theme=sunset]{--p1:#ff6a3d;--p2:#ff2e93}
[data-theme=forest]{--p1:#16a34a;--p2:#84cc16;--bg2:#f3f8f2}
[data-theme=ocean]{--p1:#0ea5e9;--p2:#14b8a6;--bg2:#f1f8fb}
[data-theme=midnight]{--p1:#7c5cff;--p2:#00e0ff;--bg:#0b0d17;--bg2:#10142a;--surface:#151a33;--text:#eef0ff;--muted:#a3a9c9;--line:#262c52;--shadow:0 10px 30px rgba(0,0,0,.4);--shadow2:0 18px 44px rgba(0,0,0,.55)}
[data-theme=rose]{--p1:#e11d74;--p2:#fb7185;--bg2:#fff4f7}
[data-theme=mono]{--p1:#111111;--p2:#555555;--bg2:#f4f4f4}
[data-theme=gold]{--p1:#b7791f;--p2:#f5b942;--bg2:#fbf7ee}
@media (prefers-color-scheme:dark){html:not([data-mode=light]):not([data-theme=midnight]){--bg:#0e1017;--bg2:#131622;--surface:#181c2b;--text:#eef0f7;--muted:#a1a7bd;--line:#262b40;--shadow:0 10px 30px rgba(0,0,0,.4);--shadow2:0 18px 44px rgba(0,0,0,.55)}[data-theme=mono]{--p1:#f2f2f2;--p2:#9a9a9a;--on:#111}}
html[data-mode=dark]:not([data-theme=midnight]){--bg:#0e1017;--bg2:#131622;--surface:#181c2b;--text:#eef0f7;--muted:#a1a7bd;--line:#262b40;--shadow:0 10px 30px rgba(0,0,0,.4);--shadow2:0 18px 44px rgba(0,0,0,.55)}
html[data-mode=dark][data-theme=mono]{--p1:#f2f2f2;--p2:#9a9a9a;--on:#111}
*{box-sizing:border-box;margin:0;padding:0}html{scroll-behavior:smooth;scroll-padding-top:76px}
body{font-family:var(--font);background:var(--bg);color:var(--text);line-height:1.65;font-size:17px;-webkit-font-smoothing:antialiased}
a{color:var(--p1);text-decoration:none}img{max-width:100%}
.container{width:min(var(--maxw),92%);margin:0 auto}.narrow{max-width:760px}.muted{color:var(--muted)}
h1,h2,h3{line-height:1.15;letter-spacing:-.02em}
h1{font-size:clamp(2.4rem,6vw,4.4rem);font-weight:800}h2{font-size:clamp(1.8rem,3.6vw,2.6rem);font-weight:800;margin-bottom:.5rem}h3{font-size:1.15rem;font-weight:700}
.lead{color:var(--muted);font-size:1.12rem;max-width:62ch;margin:.4rem 0 2rem}
.nav{position:sticky;top:0;z-index:50;display:flex;align-items:center;gap:1rem;padding:.8rem max(4%,calc((100% - var(--maxw))/2));background:color-mix(in srgb,var(--bg) 80%,transparent);backdrop-filter:saturate(1.4) blur(14px);-webkit-backdrop-filter:saturate(1.4) blur(14px);border-bottom:1px solid var(--line)}
.brand{display:flex;align-items:center;gap:.6rem;font-weight:800;font-size:1.1rem;color:var(--text);margin-right:auto}
.logo{display:grid;place-items:center;width:38px;height:38px;border-radius:12px;background:linear-gradient(135deg,var(--p1),var(--p2));color:var(--on);font-size:1.2rem}
#menu{display:flex;align-items:center;gap:.3rem}#menu a{color:var(--text);padding:.45rem .8rem;border-radius:999px;font-weight:600;font-size:.95rem;opacity:.85}
#menu a:hover{background:var(--bg2);opacity:1}#menu a.pill{background:linear-gradient(135deg,var(--p1),var(--p2));color:var(--on);opacity:1}
.icon-btn{border:1px solid var(--line);background:var(--surface);color:var(--text);width:40px;height:40px;border-radius:12px;font-size:1.1rem;cursor:pointer}.burger{display:none}
.hero{position:relative;overflow:hidden;padding:clamp(4rem,12vw,9rem) 0 clamp(3.5rem,10vw,7rem);text-align:center;background:radial-gradient(1200px 500px at 50% -10%,color-mix(in srgb,var(--p1) 22%,transparent),transparent),var(--bg)}
.blob{position:absolute;border-radius:50%;filter:blur(70px);opacity:.45;z-index:0;animation:float 14s ease-in-out infinite}
.b1{width:340px;height:340px;background:var(--p1);left:-80px;top:40px}.b2{width:300px;height:300px;background:var(--p2);right:-60px;bottom:-40px;animation-delay:-6s}
@keyframes float{50%{transform:translate(30px,-24px) scale(1.08)}}
.hero-inner{position:relative;z-index:1}.hero-emoji{font-size:clamp(3rem,8vw,5rem);margin-bottom:1rem;filter:drop-shadow(0 12px 24px rgba(0,0,0,.18))}
.hero h1{background:linear-gradient(135deg,var(--text) 30%,var(--p1));-webkit-background-clip:text;background-clip:text;color:transparent;max-width:18ch;margin:0 auto}
.hero-sub{color:var(--muted);font-size:clamp(1.05rem,2.2vw,1.35rem);max-width:46ch;margin:1.2rem auto 2rem}
.hero-actions{display:flex;gap:.8rem;justify-content:center;flex-wrap:wrap}
.btn{display:inline-block;padding:.9rem 1.5rem;border-radius:999px;font-weight:700;font-size:1rem;border:1.5px solid transparent;cursor:pointer;transition:transform .2s,box-shadow .2s}
.btn:hover{transform:translateY(-2px)}.btn.primary{background:linear-gradient(135deg,var(--p1),var(--p2));color:var(--on);box-shadow:0 10px 26px color-mix(in srgb,var(--p1) 45%,transparent)}
.btn.ghost{border-color:var(--line);color:var(--text);background:var(--surface)}.btn.light{background:#fff;color:#111}
.section{padding:clamp(3.5rem,8vw,6rem) 0}.section.alt{background:var(--bg2)}
.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(250px,1fr));gap:1.3rem}
.card{background:var(--surface);border:1px solid var(--line);border-radius:var(--radius);padding:1.6rem;box-shadow:var(--shadow);transition:transform .25s,box-shadow .25s}
.card:hover{transform:translateY(-6px);box-shadow:var(--shadow2)}.card p{color:var(--muted);margin-top:.45rem}
.ico{display:grid;place-items:center;width:52px;height:52px;border-radius:16px;font-size:1.6rem;margin-bottom:1rem;background:linear-gradient(135deg,color-mix(in srgb,var(--p1) 18%,transparent),color-mix(in srgb,var(--p2) 18%,transparent))}
.stats{display:grid;grid-template-columns:repeat(auto-fit,minmax(150px,1fr));gap:1rem;margin-top:1.5rem}
.stat{background:var(--surface);border:1px solid var(--line);border-radius:var(--radius);padding:1.2rem;text-align:center}
.stat strong{display:block;font-size:2rem;font-weight:800;background:linear-gradient(135deg,var(--p1),var(--p2));-webkit-background-clip:text;background-clip:text;color:transparent}.stat span{color:var(--muted);font-size:.92rem}
.menu{display:grid;grid-template-columns:repeat(auto-fit,minmax(320px,1fr));gap:.4rem 3rem}
.menu-item{padding:1rem 0;border-bottom:1px dashed var(--line)}.menu-top{display:flex;align-items:baseline;gap:.6rem}.dots{flex:1}
.price{font-weight:800;color:var(--p1)}.menu-item p{color:var(--muted);font-size:.95rem}
.tag{font-size:.7rem;font-weight:800;text-transform:uppercase;letter-spacing:.06em;padding:.15rem .55rem;border-radius:999px;background:var(--bg2);border:1px solid var(--line);color:var(--muted)}
.quote blockquote{font-size:1.08rem}.quote figcaption{margin-top:1rem;font-size:.95rem}
.gallery{display:grid;grid-template-columns:repeat(auto-fit,minmax(220px,1fr));gap:1rem}
.tile{position:relative;aspect-ratio:4/3;border-radius:var(--radius);display:grid;place-items:center;overflow:hidden;color:#fff;transition:transform .3s}.tile:hover{transform:scale(1.03)}
.tile-emoji{font-size:3.4rem;filter:drop-shadow(0 8px 16px rgba(0,0,0,.25))}.tile-cap{position:absolute;left:0;right:0;bottom:0;padding:.7rem 1rem;font-weight:700;background:linear-gradient(transparent,rgba(0,0,0,.55))}
.t0{background:linear-gradient(135deg,var(--p1),var(--p2))}.t1{background:linear-gradient(135deg,var(--p2),var(--p1))}.t2{background:linear-gradient(45deg,var(--p1),#ff7ab6)}
.t3{background:linear-gradient(135deg,#34d399,var(--p2))}.t4{background:linear-gradient(135deg,#fbbf24,var(--p1))}.t5{background:linear-gradient(135deg,#60a5fa,var(--p1))}
.faq{background:var(--surface);border:1px solid var(--line);border-radius:14px;padding:1rem 1.3rem;margin-bottom:.8rem}.faq summary{cursor:pointer;font-weight:700;list-style:none}
.faq summary::after{content:"+";float:right;font-size:1.3rem;color:var(--p1)}.faq[open] summary::after{content:"–"}.faq p{margin-top:.7rem;color:var(--muted)}
.contact{display:grid;grid-template-columns:1fr 1.2fr;gap:2.5rem;align-items:start}.contact-info p{margin-bottom:.8rem;font-size:1.05rem}
.form{background:var(--surface);border:1px solid var(--line);border-radius:var(--radius);padding:1.6rem;box-shadow:var(--shadow);display:grid;gap:1rem}
.form label{display:grid;gap:.35rem;font-weight:600;font-size:.92rem}.form input,.form textarea{font:inherit;padding:.8rem 1rem;border-radius:12px;border:1.5px solid var(--line);background:var(--bg);color:var(--text)}
.form input:focus,.form textarea:focus{outline:none;border-color:var(--p1);box-shadow:0 0 0 4px color-mix(in srgb,var(--p1) 20%,transparent)}.form-note{color:var(--muted);font-size:.9rem;min-height:1.2em}
.cta{padding:clamp(3.5rem,8vw,5.5rem) 0;text-align:center;color:#fff;background:linear-gradient(135deg,var(--p1),var(--p2))}.cta h2{color:#fff}.cta p{opacity:.92;margin:.5rem auto 1.6rem;max-width:52ch;font-size:1.1rem}
.footer{border-top:1px solid var(--line);padding:2.2rem 0;background:var(--bg)}.foot{display:flex;justify-content:space-between;gap:1rem;flex-wrap:wrap;font-size:.95rem}
/* Sections only start hidden when scripts run (class "js"), so the page is never blank without them. */
.js .reveal{opacity:0;transform:translateY(24px);transition:opacity .7s ease,transform .7s ease}.js .reveal.in{opacity:1;transform:none}
@media (max-width:760px){.burger{display:block}#menu{position:absolute;left:0;right:0;top:100%;flex-direction:column;align-items:stretch;padding:.6rem 4%;background:var(--bg);border-bottom:1px solid var(--line);display:none}
#menu.open{display:flex}#menu a{padding:.8rem 1rem}.contact{grid-template-columns:1fr}.menu{grid-template-columns:1fr}body{font-size:16px}}
@media (prefers-reduced-motion:reduce){*{animation:none!important;transition:none!important}.js .reveal{opacity:1;transform:none}html{scroll-behavior:auto}}
"""

    private val JS = """
(function () {
  var root = document.documentElement;
  root.classList.add('js');
  // Show sections as they scroll into view; whatever is still hidden after a few seconds is shown anyway.
  var els = document.querySelectorAll('.reveal');
  if ('IntersectionObserver' in window) {
    var io = new IntersectionObserver(function (entries) {
      entries.forEach(function (e) { if (e.isIntersecting) { e.target.classList.add('in'); io.unobserve(e.target); } });
    }, { threshold: 0.05 });
    els.forEach(function (el) { io.observe(el); });
    setTimeout(function () { els.forEach(function (el) { el.classList.add('in'); }); }, 4000);
  } else { els.forEach(function (el) { el.classList.add('in'); }); }

  // Mobile menu.
  var burger = document.getElementById('burger'), menu = document.getElementById('menu');
  burger.addEventListener('click', function () { var open = menu.classList.toggle('open'); burger.setAttribute('aria-expanded', open); });
  menu.addEventListener('click', function (e) { if (e.target.tagName === 'A') menu.classList.remove('open'); });

  // Light / dark switch, remembered when the browser allows it.
  var saved = null; try { saved = localStorage.getItem('mode'); } catch (e) {}
  if (saved) root.setAttribute('data-mode', saved);
  document.getElementById('mode').addEventListener('click', function () {
    var dark = root.getAttribute('data-mode') ? root.getAttribute('data-mode') === 'dark' : window.matchMedia('(prefers-color-scheme: dark)').matches;
    var next = dark ? 'light' : 'dark'; root.setAttribute('data-mode', next);
    try { localStorage.setItem('mode', next); } catch (e) {}
  });

  // The contact form has no server: it opens the visitor's email app with the message filled in.
  var form = document.getElementById('contact-form');
  if (form) form.addEventListener('submit', function (e) {
    e.preventDefault();
    var d = new FormData(form), to = form.getAttribute('data-email') || '';
    var body = encodeURIComponent((d.get('message') || '') + '\n\n' + (d.get('name') || '') + ' <' + (d.get('email') || '') + '>');
    var note = document.getElementById('form-note');
    if (to) { window.location.href = 'mailto:' + to + '?subject=' + encodeURIComponent('Message from ' + (d.get('name') || 'your website')) + '&body=' + body; note.textContent = 'Opening your email app…'; }
    else { note.textContent = 'Thank you! This demo form does not send anything yet.'; }
    form.reset();
  });
})();
"""
}
