r"""Writes the two UI audit capture scripts (normal and small window) read by UiAuditSteps.kt.
Run: python scripts/ui-audit/make-scripts.py   then   .\scripts\ui-audit\run.ps1
Coordinates are px in the saved screenshot (window only, 0,0 = top-left)."""
import os
here = os.path.dirname(os.path.abspath(__file__))
TOOLS = "Pen Highlighter Eraser Laser Lasso Shape Bucket Tape Card Text Image Sticker Eyedropper".split()

def normal():
    L = []
    def a(*x): L.extend(x)
    def st(name, dump=True):          # screenshot (+ accessibility dump) of the current state
        L.append(f"shot n/{name}")
        if dump: L.append(f"dump n/{name}")
    a("size 1360 900", "do library")
    st("lib-01-empty")
    for t in ("Maths lecture", "Chemistry notes"):
        a(f"do notebook {t}", "do scribble", "do flag fingerDraws false", "do library")
    a("do pdf", "do library")
    st("lib-02-notebooks")
    a("click 1267 849"); st("lib-03-new-notebook-dialog"); a("key ESC")
    a("click 60 244"); st("lib-04-new-folder-dialog")
    a("click 670 452", "type Maths", "click 778 530"); st("lib-05-folder-created")
    a("click 156 536"); st("lib-06-card-menu"); a("key ESC")
    a("rclick 100 400"); st("lib-07-card-right-click", False); a("key ESC")
    a("click 1141 64"); st("lib-08-focus-dialog"); a("key ESC")
    a("click 680 128", "type chem"); st("lib-09-search", False)
    a("do flag theme Light"); st("lib-10-light", False); a("do flag theme Dark"); st("lib-11-dark", False)
    a("do flag theme System")
    # settings
    a("do settings"); st("set-01")
    for i in range(2, 5): a("wheel 400 500 8"); st(f"set-0{i}", i == 2)
    a("do flag theme Light"); a("wheel 400 500 -40"); st("set-05-light", False); a("do flag theme System")
    # notebook, default state
    a("do library", "do notebook Audit notebook", "do scribble", "do flag fingerDraws false", "do tool Pen")
    st("nb-01-default")
    a("move 310 56", "wait 1800"); st("nb-02-hover-undo", False)
    a("rclick 700 400"); st("nb-03-right-click-page", False)
    a("move 700 700")
    # every tool row, scrolled in five steps
    for t in TOOLS:
        a(f"do tool {t}", "hscroll 600 106 -40")
        a(f"dump n/row-{t}")
        for k in range(5):
            a(f"strip n/row-{t}-{k}", "hscroll 600 106 4")
    a("do tool Pen", "hscroll 600 106 -40")
    # pen-row popups
    a("hscroll 600 106 4", "click 1042 106"); st("pop-01-brushes-menu", False); a("click 20 870")
    a("click 1135 106"); st("pop-02-width-menu"); a("click 20 870")
    a("click 1225 106"); st("pop-03-pen-settings-basic"); a("wheel 640 500 10"); st("pop-04-pen-settings-basic-2", False)
    a("do flag penSettingsFor ink.pen", "click 878 80"); st("pop-05-pen-settings-advanced")
    a("wheel 640 500 10"); st("pop-06-pen-settings-advanced-2", False); a("wheel 640 500 10"); st("pop-07-pen-settings-advanced-3", False)
    a("do flag penSettingsFor null")
    a("hscroll 600 106 30", "click 178 106"); st("pop-08-beautify-menu"); a("click 20 870")
    a("do flag colorPickerOpen true"); st("pop-09-colour-dialog"); a("click 886 228"); st("pop-10-colour-custom", False)
    a("do flag colorPickerOpen false")
    a("do pen stamp.pencil", "do flag penSettingsFor stamp.pencil"); st("pop-11-stamp-settings")
    a("wheel 640 500 10"); st("pop-12-stamp-settings-2", False); a("wheel 640 500 10"); st("pop-13-stamp-settings-3", False)
    a("do flag penSettingsFor null", "do pen pen")
    a("do tool Eraser", "hscroll 600 106 -40", "hscroll 600 106 4", "click 1053 106"); st("pop-14-eraser-advanced"); a("click 20 870")
    a("click 646 106"); st("pop-15-eraser-size", False); a("click 20 870")
    a("do tool Laser", "hscroll 600 106 -40", "hscroll 600 106 4", "click 843 106"); st("pop-16-laser-advanced", False); a("click 20 870")
    # selection
    a("do lasso"); st("sel-01-lasso-selected"); a("hscroll 600 106 30"); st("sel-02-selection-actions")
    a("do flag sendToPage true"); st("sel-03-move-to-page-dialog", False); a("click 20 870")
    a("do beautify"); st("sel-04-beautify-dialog"); a("click 20 870")
    # objects
    a("do tool Text", "click 700 600"); st("obj-01-text-dialog"); a("click 20 870")
    a("do tool Shape", "do drag 0.62 0.30 0.80 0.30 0.80 0.42 0.62 0.42 0.62 0.30"); st("obj-02-shape-drawn", False)
    a("do tool Tape", "do drag 0.20 0.70 0.50 0.74", "click 400 650"); st("obj-03-tape-selected", False)
    a("do tool Sticker", "click 900 700"); st("obj-04-sticker-placed", False)
    a("do flag quiet true"); st("obj-05-quiet-mode"); a("do flag quiet false")
    # panels and dialogs from the top bar
    a("click 434 56"); st("panel-01-history"); a("click 20 870")
    a("do flag pagesOpen true"); st("panel-02-pages")
    a("click 1192 350"); st("panel-03-pages-select"); a("click 1192 350")
    for i, (x, name) in enumerate([(110, "insert-page"), (216, "add-at-end"), (330, "paper"), (452, "size"), (566, "insert-from")], 4):
        a("do flag pagesOpen true", f"click {x} 574"); st(f"panel-0{i}-pages-{name}", False); a("click 20 870")
    a("do flag pagesOpen false")
    a("click 650 56"); st("panel-09-bookmarks-button"); a("click 20 870")
    a("click 796 56"); st("panel-10-flashcards"); a("click 20 870")
    a("click 925 56"); st("panel-11-recall"); a("click 20 870")
    a("click 990 56"); st("panel-12-export"); a("click 20 870")
    a("click 1110 56"); st("panel-13-zoom-menu"); a("click 20 870")
    a("click 1275 56"); st("panel-14-go-to-page"); a("click 20 870")
    a("click 148 56"); st("panel-15-rename"); a("click 20 870")
    a("click 250 56"); st("panel-16-focus-timer"); a("click 20 870")
    # favourites change the row's layout
    a("do tool Pen", "hscroll 600 106 -40", "hscroll 600 106 30", "click 320 106"); st("pop-17-favourite-saved")
    a("do flag theme Light"); st("nb-04-light"); a("do flag penSettingsFor ink.pen"); st("pop-18-pen-settings-light", False)
    a("do flag penSettingsFor null", "do flag theme System")
    # PDF notebook
    a("do pdf"); st("pdf-01-notebook"); a("do flag fingerDraws false")
    a("do tool PdfText", "do mousedrag 0.30 0.20 0.60 0.22"); st("pdf-02-select-text")
    a("do tool Cover"); st("pdf-03-cover-retype")
    a("do tool Pen", "do flag pdfPanel Search"); st("pdf-04-search-bar"); a("do flag pdfPanel null")
    a("do flag pdfPanel Outline"); st("pdf-05-contents-outline"); a("do flag pdfPanel Bookmarks"); st("pdf-06-contents-bookmarks", False)
    a("do flag pdfPanel null")
    # Esc inside dialogs (behaviour check, last: it may leave the notebook)
    a("click 434 56", "key ESC"); st("esc-01-history-then-esc", False)
    return "\n".join(L) + "\n"

