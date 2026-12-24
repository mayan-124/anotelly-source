
## December finish specification

Use the familiar print range control in all export surfaces. Blank includes every page. Honour one-based ranges and omit the editable archive from sharing. Render page coordinates independent of zoom. Use Windows PrinterJob with PDFBox and Android PrintDocumentAdapter. Handle cancellation without touching source pages. Share temporary PDF, text and PNG with Android read grants. On Windows stage in a private temporary folder and reveal in Explorer for Share. A direct share panel needs Windows Runtime integration and separate tests. Test range projection, large pages, cancellation, unavailable handlers and temporary-file ownership. Never send automatically.

## What is still shallow

Windows opens Explorer for a manual Share action. Android uses read grants. Tests cover projection and cancellation logic. Physical printer layout, provider handling, large bitmaps and receiver interoperability need verification. Windows temporary shares normally expire on JVM exit. Android cache cleanup is opportunistic on later shares.
