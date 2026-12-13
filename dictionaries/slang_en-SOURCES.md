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

## Version 3: more sexting words and next-word predictions
Built 2026-12-12 by `slang_en-predictions.py` (input: the version 2 file, output: this file; running it again
on its own output gives the same words and bigrams). Header: `version=3`, new `date`.

Result: 2,139 words (was 1,459), 901 marked `possibly_offensive=true` (was 638), 1,845 bigrams on 330 first words.

Added words:
- 148 reviewed words from Wiktionary (CC BY-SA 4.0), MediaWiki API `list=categorymembers`, namespace 0,
  polite User-Agent, pauses and back-off on HTTP 429. Fetched completely: `Category:English vulgarities`
  (3,990 titles, the earlier run only got A to C), `Category:en:Sex` (1,152), `Category:en:Genitalia` (565),
  `Category:en:BDSM` (340), `Category:en:Sexuality` (265), `Category:en:Pornography` (207),
  `Category:en:Masturbation` (130). `Category:English sexual slang`, `Category:English mildly vulgar terms`,
  `Category:en:Sexual acts` and `Category:en:Sexual positions` have no members (they do not exist).
  Only single lowercase tokens (`^[a-z][a-z'-]{0,23}$`) chosen by hand: sexual words only, no slur compounds,
  no `-tard` words, no foreign-language words, nothing about incest, bestiality or rape. All flagged.
- 114 crude inflections and compounds written for this app (creampied, deepthroating, facefucked, throatfuck,
  cockwarming, titfucking, squirters ...). All flagged.
- 117 plain sexting words written for this app (moaning, dripping, panties, thighs, submissive ...), not flagged.
- 301 everyday words that are the first or second word of a bigram (my, your, so, on, me, i'm, gonna ...);
  the bigram needs both words in the same dictionary. Not flagged unless they contain a crude root.

Frequencies: as in version 2 (wordfreq 3.1.1, f = 60 + (zipf - 1) * 140/6, at least 95; hyphenated words zipf - 1,
capped at 3.5). Common plain words (zipf >= 3) get a modest f of 80 to 120 (one letter: up to 110), the main
dictionary has them anyway.

Bigrams (`  bigram=Y,f=M` under ` word=X`: after typing X the keyboard predicts Y): a table written by hand for
this app (sexting and role play: "suck" -> my, it, your ...; "my" -> dick, cock, pussy, tits ...;
"i'm" -> so, gonna, cumming ...), plus verbs with objects ("touch/touching/touched" -> me, you, my, your ...).
Weights: the first target 210 to 245 (lower for function words like in, to, and), each next one 5 less,
at least 175, and always at least 10 above the unigram f of the target, because the binary format stores a
bigram as 4 bits between the target's unigram f and 255.

Adults only: the script stops if any word matches a list of patterns about minors (teen, young, little, school,
loli, child, kid ...), incest, bestiality or rape.

## Version 4: more forms, size words and degradation predictions
Built 2026-12-13 by the same `slang_en-predictions.py` (now version 4; input: the version 3 file without the emoji
shortcuts, then `slang_en-emoji.py`). Header: `version=4`, new `date`.

Result: 2,289 words (was 2,148), 962 marked `possibly_offensive=true` (was 901), 2,093 bigrams on 397 first words
(was 1,845 on 330), 214 emoji shortcuts (was 172).

- 67 crude forms written for this app (`CURATED4`, all flagged): plurals and forms of the insults
  (cumwhores, slutwife, bitchier, skankiest, cocksluts ...), pussydrunk, gaping, rawdog, throatpie, sizequeen,
  freeuse ...
- 66 plain words (`PLAIN4`): size and comparison words (bigger, thicker, longer, girthy, inches, hung, than ...),
  kink words (lesbian, scissoring, humiliation, overstimulated, impregnate ...).
- Next-word predictions (`BIGRAMS4`): "dirty/filthy/nasty/stupid/greedy" -> slut, whore, bitch, cumslut;
  "my/your" -> whore, slut, bitch, cumslut, cumdump, fucktoy; "fuck" -> me, you, harder; "cum" -> inside, deep, on;
  "bigger/thicker/better" -> than; "than" -> him, your, my; "so much/way" -> bigger, deeper; "gonna" -> knock, gape,
  cream; "every" -> inch, drop, load ...
- Removed at the user's request (no trans, futa or non-binary words): tranny, trannies, troon, troons, shemale,
  shemales, ladyboy, ladyboys, sissygasm (`REMOVED`; also taken out of `slang_en-addon.py`).
- Frequencies as before (wordfreq 3.1.1, CC BY-SA 4.0); the same adults-only check stops the script on any word
  about minors, incest, bestiality or rape.
- 22 more sexting emoji in `slang_en-emoji.txt` (cumslut 💦, cockslut 🍆, hotwife 💍 ...).

## Emoji

`slang_en-emoji.txt` lists sexting emoji for crude and sexual words (written for this app). `slang_en-emoji.py`
adds them to `slang_en.combined` as shortcuts, which the keyboard suggests after the word like the emoji
dictionary's; run it after `slang_en-predictions.py`. Shortcut frequencies are 4 bits: 14, 13, 12 … so the first
emoji ranks highest; 15 is not used, it would let autocorrect replace the word with the emoji. Words that are not in
the list are added with `not_a_word=true`.
