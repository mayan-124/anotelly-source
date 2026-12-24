# Keeping the page in place on window resize

Maximising or snapping a Windows window (or rotating an Android tablet) keeps the zoom relative to
fit-width. At the top of the notebook the view stays at the top. Elsewhere the page point in the middle of
the view stays in the middle, and a resize never opens an empty band above or below that was not already
there. Before this fix, a window that grew more in height than in width pushed the first page down.

## What is still shallow
- Snapping is covered only by unit tests of narrow and tall sizes; the self-test checks maximise and restore.
- Android rotation was not run on a device.
