# Design system (phase UI-1, restyled in UI-2c)

> **UI-2c supersedes parts of this file.** Where section 5 and the text below disagree, section 5 is current: one Neutral theme, the Tabler icon set, four sizes 20/16/13/11, 34 dp strip tools, the 218 dp popover and the pill style.

Spec written before the code, 2026-12-11, branch `ui-redesign`. Sources: `docs/ui-ux-research.md`
sections 6 and 15, `docs/ui-navigation.md`, `docs/ui-audit.md` (4.4 sizes, 6 target sizes),
`docs/ui-nav-gap.md`.

Code lives in `core-ui/src/commonMain/kotlin/app/anotelly/core/ui/design/` (package
`app.anotelly.core.ui.design`). Both apps use it unchanged.

## 1. What the best apps do

- **Goodnotes, Notability:** one floating tool strip; a tool that has options opens a small
  popover from the tool itself; the colour and width controls are dots and a slider with a live
  preview; selection has a contextual bar; everything else is a sheet.
- **Procreate:** a very small set of sizes and one icon style; sliders show the value and a live
  preview while dragging.
- **OneNote, Krita:** menus and dockers with the same row height and the same header everywhere;
  strong keyboard focus and tooltips that show shortcuts.
- **Material 3 / Fluent 2:** state layers (hover, pressed, focus) as overlays on one base colour,
  a focus outline that does not rely on colour alone, 48 dp (Material) and 40 dp (pen and mouse)
  targets.

We copy none of their code, assets or icons. Our icons, colours and layouts are drawn here.

## 2. What we build

### 2.1 Tokens (`Tokens.kt`)

| Token | Values |
| --- | --- |
| Spacing | 8 dp grid: `xs` 4 (tight pairs only), `sm` 8, `md` 16, `lg` 24, `xl` 32, `xxl` 48 |
| Type | four sizes, two weights: title 20/28 semibold, section 16/24 semibold, body 14/20 regular (and body strong: semibold), caption 12/16 regular. Font: the platform default |
| Shape | `small` 8 (inputs, menus rows), `medium` 12 (cards, popovers), `large` 16 (sheets, dialogs), `full` (chips, swatches, switches) |
| Elevation | three levels: `Canvas` 0 dp, `Floating` 4 dp (bars, popovers, menus, tooltips, toasts), `Sheet` 8 dp (sheets, dialogs). Nothing else casts a shadow |
| Motion | `Fast` 100 ms (state changes), `Standard` 150 ms (popovers, toasts), `Slow` 200 ms (sheets). Ease-out (0, 0, 0.2, 1). Reduced motion: 0 ms. No motion on the canvas while the pen is down (the design system never touches the canvas) |
| Sizes | visual control height 40 dp; touch target 48 dp; icon 24 dp box with a 20 dp glyph; stroke 1.75 dp; focus outline 2 dp with a 2 dp gap; minimum gap between targets 4 dp (the research asks for 5 px; 4 dp is 5 px at 120 % scale and above, and the gallery uses 8 dp) |

### 2.2 Colour roles (`Colors.kt`)

Roles, the same in every theme: `background`, `surface`, `surfaceRaised` (popovers, sheets,
dialogs, menus), `surfaceSunken` (inputs, tracks, segmented background), `outline` (dividers,
decorative), `outlineStrong` (control borders and the visible edge of unselected controls; at
least 3:1), `onSurface`, `onSurfaceMuted`, `accent`, `onAccent`, `accentSoft`, `onAccentSoft`
(selected backgrounds), `danger`, `onDanger`, `dangerSoft`, `onDangerSoft`, `focusRing`, `scrim`,
`inverseSurface`, `onInverseSurface` (toasts, tooltips).

Rules: neutral surfaces, **one accent, one danger colour**. Ink colours never reuse the accent
(a test checks that the accent is at least 40 apart in RGB distance, on a 0 to 441 scale, from every default pen
colour; the pale cyan pen is close to any light dark-mode accent, so 40 is the floor). Disabled content is the content colour at 38 % (exempt from contrast, as WCAG allows).
Hover and pressed are overlays of `onSurface` at 8 % and 14 %; selected is `accentSoft` with an
accent border **and** a check or filled shape, so selection never relies on colour alone.

Two complete themes, each in light and dark, so four palettes:

- **Calm blue:** cool neutral greys, slate-blue accent (deliberately duller than the pen blue).
  The default.
- **Warm paper:** warm off-white and brown-grey neutrals, teal accent.

