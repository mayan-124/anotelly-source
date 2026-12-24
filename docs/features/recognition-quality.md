# Recognition quality

Goodnotes and OneNote are references for reading handwritten notes. Our developer tool measures the local Beautify pipeline separately for each engine. It reads only the explicitly selected document strokes. Only Android debug builds and Windows development launches with ANOTELLY_RECOGNITION_DEV=1 expose Settings > Developer > Recognition lab. Reuse the lasso and Beautify command, preserving stored point and start times without input hooks. Support a narrow screen, large controls, keyboard focus and an explicit save action. No notebook edits or zoom dependencies.

## Procedure

On Windows run `$env:ANOTELLY_RECOGNITION_DEV='1'; .\scripts\run-windows.ps1`. On Android use the debug app. Choose an installed language in Handwriting. In Developer open the lab, choose Tune or Held out before writing. Choose New session to switch sets. Enter a prompt and select Use Beautify for samples. Write it in a dummy notebook, lasso it and choose Beautify (Ctrl+Shift+B). Check the selected ink, correct the label or retry, then Save. Closing the notebook disarms capture. Use Score set to evaluate the selected language and partition. Include names, punctuation, technical terms, numbers and sentences. Record diagrams, maths and shapes separately as non-text. Delete individual samples in the lab. Files are local, unencrypted, under Windows LocalAppData/AnotellyRecognition or Android noBackupFilesDir/AnotellyRecognition. Never share this directory.

Freeze both sets before tuning. Keep sessions and repeated prompts in one partition. Score Tune before and after each change with identical engine, device, language, segmentation settings and empty personal dictionary. Record aggregate counts and results only. Use Held out once for final validation. Require lower WER without higher CER or fewer exact matches on the same evaluation cohort. Report ties and small sets as inconclusive. Never pool platforms. Compare with synthetic cases only for correctness of the harness.

## Metrics and tests

Trim and collapse whitespace, preserve case and punctuation. Align whitespace tokens with unit insertion, deletion and substitution cost. WER divides total edits by reference words. CER uses Unicode code points including normalized spaces. Character accuracy is 1 minus CER. Exact, top-3 and top-5 divide aligned hits by all reference words. Deletions and missing readings miss. Count empty results and word group count mismatches separately. Reject corrupt input and unavailable engines visibly. Show no score for zero reference words.

Non-text readings are a diagnostic. Automatic replacement is disabled. Later report wrong replacements / replacements, replacements / eligible words, negative samples with any replacement / negatives and 95% Wilson intervals per mode. Zero replacements gives no precision estimate. No confidence claim from rank or small samples.

Test synthetic perfect, missing, shifted and extra tokens, alternatives, empty sets, negative controls, persistence, split isolation and deletion. Verify timing survives reload. Check debug-only visibility, retry, no downloads and narrow layout on both devices. Advanced controls are label, partition and negative examples. No session sync, new model, public benchmark or notebook migration.

## Public writers experiment, specified before tuning

Use only approved local corpora, outside the repo and separate from personal sessions. Check licences, source hashes, writer identifiers, labels and units. Freeze a manifest of corpus version, source hash, writer, partition and sample hashes before any trial. Preserve official writer splits where verified, otherwise assign by seeded writer hash (80% Tune). Reject missing IDs, overlapping writers and duplicate samples. Quarantine repeated held-out prompts from Tune. Keep corpora separate when writer identities cannot be reconciled. Report exclusions and missing timing. Never infer live trigger safety from untimed characters.

For each platform pin engine build, language, hardware, options and dictionary. On Tune compare normal grouping with annotated boundaries where available, then inspect reference recall at ranks 1, 3 and 5, line-token overrides, missing outputs and engine latency. Only then propose one isolated change addressing the largest measured loss. Record dropped trials too. No spelling edits or new defaults without evidence. Run Retype and Beautify regressions on the same reader and check original ink, alternatives and undo.

Lock one candidate before paired Held out evaluation. Require baseline WER > 0, relative WER reduction ≥30%, a positive lower 95% bound on exact-word gain and no CER increase per platform. Report writer and sample counts, raw denominators, skipped inputs, grouping count mismatches separately from boundary mistakes, and paired 95% percentile intervals from 10,000 writer-cluster resamples with fixed seed 20261214. Report median/p95 wall time per page after warmup, identical page order and paired drawing p95 (≤5% increase). Missing measurements remain inconclusive.

## Recorder update and later personal study

Offer separate fixed English prompt decks for Tune and Held out, beginning with short words and lines, then longer lines, capitals, technical terms, numbers, dates, prices and punctuation. Mark drawing and maths instructions as non-text automatically. Show progress, allow previous/next, custom labels and retry, and advance only after a successful save. Retain the intended label and negative flag across the lasso step. A new session resumes the first unsaved prompt in that partition and language. Preserve all existing lab1 samples. Never capture without an explicit Save.

