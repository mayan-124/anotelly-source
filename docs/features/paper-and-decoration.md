# Paper colours, tape patterns and more stickers

Spec written before the code, 23 December 2026.

**Best apps:** Goodnotes and Samsung Notes offer white, yellow, dark and tinted paper; Notability's tape has patterns; all have sticker sets.

**What we build**
1. Paper colour per page: White, Cream, Yellow, Mint, Sky, Rose, Grey, Slate and Black, for selected pages or as the default for
   new ones. Lines follow the paper so they stay visible. Same on the canvas, in thumbnails, cards, covers, PNG and PDF.
2. Tape patterns: Paper, Plain, Dots, Checks, Waves, Hearts, Stars. Chosen before laying tape, or for the tape in hand.
3. Forty stickers in five sets: Marks, Study, Feelings, Nature and Arrows, all drawn by our own geometry.

**Format:** `paper` on pages (op 15, and a trailing field when a page is added), `name` on tape. Older apps show the normal paper
and plain tape and keep the ink. Ink is never recoloured: dark ink on Black paper stays dark, and the picker says so.

## What is still shallow

- Ink is not recoloured on dark paper, and nothing suggests a light pen beyond a line of help.
- Tape is not in exports, by design, so its patterns are not either. Stickers cannot be imported or made from ink.

24 December 2026: any paper colour ("Other…"). Line spacing is still fixed: it needs a new field in the note format. Imported paper pictures keep their own colour.