Selected by a **debug setting** (`ui.designTheme`, Settings > Developer), default Calm blue. The
choice also feeds the Material colour scheme, so the old screens follow it and the two themes
can be compared on real screens.

### 2.3 Icons (`Icons.kt`)

One outline set drawn in code as SVG path data, parsed to `ImageVector`s: 24 dp box, 20 dp glyph
(2 dp padding), 1.75 dp stroke, round caps and joins, no fills (a few dots are filled, as in an
overflow icon). `DsIcon` is an enum; each entry has a `label` (the text name used for tooltips
and screen readers). `DsIconImage(icon, tint)` draws it. The old typed glyphs (`‹ › ▾ ▴ ⚙ ★ ⋮ ✕ × ↑ ↓ ⇆ ↺ ↻`) are replaced
where they are controls (see the progress file for what was and was not replaced).

### 2.4 Components (`Components*.kt`)

Every interactive component has these states: default, hover (pointer), pressed, selected (where
it can be), disabled, focus (visible 2 dp outline, for keyboard and also pad focus). State is
read from an `InteractionSource`; the gallery can force a state (`ForcedState`) to show all of
them side by side. Every one takes a `name` (accessible name, also the tooltip text) and an
optional `shortcut` (shown on Windows as "Name  Ctrl+Z"; on Android the same text is shown as a
label on long-press).

| Component | Visual | Touch target | Notes |
| --- | --- | --- | --- |
| `DsButton` (primary, secondary, quiet, danger) | 40 dp high, pill-less (shape small) | 48 dp | optional leading icon |
| `DsIconButton` | 40 dp square | 48 dp | requires `icon.label` as the name |
| `DsToolButton` | 40 dp square icon, selected = accentSoft + accent underline bar | 48 dp | `hasPopover` draws a small corner mark; the mark is a separate 24 dp button area inside the target (second tap, mark tap, long-press all open the popover) |
| `DsChip` | **40 dp tall**, full shape | **48 dp** | selected shows a check icon as well as colour; optional trailing chevron |
| `DsColorSwatch` | 32 dp circle (40 dp ring when selected) | 48 dp | has a colour **name**, found by nearest named colour; selected draws a check |
| `DsWidthDot` | dot sized to the width inside a 40 dp circle | 48 dp | has a name ("Width 2.4") |
| `DsSliderRow` | label, value, slider, **live preview** slot | 48 dp track row | the preview is passed in by the caller (a stroke sample, a dot) |
| `DsToggleRow` | label, one-line help, switch | 48 dp row | whole row toggles |
| `DsSegmented` | 40 dp, 2 to 4 segments | 48 dp | single choice; selected has a check |
| `DsPopover` | raised surface, medium shape, floating elevation, title row | n/a | anatomy of 6.2: title, content, "More options" group |
| `DsSheet` | bottom sheet in compact width, side sheet in medium and expanded | n/a | same header (title, close) and padding everywhere; slow motion |
| `DsDialog` | large shape, sheet elevation, title, body, up to two actions | n/a | only for confirm, one value, errors (6.4) |
| `DsContextBar` | 4 to 6 icon buttons and a "..." overflow | 48 dp | floating elevation |
| `DsMenu` / `DsMenuItem` | rows 40 dp high | 48 dp | disabled item may carry a hint (empty states become disabled items) |
| `DsTooltip` | inverse surface, caption | n/a | name and shortcut |
| `DsToast` | inverse surface, one line, optional action | n/a | auto hides after 4 s unless it has an action |
| `DsSectionHeader` | section type, divider | 48 dp | `DsMoreOptions` is a collapsible group with a chevron and one line of help |
| `DsEmptyState` | icon, title, one line, optional action | n/a | |

Layout helpers: `WidthClass` (Compact < 600 dp, Medium 600 to 839, Expanded 840 and up; the
research uses the same Material window size classes) and `widthClassOf(dp)`.

### 2.5 Component gallery (`Gallery.kt`)

A screen showing every component in every state. Controls at the top: design theme (Calm blue,
Warm paper), mode (Light, Dark, and "Both side by side"), width (Compact 400 dp, Medium 700 dp,
Expanded 1000 dp, and "Window"). Reached from **Settings > Developer > Component gallery** on both
platforms, and on Windows also by **Ctrl+Alt+G**. Back returns to Settings (Esc and Back close
one layer, as in `ui-navigation.md` 5). The screenshots in `docs/images/ui-gallery/` are rendered
off screen by a test (`GalleryScreenshots`) at the exact widths, so they are repeatable and the
mouse is not used.

### 2.6 Tests

