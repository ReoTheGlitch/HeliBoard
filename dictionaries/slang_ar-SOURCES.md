# slang_ar.combined and arabizislang_en.combined: sources

Built 2026-12-12 by `slang_ar-build.py`, then `slang_en-emoji.py` with `slang_ar-emoji.txt` and
`arabizislang_en-emoji.txt`. Compiled to `app/src/main/assets/dicts/slang_ar.dict` and `arabizislang_en.dict`
with the app's own writer (`DictIO.writeBinaryDictionary(out, DictIO.readCombinedDictionary(src))`).

For private use: the user of this keyboard asked for crude words, sexting words, insults and slurs in Arabic and
Arabizi, suggested and predicted like the English slang dictionary. Every vulgar word and slur is marked
`possibly_offensive=true`, so "Block offensive words" hides it. Both can be turned off per language in
Settings > Dictionaries > (language) > Built-in add-on dictionaries.

| File | Header | Loads with | Words | Marked offensive | Bigrams (first words) | Emoji shortcuts |
|---|---|---|---|---|---|---|
| `slang_ar.combined` | `dictionary=slang:ar,locale=ar,description=Arabic slang,version=1` | Arabic | 467 | 257 | 188 (39) | 101 on 51 words |
| `arabizislang_en.combined` | `dictionary=arabizislang:en,locale=en,description=Arabizi slang,version=1` | English, like `arabizi_en.dict` | 403 | 196 | 326 (60) | 112 on 51 words |

The type `arabizislang` is new because the app loads one dictionary per type and locale (`DictionaryFactory`):
Arabizi is `arabizi_en.dict` and English slang is `slang_en.dict`, so the Arabizi slang words need their own type
to load next to both.

## Arabic script (`slang_ar`)
1. **Wiktionary** (CC BY-SA 4.0), MediaWiki API `list=categorymembers`, namespace 0, with a generic
   User-Agent, pauses between requests and back-off on HTTP 429 (many requests were rate-limited).
   Fetched completely (titles): Arabic vulgarities (18), Egyptian Arabic vulgarities (20), South Levantine Arabic
   vulgarities (12), North Levantine Arabic vulgarities (6), Moroccan Arabic vulgarities (23), Hijazi Arabic
   vulgarities (9), Tunisian Arabic vulgarities (10), Iraqi Arabic vulgarities (4), Arabic derogatory terms (58),
   Egyptian Arabic derogatory terms (8), South Levantine Arabic derogatory terms (1), Arabic offensive terms (13),
   Arabic ethnic slurs (9), Egyptian Arabic slang (19), Arabic slang (15), ar:Sex (31), ar:Genitalia (6),
   ar:Sexuality (8), arz:Sex (2), arz:Genitalia (1), ajp:Sex (1), ary:Sex (1).
   Empty or missing: Gulf and Algerian Arabic vulgarities, Arabic and Egyptian Arabic swear words, Arabic slurs,
   apc:Sex, afb:Sex.
   56 single words were picked by hand, all marked offensive (أير، زب، كس، طيز، شرموطة، قحبة، عرص، خول، لبوة،
   طبون، زامل، عير، ناچ، منيك، عنتيل …). Left out: political and religious insults, rape and incest words, words
   whose meaning was not clear, and words mostly used for something else (علق: to hang, to comment).
2. **Lists written for this app** (`AR_CRUDE`, `AR_INSULTS`, `AR_FLIRT` in the script): crude and sexual words of
   Egyptian, Levantine, Gulf, Iraqi and Maghrebi Arabic and standard Arabic with the possessive forms people type
   (زبي، كسك، طيزها، بزازك …), verb forms (انيكك، نيكني، هنيكك، بنيكك، متناكة، امصلك، الحسلك …), horny / wet
   (هايجة، ممحونة، شرقانة، مبلولة), insults (عرص، معرص، ديوث، كسمك … marked; كلب، حمار، غبي … not marked, like
   "idiot" in English) and flirting and sexting words, not marked (حبيبتي، وحشتيني، بحبك، اقلعي، عايزك، بدي،
   ياكي، فديتك، تقبريني …).
   Every word ending in ة is also added with ه (شرموطة / شرموطه), the way many people type it.
3. **Frequencies**: `wordfreq` 3.1.1 (data CC BY-SA 4.0), Arabic list, same mapping as `slang_en`:
   f = 60 + (zipf - 1) * 140/6, at most 200, at least 95 (here 95 to 155). Words that are only here as first or
   second word of a bigram (يا، ابن، انا، في …) get a modest f of 80 to 120.

## Arabizi (`arabizislang_en`)
Written for this app; Wiktionary has no Arabizi categories. Spellings with 2 3 5 7 8 9 and the common Latin
variants for Egyptian, Levantine, Gulf and Maghrebi words (zeb / zob / zebi, kos / koss / kuss, teez / tiz,
sharmota / sharmouta, a7ba / 9a7ba / kahba, aneekek / anikik / haneekek, 3ayzak, badi iyaki, ba7ebek, wa7ashteeni,
fdeetek …). Crude words and slurs are marked offensive; plain insults (kalb, 7mar, ghabi) and flirting words are
not. Fixed f: 105 for listed words, 95 for words that are only part of a bigram (wordfreq has no Arabizi).

## Next-word predictions
Tables written for this app (`AR_BIGRAMS`, `LA_BIGRAMS`), for example:
- مص / مصي → زبي، زبري، ايري (suck my dick); امص → زبك، كسك، بزازك; الحس → كسك، طيزك، بزازك
- انيك → كسك، طيزك، امك; عايز → انيكك، امص، الحس، ابوسك; بدي → نيكك، ياكي، بوسك; اقلعي → هدومك، الكلوت
- يا → شرموطة، قحبة، منيوكة، حبيبتي …; ابن → الشرموطة، القحبة، الكلب; كس → امك; يلعن → ابوك، امك، دينك
- mosi → zebi, zobri, ayri; 3ayez → aneekek, abousek; badi → nikek, iyaki; ya → sharmota, a7ba, 7abibti …;
  kos → omak; yel3an → abook, omak; inti → sharmota, 7elwa, moza
Weights as in `slang_en`: the first target 225 to 240, each next one 5 less, at least 175, and always at least
10 above the unigram f of the target (the binary format stores a bigram as 4 bits between the target's unigram f
and 255). Every target is a word of the same file. `BuiltInDictionariesTest.slangBigramsCanBeStored` checks both
rules for the three slang files.

## Emoji
`slang_ar-emoji.txt` and `arabizislang_en-emoji.txt` (written for this app) list sexting emoji for crude and
flirting words (زب 🍆، كس 😺 💦، طيز 🍑، بزاز 🍒، zeb 🍆, teez 🍑 …). `slang_en-emoji.py` adds them as shortcuts with
f 14, 13, 12; 15 is not used, it would let autocorrect replace the word with the emoji.

## Adults only
The script stops if a word matches a list of patterns about minors, incest, bestiality or rape (Arabic: طفل،
قاصر، صغير، مراهق، تلميذ، مدرسة، اخت، اخو، بنتي، محارم، اغتصاب، عذراء …; Arabizi: tefl, 2asir, sghir, morahe2,
okht, benti, maharem, ightisab, teen, kid, child, baby, young …). The mother insults (كس امك، kosomak), common like
"motherfucker" in English, are kept; nothing with sister, brother or daughter.
