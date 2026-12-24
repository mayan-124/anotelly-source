# Web panel

Spec written before the code, 23 December 2026, after a picture from the user: a small browser over the page with quick access and history.

## What we build
A window over the page that can be moved, made larger or full, and closed; the page stays writable beside it.
- Bar: home, back, forward, address or search, add to favourites, full size, close.
- Quick access: My favourites (add, remove), AI, Study and Everyday sites; Browse history (last 60, clearable, not kept for locked notebooks). Tiles are drawn by us with a letter and a colour: no logos are copied or shipped.
- From the page: take selected words into a search; from the web: "Put on page" with what was copied.
- Android uses the system's WebView. On Windows it uses WebView2; without its engine a site opens in a narrow Edge or default browser window beside Anotelly.
- Private: cookies stay in the panel's own profile; "Clear browsing data" removes them. Only http and https open. Nothing of the notes is given to a site by itself.

## What is still shallow
After the build, 23 December 2026:
- Windows: sites open inside the panel with Microsoft's WebView2 (`app-windows/.../web/`), on a thread of its own, so a slow site does not hold up the window. The loader (195 KB, 1.0.4402.50, signed by Microsoft) ships with the app; the engine is part of Windows 11. A PC without it gets the window beside the app, as before. Tried with a website on this PC, alone and in the real app (first page 1.3 s): back, forward, new windows, blocked links, kept sign-ins, "Clear browsing data", closing with a site open.
- **Not tried by hand:** real websites, signing in, typing on a site and then going back to the page with the keyboard. Windows took no simulated input that evening.
- The browser lies over everything in its area: a menu that would open over it is hidden behind it.
- Repeat the trial: `$env:ANOTELLY_WEB_TEST='1'; .\scripts\test.ps1 app-windows` (a small window appears).
- Android's browser inside the panel compiles but was not tried on a device. No downloads, uploads or pop-up windows; Google may refuse its sign-in inside an embedded browser.
- One page at a time, no tabs. F4 on Windows.
