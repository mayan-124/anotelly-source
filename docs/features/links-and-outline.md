# Links, headings and the outline

Spec written before the code, 23 December 2026.

**Best apps:** Goodnotes links to pages, notebooks and the web and turns pasted addresses into links; OneNote and Samsung Notes
build a contents list from headings; readers offer a way back after a jump.

**What we build**
1. Text styles: Title, Heading, Subheading, Body, Caption. One tap sets size and weight; the first three are headings.
2. Outline: headings on the pages, in reading order, with their level and page, beside the PDF's outline and the bookmarks.
3. Links on text boxes, shapes, pictures and stickers: a page of this notebook, another notebook, or a web address.
   Selection > More > Link. A small round badge at the corner opens it; Back returns to where you were.
4. A web address typed in a text box becomes its link when the box has none.

**Format:** `heading` (1 to 3) and `link` on page elements, minor marker 3. Older apps ignore both and keep the text.
**Safety:** only http, https and mailto open, and only after the full address is shown and confirmed.
**Edge cases:** a deleted page or notebook says so; a link follows its page when pages move; copies keep the link; locked items open.

## What is still shallow

- Ink cannot carry a link.
- The outline cannot be reordered.
- Badges cover a little of the page and cannot be hidden.

24 December 2026, words: selected words in a text box can be bold, italic, underlined, coloured or a link of their own (bar or Ctrl+B, I, U, K);
without a selection the whole box changes. A tap on linked words follows them with any tool. The look is kept while typing, in PDFs (with
links) and pictures. Format: `spans` on the text box, minor marker 5; older apps show the words plainly. Still shallow: no size or font for
single words, a pen stroke cannot begin on linked words, and linked words in the page shown beside the notebook cannot be tapped.

24 December 2026, headings from handwriting: select ink, then More > Make a heading (Ctrl+Alt+H). The app reads the words, they can be
corrected, and the ink stays as it is. The heading follows its ink when it is moved, recoloured, partly erased, copied or sent to another
page, and goes when all of it is erased. It is stored as an element older apps keep and do not show. Still shallow: changing the
handwriting later does not change the words in the outline, several lines become one heading, a part of the ink copied alone does not take
the heading along, and without a handwriting model the words have to be typed. Not tried with real handwriting on a tablet.

24 December 2026: links go into exported PDFs (pages and addresses, also addresses written in text boxes), with those an imported PDF had. Select text marks the PDF's own links and a tap follows them; only pages and web or mail addresses, never files or programs. On Android the PDF is written once more to add them. Links to other notebooks and 3D views are left out.
