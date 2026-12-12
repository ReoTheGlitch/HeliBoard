# thesaurus.txt: sources

Asset: `app/src/main/assets/writing/thesaurus.txt`, built 2026-12-12 by `dictionaries/thesaurus-build.py`.

Format: UTF-8, LF, one line per head word, `head|syn1,syn2,...`. Heads are lowercase `[a-z-]`, unique,
sorted in plain code point order (same as Kotlin `String.compareTo`), so the file can be binary-searched or
loaded into a map. Synonyms are in order of usefulness; a few are two-word phrases ("turned on", "cry out").

## Counts
- 23,750 head words, 101,135 synonyms, average 4.26 per head (1 to 12).
- 1,055,906 bytes uncompressed, about 401 KB gzipped.
- 237 curated entries (623 heads after generated inflections such as moan -> moaned, moaning, moans).

## Sources
1. **WordNet 3.0**, Princeton University. Package: NLTK data `corpora/wordnet.zip`
   (sha256 `cbda5ea6eef7f36a97a43d4a75f85e07fccbb4f23657d27b4ccbc93e2646ab59`).
   Licence: WordNet 3.0 licence (permissive, BSD-like), full text below. It requires the copyright notice
   and disclaimer to appear on all copies, including modified ones, so this notice should also be shown
   in the app's licence/about screen.
2. **wordfreq 3.1.1** (PyPI, code Apache-2.0, data CC BY-SA 4.0): used only at build time to choose head words
   (the 50,000 most frequent English words from `top_n_list('en', 50000)`) and to filter synonyms with
   `zipf_frequency`. No wordfreq data is copied into the file, apart from which words were chosen.
3. **lemminflect 0.2.3** (PyPI, MIT licence): build time only, inflects synonyms to the head word's form
   (said -> whispered, looked -> gazed, breasts -> chests).
4. **nltk 3.10.4** (PyPI, Apache-2.0): build time only, WordNet reader.
5. **Curated list** (`CURATED` in the build script): **written for this project** by Claude. Groups of
   synonyms for words fiction and roleplay writers overuse: dialogue tags (said -> whispered, murmured,
   breathed, purred, growled ...), looking, smiling, walking, touching, sounds, adverbs (very, really, just,
   suddenly ...), common adjectives and nouns, and adult (18+) sexual vocabulary for anatomy, actions and
   arousal. Adults only; nothing involving minors. Licence: same as the app (GPL-3.0).

## Filters and ranking
- Head candidates: wordfreq top 50,000, matching `^[a-z][a-z-]*[a-z]$` (no apostrophes), plus all curated heads.
  Heads with no synonyms after filtering are left out.
- Head forms: WordNet morphology (`_morphy`) finds the base for each part of speech; for an inflected head,
  synonyms are inflected to the same tag (VBD, VBG, VBZ, VBN, NNS).
- Sense weighting: each synset gets (SemCor count of the head in it + 0.5) / (sense rank)^0.8, normalised.
  A part of speech the head is used less than 15% as often as its main one is skipped; other parts of speech
  get factor 0.35, so same-POS synonyms come first.
- Candidates: synset lemmas; for adjectives also `similar_tos` (factor 0.5); for verbs the troponyms
  (hyponyms) of the two main senses (factor 0.25, walk -> stroll).
- Synonym score = sense weight x (1 + 0.1 x lemma count + 0.08 x zipf), phrases x 0.4. Dropped when below
  10% of the head's best synonym or below 0.02 absolute (rare senses: "dog" -> "frankfurter").
- WordNet synonyms must be lowercase (no proper nouns), no digits, zipf >= 2.5; two-word phrases need each word
  zipf >= 4.0; longer phrases are dropped. Synonyms equal to the head or its base, or built on the head
  word ("light" -> "lightly", "visible light"), are dropped.
- Curated synonyms come first, then WordNet's, deduplicated, at most 12. Curated words are exempt from the zipf
  filter; generated inflections of curated words must have zipf >= 1.5.

## Rebuild
```
python3 -m venv venv && ./venv/bin/pip install wordfreq==3.1.1 nltk==3.10.4 lemminflect==0.2.3
NLTK_ALLOW_PROXIED_URLOPEN=1 ./venv/bin/python -I -c "import nltk; nltk.download('wordnet', download_dir='nltk_data')"
./venv/bin/python -I dictionaries/thesaurus-build.py nltk_data/corpora/wordnet app/src/main/assets/writing/thesaurus.txt
```
(`NLTK_ALLOW_PROXIED_URLOPEN=1` is only needed behind an HTTPS proxy.)

## WordNet 3.0 licence (required notice)

```
WordNet Release 3.0

This software and database is being provided to you, the LICENSEE, by
Princeton University under the following license.  By obtaining, using
and/or copying this software and database, you agree that you have
read, understood, and will comply with these terms and conditions.:

Permission to use, copy, modify and distribute this software and
database and its documentation for any purpose and without fee or
royalty is hereby granted, provided that you agree to comply with
the following copyright notice and statements, including the disclaimer,
and that the same appear on ALL copies of the software, database and
documentation, including modifications that you make for internal
use or for distribution.

WordNet 3.0 Copyright 2006 by Princeton University.  All rights reserved.

THIS SOFTWARE AND DATABASE IS PROVIDED "AS IS" AND PRINCETON
UNIVERSITY MAKES NO REPRESENTATIONS OR WARRANTIES, EXPRESS OR
IMPLIED.  BY WAY OF EXAMPLE, BUT NOT LIMITATION, PRINCETON
UNIVERSITY MAKES NO REPRESENTATIONS OR WARRANTIES OF MERCHANT-
ABILITY OR FITNESS FOR ANY PARTICULAR PURPOSE OR THAT THE USE
OF THE LICENSED SOFTWARE, DATABASE OR DOCUMENTATION WILL NOT
INFRINGE ANY THIRD PARTY PATENTS, COPYRIGHTS, TRADEMARKS OR
OTHER RIGHTS.

The name of Princeton University or Princeton may not be used in
advertising or publicity pertaining to distribution of the software
and/or database.  Title to copyright in this software, database and
any associated documentation shall at all times remain with
Princeton University and LICENSEE agrees to preserve same.
```
