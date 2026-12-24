package app.anotelly.core.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.anotelly.core.ui.*
import app.anotelly.core.ui.ai.AiStudy
import app.anotelly.core.ui.ai.putText
import app.anotelly.core.ui.design.*

/** A small browser over the page: it can be moved by its bar, resized at its corner, made full, and the page stays writable around it (docs/features/web-panel.md). */
@Composable
internal fun BoxScope.WebPanel(ctx: ShellContext) {
    if (!ctx.shell.webOpen) return
    val web = ctx.app.web; val page = web.page; val c = Ds.colors; val close = { ctx.shell.webOpen = false }
    var typed by remember(page.url) { mutableStateOf(page.url.orEmpty()) }
    TrackLayer { if (page.url != null) web.home() else close() }
    FloatingPanel(ctx, "web", "Web panel", ctx.shell.webPlace, close = close, bar = { _ ->
        DsIconButton(DsIcon.Home, { web.home() }, name = "Quick access")
        if (web.browser != null) { DsIconButton(DsIcon.ChevronLeft, { page.back() }, name = "Back", enabled = page.canBack && page.url != null); DsIconButton(DsIcon.Forward, { page.forward() }, name = "Forward", enabled = page.canForward && page.url != null) }
        ShellField(typed, { typed = it }, "Search or type an address", ctx.shell, Modifier.weight(1f), leading = DsIcon.Search, onDone = { if (WebState.address(typed) == null) ctx.app.message = "Only web pages can be opened here." else web.open(typed) })
        page.url?.let { u -> DsIconButton(if (web.isFavourite(u)) DsIcon.StarFilled else DsIcon.Star, { web.toggleFavourite(u, page.title) }, name = if (web.isFavourite(u)) "Remove from favourites" else "Add to favourites") }
        run { @Suppress("DEPRECATION") val clip = androidx.compose.ui.platform.LocalClipboardManager.current
            DsIconButton(DsIcon.Paste, { val t = clip.getText()?.text.orEmpty(); if (t.isBlank()) ctx.app.message = "Copy something on the website first." else if (ctx.editor.putText(AiStudy.plain(t))) ctx.app.message = "It is on the page." }, name = "Put copied text on the page") }
    }) {
        val browser = web.browser
        if (page.url != null && browser != null) { if (page.loading) LinearProgressIndicator(Modifier.fillMaxWidth()); browser(page, Modifier.weight(1f).fillMaxWidth()) } else QuickAccess(ctx, Modifier.weight(1f))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickAccess(ctx: ShellContext, modifier: Modifier) {
    val web = ctx.app.web; val c = Ds.colors; var tab by remember { mutableIntStateOf(0) }; var adding by remember { mutableStateOf(false) }; var text by remember { mutableStateOf("") }
    Column(modifier.fillMaxWidth().background(c.surface).verticalScroll(rememberScrollState()).padding(DsSpace.md), Arrangement.spacedBy(DsSpace.sm)) {
        DsSegmented(listOf("Quick access", "History"), tab, { tab = it }, Modifier.fillMaxWidth(), fill = true)
        if (tab == 0) {
            Row(verticalAlignment = Alignment.CenterVertically) { Text("My favourites", style = DsType.section, color = c.onSurface, modifier = Modifier.weight(1f)); DsIconButton(DsIcon.Add, { adding = !adding }, name = "Add a favourite") }
            if (adding) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
                ShellField(text, { text = it }, "Address, for example ncert.nic.in", ctx.shell, Modifier.weight(1f))
                DsButton("Add", { val u = WebState.address(text)?.takeIf { "google.com/search" !in it }; if (u == null) ctx.app.message = "That is not a web address." else { if (!web.isFavourite(u)) web.toggleFavourite(u, ""); text = ""; adding = false } }, kind = DsButtonKind.Primary, enabled = text.isNotBlank())
            }
            if (web.favourites.isEmpty() && !adding) Text("Add the sites you use most with +, or with the star on a page.", style = DsType.caption, color = c.onSurfaceMuted) else Tiles(ctx, web.favourites)
            for (s in WebState.shelves) { Text(s.name, style = DsType.section, color = c.onSurface); Tiles(ctx, s.sites) }
            if (web.browser == null) Text("Sites open in a browser window beside Anotelly.", style = DsType.caption, color = c.onSurfaceMuted)
        } else {
            if (web.history.isEmpty()) Text("Pages you visit here are listed.", style = DsType.body, color = c.onSurfaceMuted)
            for (h in web.history) DsTarget(name = "${h.name}, ${WebState.host(h.url)}", onClick = { web.open(h.url) }, shape = DsShape.small, visualHeight = DsSize.touch, tooltip = false, modifier = Modifier.fillMaxWidth(), look = { i -> DsLook(stateColor(c.surface, c.onSurface, i)) }) {
                Column(Modifier.fillMaxWidth().padding(DsSpace.xs)) { Verbatim(h.name, style = DsType.body, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis); Verbatim(WebState.host(h.url), style = DsType.caption, color = c.onSurfaceMuted, maxLines = 1) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
                if (web.history.isNotEmpty()) DsButton("Clear history", { web.clearHistory() }, kind = DsButtonKind.Quiet)
                web.forget?.let { f -> DsButton("Clear browsing data", { f(); web.clearHistory(); ctx.app.message = "Cookies and sign-ins of the web panel are deleted." }, kind = DsButtonKind.Quiet) }
            }
        }
    }
}

/** A site as a coloured tile with its first letter: no logo of anybody is copied. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Tiles(ctx: ShellContext, sites: List<WebSite>) = FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm), verticalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
    val c = Ds.colors
    for (s in sites) DsTarget(name = s.name, onClick = { ctx.app.web.open(s.url) }, shape = DsShape.small, visualHeight = 88.dp, tooltip = false, modifier = Modifier.width(88.dp), look = { i -> DsLook(stateColor(Color.Transparent, c.onSurface, i)) }) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(48.dp).background(Hue.of(s.name).tile, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) { Verbatim(s.name.take(1).uppercase(), style = DsType.title.copy(fontSize = 22.sp), color = Color.White) }
            Verbatim(s.name, style = DsType.caption, color = c.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
        }
    }
}