- Target sizes: every component reports a visual height of at least 40 dp and a touch target of
  at least 48 dp where it is a finger control (measured by laying the component out in an
  `ImageComposeScene`).
- Contrast: WCAG AA (4.5:1 text, 3:1 for control edges, focus ring, accent and danger as
  graphics) for every listed pair in all four palettes.
- Accessible names: every interactive component exposes a non-empty name in the semantics tree
  (walked in the scene), and every `DsIcon` has a non-empty label.
- Accent is not an ink colour; the two themes differ; the default is Calm blue; settings
  round-trip.

## 3. Left for later, and why

- Replacing the old components screen by screen: UI-2 and UI-3 (the brief keeps old and new side
  by side until UI-3).
- Left-handed mirroring and docking of the strip: UI-4.
- Custom fonts: the platform default is used; Kalam stays only for handwriting-like text.
- A real focus order and arrow-key navigation inside popovers and menus: only a basic
  Tab order and Enter/Space activation are built here.
- Haptics, sound, high-contrast and forced-colours modes.

## 4. Still shallow after building

See `docs/progress-ui-1.md` (written after the build, with the honest list).

## 5. UI-2c: visual polish (current where it differs from above)

Spec written before the change, 2026-12-11. Details and the honest gaps are in `docs/progress-ui-2c.md`.

- **Themes.** Calm blue and Warm paper are gone. `DesignTheme` has one entry, **Neutral** (`neutral`), light and dark. Light: canvas
  #E8E9EC, chrome white, hairline #DCDEE3, ink #1F2328, secondary #5B616B, accent #3A5BD9, accent-soft #E3E9FB. Dark: canvas #1A1C20,
  chrome #25282D, hairline #363A41, ink #ECEDEF, secondary #A6ABB3, accent #8CB0FF, accent-soft #2C3B5C. The page stays paper white. To add a
  theme later: one enum entry, two palettes, one branch in `dsColors` (the settings chips and the gallery list `DesignTheme.entries`). Old saved
  ids fall back to Neutral. The WCAG AA test covers every palette.
- **Icons.** The Tabler Icons outline set (MIT), 24 box, stroke 1.75, round caps and joins, as path data in `Icons.kt`. The original SVGs of the icons
  we use are in `third_party/tabler-icons/svg/`, the licence in `third_party/tabler-icons/LICENSE`, `LICENSES.md` and Settings > About.
  Chrome (top bar, strip, menus) draws them at 20 dp; elsewhere 24 dp.
- **Type.** Four sizes, two weights: title 20, section 16, body 13, caption 11 (regular and semibold). The platform default font on both platforms,
  never all-caps.
- **Surfaces.** No hard shadows: a hairline border plus the three elevation levels, drawn much softer than in UI-1.
- **Top bar.** One chrome surface, a 1 dp hairline under it, 20 dp icons, Back, title, Undo, Redo, Find, Pages, Share, More.
- **Tool strip.** A floating rounded rectangle (14 dp radius, 1 dp hairline), 46 dp wide. Tools are 34 dp buttons with a 9 dp radius, 2 dp apart,
  thin dividers between the groups (writing, select and add, insert and more). Selected: accent-soft background and an accent icon, no underline.
  Every tool with options has a small filled corner triangle, the selected one included (it is its own 16 dp button). Footer: one input-mode
  button (the device icon with a pen or arrows badge) and one round colour-and-width chip (the colour in an accent ring, the width under it at 11 sp).
  The six colour dots are gone from the strip. In compact windows the strip is a bar along the bottom with 40 dp buttons.
- **Popover.** 218 dp wide, 12 dp radius, hairline border, no close button (Esc, a page tap or another tool closes it). Title, type chips (28 dp
  tall, selected = accent-soft, accent border and a check), width slider with a live stroke preview, colour dots (20 dp, 2 dp accent ring when
  selected, 48 dp target) ending in a plus dot for more colours, opacity, and a "More options" row with a chevron.
- **Pills.** The page pill, the zoom chip and the Focus eye share `DsPill`: chrome fill, 1 dp hairline, 36 dp tall, 18 dp radius. The status row is
  the canvas colour so the pills read as floating.
- **Dense controls.** Strip tools (34 dp), pills (36 dp tall), popover chips (28 dp visual, 36 dp target) and popover dots (28 dp ring, 48 dp target)
  are smaller than the UI-1 floor of 40 dp visual and 48 dp target, on purpose. They are marked in semantics (`DsDenseKey`) and the target-size test holds
  them to 28 dp visual and 34 dp target. All other controls keep 40 and 48.