def small():
    L = []
    def a(*x): L.extend(x)
    def st(name, dump=True):
        L.append(f"shot s/{name}")
        if dump: L.append(f"dump s/{name}")
    a("size 820 560", "do library")
    st("lib-01-empty", False)
    a("do notebook Maths lecture", "do scribble", "do flag fingerDraws false", "do library")
    a("do pdf", "do library"); st("lib-02-notebooks", False)
    a("click 640 530"); st("lib-03-new-notebook-dialog", False); a("key ESC")
    a("do settings"); st("set-01", False); a("wheel 400 400 8"); st("set-02", False); a("do library")
    a("do notebook Audit notebook", "do scribble", "do flag fingerDraws false")
    st("nb-01-default")
    for t in TOOLS:
        a(f"do tool {t}", "hscroll 400 98 -40"); st(f"row-{t}", t in ("Pen", "Shape"))
    a("do tool Pen")
    for name, flag in [("colour-dialog", "colorPickerOpen true"), ("pen-settings", "penSettingsFor ink.pen"), ("pages", "pagesOpen true"),
                       ("history", "historyOpen true"), ("recall", "recallOpen true"), ("flashcards", "cardsOpen true"),
                       ("go-to-page", "goToPageOpen true")]:
        a(f"do flag {flag}"); st(f"panel-{name}", False); a("do flag " + flag.rsplit(" ", 1)[0] + " " + ("null" if "penSettingsFor" in flag else "false"))
    a("do lasso"); st("sel-01-lasso-selected", False)
    a("do beautify"); st("sel-02-beautify-dialog", False); a("click 20 540")
    a("do flag quiet true"); st("obj-quiet-mode", False); a("do flag quiet false")
    a("size 600 500"); st("nb-02-very-small"); a("size 820 560")
    a("do pdf"); st("pdf-01-notebook")
    return "\n".join(L) + "\n"

open(os.path.join(here, "normal.txt"), "w", newline="\n").write(normal())
open(os.path.join(here, "small.txt"), "w", newline="\n").write(small())
print("written")