Later, on each platform collect roughly 300–600 held-out words and a similar tuning set, plus around 30 non-text items, over sessions on different days. Separate each session and repeated prompt by partition. Use one local Freeze and score action to snapshot both personal sets in the existing sample format, reject missing partitions or overlap, and reuse exactly those files for later comparisons. Keep scores per platform/language and separate from all public writers. Do not pool sessions with public datasets. Only compare a locked change on Held out. Test generated prompts, negatives, manual labels, freeze, reopen, later additions and errors. No notebook migration.

## Public character baseline

Use the unmodified Windows en-US reader with the default reading options and an empty dictionary. Freeze the official writer split before scoring. The UJI label is one isolated character, so report exact character, CER, 1−CER, aligned top-3/5, missing readings and grouping mismatches. Never call this a word or sentence benchmark. Include all classes, including Spanish characters, with no post-hoc filtering. Report per-split writer bootstrap intervals. Do not tune isolated classes or choose a word intervention from these results.

First diagnostic, Tune only. Replace segmentation with one known group per isolated character, preserving the original strokes and all other reader settings. Compare with the same frozen baseline. This tests how much known boundaries help. Never use the class boundary assumption for arbitrary words or change application behavior based on this diagnostic.

## Technique review

- [OnlineHTR](https://github.com/PellelNitram/OnlineHTR) (MIT) separates stroke preparation and sequence modelling. Check trace order, timing and coordinate scaling against annotation boundaries before blaming the engine. Do not invent pen lifts from scanned images.
- [CTCWordBeamSearch](https://github.com/githubharald/CTCWordBeamSearch) ([MIT](https://github.com/githubharald/CTCWordBeamSearch/blob/master/LICENSE.md)) distinguishes lexicon constraints from n-gram scoring and bounded lookahead. The current engines expose ranked text, without CTC emissions. If Tune shows high candidate recall, test bounded rescoring across adjacent candidate lists while preserving unknown tokens.
- [SymSpell](https://github.com/wolfgarbe/SymSpell) (MIT code) considers splits and joins in noisy text. Compare those only around measured boundary errors. Keep the original candidate and protect numbers, names and technical tokens. Test a user-confirmed vocabulary boost separately using the existing My words feature. No automatic learning, external dictionaries or frequency data.

No external implementation, model or corpus is included. See [dataset review](public-writers.md).

## Recorder operation and verification

Windows PowerShell, set `$env:ANOTELLY_RECOGNITION_DEV='1'` and `$env:ANOTELLY_OFFLINE='1'`, then run `.\scripts\run-windows.ps1`. This is unavailable during Windows self-tests. On Android use the debug build. Select an already installed language under Settings > Handwriting. In Settings > Developer > Recognition lab the first screen shows platform and language, Tune and Held out, a numbered copy prompt, navigation and a non-text flag. Use Beautify for samples arms the notebook prompt bar. Lasso one response, choose Beautify, check the selection and Save or Retry. Stop recording or close the book to disarm. Choose New session and reopen the lab before switching partitions.

Use Score set for exploratory Tune checks. Reserve Freeze and score both sets for the locked evaluation. This single action fingerprints the existing local lab1 files by ID and content, pins segmentation settings and keeps separate aggregate Tune and Held-out baseline reports in the existing app settings store. No copied ink or reference text in settings. Later comparisons require the same inputs and settings. If the cohort changes, restore it or explicitly reset the freeze, losing the old baseline. No notebook schema change. Compare matching engine and app versions manually. On Android these steps apply to authorized local samples only. Android baseline pending. No public data transfer.

## Results and change log · public writers only

| Windows UJI experiment | Tune exact character | Tune CER | Decision |
| --- | --- | --- | --- |
| Unmodified reader | 63.31% | 62.49% | Frozen baseline |
| Known isolated boundary | 65.44% | 37.05% | Diagnostic only. Requires a boundary unavailable in live sentences. |

Held-out original 63.22% exact, 62.73% CER. No Held-out treatment or word improvement claim. See [counts, intervals and platform gaps](../progress-features-B2.md).

## What is still shallow

Real sentence accuracy, device UX, Windows tooltips and pen-button coverage remain unverified. The lab loads the local cohort into memory and checks an immutable fingerprint rather than archiving deleted files. English decks only. Engine version pinning, IAM conversion, automatic mode evaluation and paired personal intervals remain pending. [Public writers](public-writers.md) have a separate PC-only protocol. UJI isolated character classes repeat by design. Keep prompt quarantine for sentences. Personal evaluation pending my own samples.
