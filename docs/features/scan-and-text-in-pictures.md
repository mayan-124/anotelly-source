# Scan documents and find text in pictures

Written 23 December 2026, before the code.

## What the best apps offer
Goodnotes, Samsung Notes and Google Drive: paper found by itself, straightened, cleaned, many pages in one go, text searchable.

## What we build
- Our own paper finder: it finds the sheet's four corners in a photo, on both platforms, without a network or a new library. Corners can be dragged.
- Clean-up: Document (even light, white paper, dark ink), Black and white, Grey, Colour, with strength.
- Several photos in one go, each becomes a page, in order, with rotate, remove and move; into this notebook or a new one.
- Text in pictures: Windows reads it with its own built-in reader, Android with Google's on-device reader. Find then finds words in photos and scans and marks them.

## Left for later
Curved book pages, live outline in the camera view, a scan saved as a PDF with a hidden text layer.

## What is still shallow

Written after building, 23 December 2026, and checked then by automated tests and pictures of the screens.
On 24 December 2026 words in a drawn test picture are found on a tablet, and a photo from the camera lands on the page. Before, the picture reader failed whenever the handwriting reader had started first.

- The paper finder was tested on drawn photos (four table colours, three angles, shadow), not on real camera pictures. White paper on a white table will not be found; then the corners are set by hand.
- Curved book pages stay curved. There is no live outline in the camera view.
- Scanned PDFs without a text layer are still not searched, only pictures and scans added in the app.
- The Android reader adds about 14 MB to what a phone downloads.
- The Android reader knows Latin letters only, so Hindi print is not found. Windows reads the languages installed in Windows.
