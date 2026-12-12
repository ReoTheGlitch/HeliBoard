# slang_en.combined: sources

Built 2026-12-12. Header: `dictionary=slang:en,locale=en,description=English slang,date=1797094337,version=1`
(combined format as parsed by CombinedInputOutput.kt; f values 0-255, here 60-165).

Entries: 1218 total, 411 with `possibly_offensive=true`.

## Sources
1. **Frequencies**: `wordfreq` 3.1.1 (PyPI), English `large` list, `zipf_frequency`.
   Data CC BY-SA 4.0, code Apache-2.0. Mapping: f = 60 + (zipf - 1) * 140/6, clamped to 60..200
   (the actual maximum is 165). Hyphenated words: zipf - 1, capped at 3.5. Single letters capped at 110.
   Curated words not in wordfreq get f=65.
2. **Wiktionary** (CC BY-SA 4.0), MediaWiki API `list=categorymembers`, namespace 0. The API was reachable
   but rate-limited (HTTP 429 on most requests), so only part of the data could be fetched:
   - `Category:English internet slang`: complete (about 3,500 titles). Only 171 hand-reviewed entries were
     used, because the category mixes standard words and slurs.
   - `Category:English swear words`: complete.
   - `Category:English vulgarities`: partial (999 titles, A to C).
   - Not fetched: English slang, English informal terms, English contractions, English abbreviations,
     English sexual slang, English mildly vulgar terms, English ethnic slurs, English slurs,
     English offensive terms, English derogatory terms.
   - Swear and vulgar categories contributed 190 entries (single lowercase tokens with zipf 1.0 to 3.5,
     or in the curated list), all flagged offensive.
3. **Curated list**: written by Claude for this project, 976 words: chat abbreviations, Gen-Z and gaming slang,
   UK slang, informal contractions, dropped-g forms, and crude words with their inflections.
   875 final entries come only from this list.

## Rules
Lowercase only; `^[a-z][a-z'-]{0,23}$`; no spaces; deduplicated. A manual blocklist removes slurs that target
ethnicity, religion, sexuality, gender identity or disability, plus slur-like entries found in the
Wiktionary categories (for example the `-tard` compounds and foreign-language vulgarities).
Offensive flag: curated crude list, Wiktionary swear and vulgar categories, and the roots fuck, shit, cunt,
bitch, wank, twat, jizz, motherf, bullshit, asshole, arsehole, dickhead and cocksuck.
Mild words such as darn, dang, hell, butt, poop and fart are not flagged.

Scripts: /tmp/claude-0/s/557829259434/scratchpad/scripts/{fetch.py,curated.py,build.py}

## Addition for private use
At the request of the user of this keyboard (private use, role play), `slang_en-addon.py` adds slurs and
sexting words to the list (version 2): 1,459 words, 638 marked `possibly_offensive=true`. Words not in wordfreq
get f=95, so they are not corrected to other words. Turning on "Block offensive words" hides every marked word.
