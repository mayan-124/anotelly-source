# AI study helper

Spec written before the code, 23 December 2026. The user: "if anyone has a subscription of AI, he can integrate our note app … detailed, not shallow".

## What the best apps offer
Goodnotes, Notability and OneNote have a chat beside the page, summaries, quizzes and flashcards from notes, and help with maths. They run on the maker's own servers and need the maker's subscription. Freenotes also shows AI websites in a small window.

## Two ways in, because subscriptions and keys are different things
A ChatGPT, Claude or Gemini **subscription** lets a person use that website; its makers do not let other apps sign in with it. An **API key** is made for apps and is billed separately.
1. **With a subscription:** Anotelly prepares the question with the chosen notes, copies it, and opens the AI's own website in the web panel (docs/features/web-panel.md), where the user is signed in. They paste, and copy the answer back with one tap ("Paste answer on page").
2. **With a key, or free on the own computer:** answers stream into the panel beside the page. Claude, ChatGPT (OpenAI), Gemini, any service that speaks OpenAI's format (OpenRouter, Groq, DeepSeek, Mistral …) and Ollama, which runs on the user's own computer without internet or cost.

## What we build
- **Panel beside the page** (F8, the toolbar, the action search): chat with streaming, stop, try again, history for each notebook.
- **What the AI sees** is always chosen and shown: Selection, This page, Whole notebook, or Nothing; as words (typed text, PDF text, handwriting read by our own reader) and, if wanted, a picture for diagrams. Nothing is ever sent without a tap.
- **Study actions:** Explain simply, Summarise, Solve step by step, Check my work, Key terms, Memory tricks, Quiz me, Make flashcards, Exam questions, Translate.
- **Quiz:** played in the panel, one question at a time, with the reason and a score; wrong ones can be made into flashcards.
- **Flashcards:** put on new pages of the notebook as question and answer, with real cards for the review schedule.
- **Answers** can be put on the page as text, copied, or asked further. Undo works for everything put in the notebook.
- **Advanced:** model (listed by the service itself), own address, how detailed, language of the answers, own instructions.
- **Safety:** keys are sealed by Windows (DPAPI) or the Android Keystore, never logged, never in an address, never in sync or a backup in readable form. Only https, except the user's own computer. Locked notebooks ask first and their chats are not kept. What notes say is marked as material, not as orders to the AI.

## Left for later
Tools that let the AI change pages by itself, voice, own servers, sharing chats.

## What is still shallow
After the build, 23 December 2026:
- **No real AI has answered yet.** Requests and answers are tested for every service with made-up answers, and streaming, errors and Stop over a real connection to a server on this PC. Nobody's key was used. The first try with a real key can show small differences.
- Our own small client instead of the makers' kits: Anthropic's Java kit alone is 58 MB and speaks only to Claude. So new features of a service do not come by themselves. If Claude declines a question there is no second model that takes over; the panel says so.
- A picture of a page does not show the PDF behind it; the PDF's words are sent.
- Whole notebook means its first 120,000 letters.
- Key and settings are kept on the device; the talks are not synced.
- Ollama is offered on Windows only.
- F6 on Windows; no pen button.

## Answers as in a book (24 December 2026)
Headings, bold, lists, tables, code and formulas (fractions, roots, sums, integrals, matrices, cases, vectors, chemical equations) are set in the panel: `Rich.kt`, `Tex.kt`, `RichView.kt`. An answer that is still coming in is shown as far as it can be read. "Put on page" writes ordinary characters (x² + 1/2), so a formula on the page is not set as in the panel; that is still to do.
