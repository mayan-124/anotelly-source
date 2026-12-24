# 3D atlas

Spec written before the code, 24 December 2026, after two pictures from the user (a 3D body with layers and organs in a notes app). "Students inspect 3D models … see them inside, dissect them … deepen it, no shallow feature."

## What the best offer
Notes apps with 3D show a body, ten organs and a cell to turn round. Anatomy programs (Complete Anatomy, Visible Body, BioDigital) add layers, hide and isolate, cut planes, labels and quizzes, for a yearly price. We copy none of their models, pictures or texts.

## What we build
A 3D room in a panel over the page (F3 is Find next, so **F10**; the cube in the toolbar), movable, full size, offline, on Windows and Android.
- **Rooms:** Body (whole person: skeleton, muscles, vessels, nerves, organs), Organs (heart, brain, lungs, liver, pancreas, small and large intestine, kidney, eye, and more, each with its inner parts), Cells and life (animal cell, plant cell, bacterium, virus, DNA, neuron), Chemistry (molecules, orbitals, crystal lattices), Physics and space (atom, solar system), Maths (solids with their nets and sections).
- **Look:** turn, zoom, move, spin by itself, views from six sides, double tap flies to a part, start again.
- **Know:** a tap names a part, says what it is and does, to what it belongs, how large it is; hear the name; go up to the whole it is part of.
- **Dissect:** hide, isolate, see-through; a layer slider from outside to inside; switches with their own transparency for each system; pull everything apart (0 to 100 %); undo for all of it.
- **Cut open:** a plane on three axes and freely tilted, with closed cut faces, so an organ looks sliced and not hollow.
- **Find:** search, regions (head, chest, belly, arm, leg …), a list of all parts.
- **Mark and measure:** labels with lines, a ruler in millimetres.
- **Labs:** the beating heart, breathing lungs, an eye that focuses, cell division step by step, DNA that unzips and is copied, orbits with their real periods, molecules with their angles, how a solid unfolds.
- **Quiz:** "Where is …?" and "What is this?", with a score; wrong ones become flashcards.
- **Guided tours:** seven ways through a model, step by step, read aloud if wanted: the blood's round trip, light in the eye, air, urine, food, a nerve signal, how a protein is made.
- **With the notes:** put the view as a picture on the page (with labels), put the description, ask the AI about the part, make flashcards (made one after another they share a page). The room opens where it was left.
- **From the notes:** "Show in 3D" on a selected word, typed or handwritten, finds the model and the part. A picture from the atlas carries a cube badge that opens the same view again.
- **My models:** the student's own GLB, STL or OBJ file, with all tools. It stays on the device.

## Models and licences
- Body: BodyParts3D 4.0, © The Database Center for Life Science, CC BY 4.0 (licence page of 27 February 2025).
- Organs: Human Reference Atlas 3D Reference Object Library (HuBMAP; made from the Visible Human data of the National Library of Medicine; brain by the Allen Institute), CC BY 4.0.
- Everything else, all texts and materials: made for Anotelly.
- three.js (MIT) draws them, in the system's WebView. Models are reduced in detail and stored in a small format of our own (`scripts/atlas/`).

## How it works
`resources/atlas/` is a small offline website (`atlas.js`, `rooms/*.js`, `models/*.atm`). It has no internet (content policy) and an address of its own that only exists inside the app. It talks to the app by a few messages (`AtlasHost`): picture, text, cards, question, state.

## Not a medical device
Models show one adult and are simplified. The panel says so.

## As built (24 December 2026)
- 43 models: the body (2,211 parts, 815,000 triangles), 23 organs and regions, 10 of cells and life, 4 of chemistry (15 molecules, orbitals, lattices, 36 atoms), 3 of space and physics, 2 of maths. 14 have a lab. 11 MB in all.
- Page: `atlas.js`, `scene.js` (drawing, cutting, picking), `own.js` (files), `info.js` (texts, tours). App: `AtlasState.kt`, `shell/AtlasPanel.kt`, `shell/FloatingPanel.kt` (shared with the web panel); Windows `AtlasView` in `WindowsBrowser.kt`, Android `AndroidAtlas.kt`.
- A picture keeps its view in the element's link (`model:{…}`). Versions without the atlas show the picture without a badge.
- Safety: the view knows only files that came with the app; any other address is refused; messages are checked and limited; nothing goes to the internet.
- Measured in WebView2 on the PC (RTX 4060): first start ever 2 to 3 s (it was 17 s until the surface noise became a texture), turning the body at about 170 frames a second, a cut through the whole body 12 ms.
- Keys: F10 opens and closes; Space, + −, C, L, F, H, I, X, Home, Ctrl+Z inside.
- Tests: `AtlasTest`, `PaperAndLinkTest`, `DeskShellTest`, `WindowsBrowserTest.theAtlasRunsInside` (asks for ANOTELLY_WEB_TEST=1, opens a window), a self-test step, `node scripts/atlas/check.mjs` for the hand-made models.

## Added later on 24 December 2026
- **Valves:** the four heart valves open and shut in step with the beat. A slider stops the beat at any moment; "Valves only" shows them from above. Their cusps meet along the seams between their corners. They are no longer cut by the plane.
- **Arm and Leg** (45 models now): elbow, turning the hand, knee and ankle bend with muscles, tendons and vessels on them. Shows which muscles bend, stretch or turn.
- **My models** are kept on the device (24 at most, 120 MB each), with a small picture, and the room opens where it was left. A picture from such a model opens it again on the same device.
- `node scripts/atlas/check.mjs` also checks that valves shut and that bones keep their size.

## What is still shallow
- **Not tried on a tablet or phone.** It compiles for Android and the page was looked at in phone size, but speed, memory and touch on a real device are unknown. The body takes 23 MB of the graphics memory for its shapes alone.
- Texts: about 260 kinds of parts have a description of their own; the other names (small vessels, single muscles) only say what kind of part they are. English only.
- The body is one adult man. A female body, a child and variants are missing; uterus, ovary and placenta are single models. External genitals are left out.
- Peripheral nerves are missing (only those of the eye and the brain's own), and so are the lymph vessels: the free data has none.
- Muscles have no origin or insertion. They follow the joint but do not shorten or swell. Only the left elbow, forearm, knee and ankle bend; shoulder, hip, spine, fingers and the whole body do not.
- Labs show principles. The heart shrinks and grows instead of twisting, the threads that hold the valves are not in the model; the lungs move as a whole.
- Chemistry has 15 molecules and no editor. Reactions are missing. The solar system has no moons except our own.
- Undo covers dissecting and cutting, not lab values. The ruler measures straight lines on the surface, not along a curve.
- Own files: no textures, no compressed GLB (Draco), at most a million triangles. They are not in backups and do not travel to another device.
- Pronunciation uses the system's voice and is sometimes wrong for Latin names.
